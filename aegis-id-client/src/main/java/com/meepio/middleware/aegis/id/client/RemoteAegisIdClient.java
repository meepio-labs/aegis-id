package com.meepio.middleware.aegis.id.client;

import com.meepio.middleware.aegis.id.client.transport.HttpRequest;
import com.meepio.middleware.aegis.id.client.transport.HttpResponse;
import com.meepio.middleware.aegis.id.client.transport.HttpTransport;
import com.meepio.middleware.aegis.id.client.transport.HttpTransportException;
import com.meepio.middleware.aegis.id.registry.ServiceEndpointSelector;
import com.meepio.middleware.aegis.id.registry.ServiceInstanceInfo;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Locale;

/**
 * REMOTE 发号客户端。
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>校验 scene / slot 参数，避免把明显非法请求发到服务端；</li>
 *   <li>通过 {@link ServiceEndpointSelector} 选择一个健康实例；</li>
 *   <li>按实例协议、host、port 构造 next-id HTTP 请求，并携带 Token；</li>
 *   <li>校验 HTTP 状态、响应格式、sceneId 和 slotId；</li>
 *   <li>失败时向选择器标记实例，帮助后续调用临时绕开故障实例。</li>
 * </ol>
 *
 * <p>安全重试边界：next-id 不是幂等接口。只有连接阶段失败这类
 * {@code requestDelivered=false} 的错误才允许自动换端点重试；读超时、HTTP 5xx、
 * 401/409、响应解析失败都视为请求可能已经送达，客户端直接失败，不做自动重试。
 * 业务方若要重试，必须自己定义幂等键和补偿语义。</p>
 */
public final class RemoteAegisIdClient implements AegisIdClient {
    /** 服务端约定的 Token 请求头，与 aegis-id-server 保持一致。 */
    public static final String TOKEN_HEADER = "X-Aegis-Server-Token";

    /** 服务发现端点选择器。 */
    private final ServiceEndpointSelector selector;

    /** HTTP 传输实现，可替换为业务方统一网关或 HTTP 客户端。 */
    private final HttpTransport transport;

    /** 目标服务名。 */
    private final String serviceName;

    /** 数据面 Token。 */
    private final String token;

    /** 连接超时。 */
    private final int connectTimeoutMillis;

    /** 响应读取超时。 */
    private final int readTimeoutMillis;

    /**
     * 最大尝试次数。
     *
     * <p>只作用于连接阶段失败；不是对任意错误的自动重试次数。默认建议 1，
     * 网络抖动明显时可设为 2，但必须理解该配置不会重试已送达的请求。</p>
     */
    private final int maxAttempts;

    public RemoteAegisIdClient(ServiceEndpointSelector selector,
            HttpTransport transport, String serviceName, String token,
            int connectTimeoutMillis, int readTimeoutMillis, int maxAttempts) {
        if (selector == null) {
            throw new IllegalArgumentException("selector must not be null");
        }
        if (transport == null) {
            throw new IllegalArgumentException("transport must not be null");
        }
        if (serviceName == null || serviceName.trim().isEmpty()) {
            throw new IllegalArgumentException("serviceName must not be blank");
        }
        if (token == null || token.trim().isEmpty()) {
            throw new IllegalArgumentException("token must not be blank");
        }
        if (connectTimeoutMillis <= 0) {
            throw new IllegalArgumentException("connectTimeoutMillis must be positive");
        }
        if (readTimeoutMillis <= 0) {
            throw new IllegalArgumentException("readTimeoutMillis must be positive");
        }
        if (maxAttempts <= 0) {
            throw new IllegalArgumentException("maxAttempts must be positive");
        }
        this.selector = selector;
        this.transport = transport;
        this.serviceName = serviceName;
        this.token = token;
        this.connectTimeoutMillis = connectTimeoutMillis;
        this.readTimeoutMillis = readTimeoutMillis;
        this.maxAttempts = maxAttempts;
    }

    @Override
    public long nextId(String sceneId, int slotId) {
        return nextIdWithMetadata(sceneId, slotId).getId();
    }

