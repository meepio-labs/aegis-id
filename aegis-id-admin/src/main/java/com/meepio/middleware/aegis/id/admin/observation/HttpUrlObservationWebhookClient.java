package com.meepio.middleware.aegis.id.admin.observation;

import com.meepio.middleware.aegis.id.admin.boot.AdminConsoleProperties;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * 基于 JDK HttpURLConnection 的 Webhook 客户端。
 *
 * <p>选择 JDK 原生 HTTP 的原因：</p>
 * <ul>
   <li>admin 模块的 HTTP 客户端是 provided 依赖，不能假设宿主已经引入
       Apache HttpClient / OkHttp；</li>
   <li>通知频率低，连接池收益有限；</li>
   <li>显式连接 / 读取超时可以防止管理请求线程被外部系统拖死。</li>
 * </ul>
 *
 * <p>该客户端不内置自动重试。调用方可以通过手动通知入口重发，避免
 * 外部系统半接收后产生重复提醒时无法解释。</p>
 */
public final class HttpUrlObservationWebhookClient
        implements ObservationWebhookClient {

    /** 通知配置，提供全局连接和读取超时。 */
    private final AdminConsoleProperties properties;

    public HttpUrlObservationWebhookClient(
            AdminConsoleProperties properties) {
        if (properties == null) {
            throw new IllegalArgumentException("properties must not be null");
        }
        this.properties = properties;
    }

    /**
     * 发送 JSON Webhook。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>构造脱敏 JSON 载荷；</li>
     *   <li>打开 HTTP / HTTPS 连接并设置超时与请求头；</li>
     *   <li>写请求体并等待响应；</li>
     *   <li>2xx 视为成功，其他状态码返回 FAILED；</li>
     *   <li>IO 异常转换为通道失败结果，不向上抛出。</li>
     * </ol>
     */
    @Override
    public ObservationAlertChannelResult send(
            ObservationAlertNotification notification,
            AdminConsoleProperties.AlertNotification.Channel channel) {
        if (notification == null) {
            throw new IllegalArgumentException("notification must not be null");
        }
        if (channel == null) {
            throw new IllegalArgumentException("channel must not be null");
        }
        long startedAt = System.currentTimeMillis();
        HttpURLConnection connection = null;
        try {
            AdminConsoleProperties.AlertNotification configuration =
                    properties.getAlertNotification();
            connection = (HttpURLConnection)
                    new URL(channel.getUrl().trim()).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(
                    configuration.getConnectTimeoutMillis());
            connection.setReadTimeout(configuration.getReadTimeoutMillis());
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type",
                    "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            if (isNotBlank(channel.getSecretHeader())
                    && isNotBlank(channel.getSecretValue())) {
                connection.setRequestProperty(
                        channel.getSecretHeader().trim(),
                        channel.getSecretValue());
            }

            byte[] body = toJson(notification).getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(body.length);
            OutputStream outputStream = connection.getOutputStream();
            try {
                outputStream.write(body);
                outputStream.flush();
            } finally {
                closeQuietly(outputStream);
            }

            int status = connection.getResponseCode();
            String response = readLimited(
                    status >= 200 && status < 300
                            ? connection.getInputStream()
                            : connection.getErrorStream());
            boolean success = status >= 200 && status < 300;
            String message = success
                    ? ("HTTP " + status + (response.isEmpty() ? "" : " " + response))
                    : ("HTTP " + status + (response.isEmpty() ? "" : " " + response));
            return new ObservationAlertChannelResult(channel.getId(),
                    "WEBHOOK", success ? "SUCCESS" : "FAILED", message,
                    System.currentTimeMillis() - startedAt);
        } catch (IOException ex) {
            return failure(channel, startedAt, ex);
        } catch (RuntimeException ex) {
            return failure(channel, startedAt, ex);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private ObservationAlertChannelResult failure(
            AdminConsoleProperties.AlertNotification.Channel channel,
            long startedAt,
            Exception ex) {
        String message = ex.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = ex.getClass().getName();
        }
        if (message.length() > 512) {
            message = message.substring(0, 512);
        }
        return new ObservationAlertChannelResult(channel.getId(), "WEBHOOK",
                "FAILED", message,
                System.currentTimeMillis() - startedAt);
    }

    /**
     * 手工构造 JSON。
     *
     * <p>admin 模块运行期不依赖 Jackson，避免通知能力反向约束宿主的
     * JSON 技术栈。字段按稳定顺序输出，便于接收方做日志比对。</p>
     */
    private static String toJson(ObservationAlertNotification value) {
        return "{\"eventId\":" + jsonString(value.getEventId())
                + ",\"sourceType\":" + jsonString(value.getSourceType())
                + ",\"severity\":" + jsonString(value.getSeverity().name())
                + ",\"sceneId\":" + jsonString(value.getSceneId())
                + ",\"slotId\":" + value.getSlotId()
                + ",\"status\":" + jsonString(value.getStatus())
                + ",\"title\":" + jsonString(value.getTitle())
                + ",\"summary\":" + jsonString(value.getSummary())
                + ",\"criticalCodes\":" + jsonStrings(value.getCriticalCodes())
                + ",\"recommendedApprovalType\":"
                + jsonString(value.getRecommendedApprovalType())
                + ",\"createdAtMillis\":" + value.getCreatedAtMillis()
                + "}";
    }

    private static String jsonStrings(Iterable<String> values) {
        StringBuilder builder = new StringBuilder("[");
        boolean first = true;
        for (String value : values) {
            if (!first) {
                builder.append(',');
            }
            builder.append(jsonString(value));
            first = false;
        }
        return builder.append(']').toString();
    }

    private static String jsonString(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder builder = new StringBuilder(value.length() + 2);
        builder.append('"');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '"':
                    builder.append("\\\"");
                    break;
                case '\\':
                    builder.append("\\\\");
                    break;
                case '\b':
                    builder.append("\\b");
                    break;
                case '\f':
                    builder.append("\\f");
                    break;
                case '\n':
                    builder.append("\\n");
                    break;
                case '\r':
                    builder.append("\\r");
                    break;
                case '\t':
                    builder.append("\\t");
                    break;
                default:
                    if (ch < 0x20) {
                        builder.append(String.format("\\u%04x", (int) ch));
                    } else {
                        builder.append(ch);
                    }
            }
        }
        return builder.append('"').toString();
    }

    private static String readLimited(InputStream inputStream)
            throws IOException {
        if (inputStream == null) {
            return "";
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[512];
        int total = 0;
        int read;
        while (total < 512
                && (read = inputStream.read(buffer)) >= 0) {
            int allowed = Math.min(read, 512 - total);
            output.write(buffer, 0, allowed);
            total += allowed;
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8).trim();
    }

    private static void closeQuietly(OutputStream outputStream) {
        try {
            outputStream.close();
        } catch (IOException ignored) {
            // 关闭失败不影响已经写入的请求；响应阶段会暴露真正错误。
        }
    }

    private static boolean isNotBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
