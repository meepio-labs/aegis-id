package com.meepio.middleware.aegis.id.grpc.client;

import io.grpc.Status;

/**
 * gRPC 发号客户端异常。
 *
 * <p>该异常保守地认为请求可能已经送达。即使 gRPC 返回 UNAVAILABLE，
 * 也可能发生在服务端已消费 ID 之后；因此客户端不做自动重试。</p>
 */
public final class AegisIdGrpcClientException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /** gRPC 状态码，便于调用方区分鉴权、参数、服务和内部错误。 */
    private final Status.Code code;

    /** 请求是否可能已经送达；当前实现保守置为 true。 */
    private final boolean requestDelivered;

    public AegisIdGrpcClientException(String message, Status.Code code,
            boolean requestDelivered) {
        super(message);
        this.code = code;
        this.requestDelivered = requestDelivered;
    }

    public AegisIdGrpcClientException(String message, Status.Code code,
            boolean requestDelivered, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.requestDelivered = requestDelivered;
    }

    public Status.Code getCode() {
        return code;
    }

    public boolean isRequestDelivered() {
        return requestDelivered;
    }
}
