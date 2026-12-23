package com.meepio.middleware.aegis.id.admin.api;

/** 管理 API 的统一错误响应。 */
public final class ErrorResponse {

    /** 稳定错误码，例如 INVALID_ARGUMENT、NOT_FOUND、CONFLICT。 */
    private final String code;

    /** 面向值班人员的错误说明。 */
    private final String message;

    public ErrorResponse(String code, String message) {
        this.code = code;
        this.message = message;
    }

    public String getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }
}
