package com.meepio.middleware.aegis.id.admin.web;

/** 管理 Token 缺失或错误。 */
public final class AdminAuthenticationException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public AdminAuthenticationException(String message) {
        super(message);
    }
}