    @Override
    public NextIdResult nextIdWithMetadata(String sceneId, int slotId) {
        validateArguments(sceneId, slotId);

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            ServiceInstanceInfo instance;
            try {
                instance = selector.select(serviceName);
            } catch (RuntimeException error) {
                throw new RemoteAegisIdClientException(
                        "select remote instance failed: " + error.getMessage(),
                        null, 0, false, error);
            }
            if (instance == null) {
                throw new RemoteAegisIdClientException(
                        "endpoint selector returned null for service: "
                                + serviceName, null, 0, false);
            }

            try {
                HttpRequest request = buildRequest(instance, sceneId, slotId);
                HttpResponse response = transport.execute(request);
                if (response.getStatus() != 200) {
                    markFailureQuietly(instance, response.getStatus(),
                            response.getBody());
                    throw new RemoteAegisIdClientException(
                            "remote next-id failed, httpStatus="
                                    + response.getStatus() + ", body="
                                    + abbreviate(response.getBody()),
                            instance.getInstanceId(), response.getStatus(), true);
                }
                return RemoteNextIdResponseParser.parse(
                        response.getBody(), sceneId, slotId);
            } catch (HttpTransportException error) {
                markFailureWithSuppression(instance, error);
                if (!error.isRequestDelivered() && attempt < maxAttempts) {
                    // 连接阶段失败：请求未送达，允许换下一个端点。
                    continue;
                }
                throw new RemoteAegisIdClientException(
                        "remote next-id transport failed: " + error.getMessage(),
                        instance.getInstanceId(), 0,
                        error.isRequestDelivered(), error);
            } catch (IllegalArgumentException error) {
                // 响应已经到达，但格式或 scene/slot 身份校验失败，禁止自动重试。
                markFailureWithSuppression(instance, error);
                throw new RemoteAegisIdClientException(
                        "remote next-id response invalid: " + error.getMessage(),
                        instance.getInstanceId(), 200, true, error);
            }
        }

        // 理论不可达；保留兜底，避免循环条件未来被修改后出现静默返回。
        throw new RemoteAegisIdClientException(
                "remote next-id attempts exhausted", null, 0, false);
    }

    private void validateArguments(String sceneId, int slotId) {
        if (sceneId == null || sceneId.trim().isEmpty()) {
            throw new IllegalArgumentException("sceneId must not be blank");
        }
        if (slotId < 0 || slotId > 255) {
            throw new IllegalArgumentException(
                    "slotId must be between 0 and 255, actual=" + slotId);
        }
    }

    /**
     * 构造请求。
     *
     * <p>sceneId 会做 URL 路径编码，防止场景 ID 中出现路径分隔符导致路由到
     * 其他接口。当前仅支持 HTTP / HTTPS；gRPC 等协议必须由未来独立实现承接。</p>
     */
    private HttpRequest buildRequest(ServiceInstanceInfo instance,
            String sceneId, int slotId) {
        String protocol = instance.getProtocol() == null
                ? "" : instance.getProtocol().trim().toUpperCase(Locale.ROOT);
        if (!"HTTP".equals(protocol) && !"HTTPS".equals(protocol)) {
            throw new RemoteAegisIdClientException(
                    "unsupported remote protocol: " + instance.getProtocol(),
                    instance.getInstanceId(), 0, false);
        }
        String url = protocol.toLowerCase(Locale.ROOT) + "://"
                + hostText(instance.getHost()) + ":" + instance.getPort()
                + "/api/v1/scenes/" + encodePath(sceneId)
                + "/slots/" + slotId + "/next-id";
        return HttpRequest.get(url)
                .header(TOKEN_HEADER, token)
                .connectTimeoutMillis(connectTimeoutMillis)
                .readTimeoutMillis(readTimeoutMillis)
                .build();
    }

    private static String hostText(String host) {
        if (host == null || host.trim().isEmpty()) {
            throw new IllegalArgumentException("instance host must not be blank");
        }
        // 注册中心返回裸 IPv6 时，URL 需要加方括号；域名和 IPv4 原样返回。
        return host.contains(":") && !host.startsWith("[")
                ? "[" + host + "]" : host;
    }

    private static String encodePath(String value) {
        try {
            // URLEncoder 是表单编码，会把空格编码为 +；路径语义应为 %20。
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException error) {
            throw new IllegalArgumentException(
                    "UTF-8 is required for sceneId encoding", error);
        }
    }

    /** 标记实例失败，同时不掩盖原始异常。 */
    private void markFailureWithSuppression(ServiceInstanceInfo instance,
            Throwable error) {
        try {
            selector.markFailure(instance, error);
        } catch (RuntimeException markError) {
            error.addSuppressed(markError);
        }
    }

    /** HTTP 错误响应标记 5xx 实例；4xx 多为配置问题，不临时摘除实例。 */
    private void markFailureQuietly(ServiceInstanceInfo instance,
            int status, String body) {
        if (status < 500) {
            return;
        }
        markFailureWithSuppression(instance,
                new IllegalStateException("http status " + status
                        + ", body=" + abbreviate(body)));
    }

    private static String abbreviate(String body) {
        String value = body == null ? "" : body.trim();
        return value.length() <= 128 ? value : value.substring(0, 128) + "...";
    }
}
