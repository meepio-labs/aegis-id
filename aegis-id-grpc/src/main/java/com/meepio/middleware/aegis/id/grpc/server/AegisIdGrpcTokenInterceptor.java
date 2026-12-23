package com.meepio.middleware.aegis.id.grpc.server;

import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * gRPC 数据面 Token 拦截器。
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>从请求 Metadata 中读取 {@code x-aegis-server-token}；</li>
 *   <li>使用常量时间比较校验 Token；</li>
 *   <li>校验失败时直接返回 UNAUTHENTICATED，不进入业务方法；</li>
 *   <li>校验成功后透传给 Aegis ID gRPC 服务实现。</li>
 * </ol>
 *
 * <p>Token 不放在业务消息体里，避免被业务日志或跨语言 SDK 误打印。</p>
 */
public final class AegisIdGrpcTokenInterceptor implements ServerInterceptor {
    /** gRPC Token Metadata Key，与 HTTP 数据面的语义保持一致。 */
    public static final Metadata.Key<String> TOKEN_KEY =
            Metadata.Key.of("x-aegis-server-token",
                    Metadata.ASCII_STRING_MARSHALLER);

    /** 服务端配置的数据面 Token。 */
    private final String expectedToken;

    public AegisIdGrpcTokenInterceptor(String expectedToken) {
        if (expectedToken == null || expectedToken.trim().isEmpty()) {
            throw new IllegalArgumentException("expectedToken must not be blank");
        }
        this.expectedToken = expectedToken;
    }

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call,
            Metadata headers,
            ServerCallHandler<ReqT, RespT> next) {
        String token = headers.get(TOKEN_KEY);
        if (!MessageDigest.isEqual(
                expectedToken.getBytes(StandardCharsets.UTF_8),
                token == null ? new byte[0] : token.getBytes(StandardCharsets.UTF_8))) {
            call.close(Status.UNAUTHENTICATED
                    .withDescription("invalid or missing server token"), new Metadata());
            return new ServerCall.Listener<ReqT>() {
            };
        }
        return next.startCall(call, headers);
    }
}
