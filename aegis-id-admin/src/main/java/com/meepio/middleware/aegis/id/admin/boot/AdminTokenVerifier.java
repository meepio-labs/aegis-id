package com.meepio.middleware.aegis.id.admin.boot;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 管理后台 Token 校验器。
 *
 * <p>校验使用恒定时间比较，减少通过响应时间猜测 Token 前缀的可能性。
 * 该类只解决“请求是否携带正确 Token”，不提供用户身份、审批流或权限分级；
 * 这些能力应由生产环境的 SSO / RBAC 网关或自定义实现补充。</p>
 */
public final class AdminTokenVerifier {

    /** 服务端配置的期望 Token。构造后不可修改。 */
    private final byte[] expectedToken;

    public AdminTokenVerifier(String expectedToken) {
        if (expectedToken == null || expectedToken.isEmpty()) {
            throw new IllegalArgumentException("expectedToken must not be empty");
        }
        this.expectedToken = expectedToken.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * 校验请求 Token。
     *
     * <p>null 或空值直接失败；非空值使用 {@link MessageDigest#isEqual(byte[], byte[])}
     * 比较，避免把明文差异提前泄露给调用方。</p>
     */
    public boolean verify(String presentedToken) {
        if (presentedToken == null || presentedToken.isEmpty()) {
            return false;
        }
        byte[] presented = presentedToken.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedToken, presented);
    }
}
