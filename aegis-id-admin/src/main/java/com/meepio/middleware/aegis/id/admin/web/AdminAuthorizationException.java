package com.meepio.middleware.aegis.id.admin.web;

/** 管理主体已认证，但没有当前控制面动作所需权限。 */
public final class AdminAuthorizationException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public AdminAuthorizationException(String message) {
        super(message);
    }
}
