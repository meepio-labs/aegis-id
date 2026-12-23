package com.meepio.middleware.aegis.id.admin.security;

import com.meepio.middleware.aegis.id.admin.boot.AdminTokenVerifier;
import com.meepio.middleware.aegis.id.admin.web.AdminAuthenticationException;
import com.meepio.middleware.aegis.id.admin.web.AdminAuthorizationException;

import java.util.Collections;

/**
 * 默认静态 Token 安全管理器。
 *
 * <p>该实现用于本地开发、最小部署和未接入 SSO 前的过渡阶段。执行流程：</p>
 * <ol>
 *   <li>使用恒定时间比较校验请求 Token；</li>
 *   <li>Token 正确时返回配置的本地主体；</li>
 *   <li>根据主体角色判断权限；</li>
 *   <li>Token 错误返回 401，权限不足返回 403。</li>
 * </ol>
 *
 * <p>默认角色是 {@link AdminRole#ADMIN}，用于兼容旧版本“正确 Token 即可执行
 * 全部已实现动作”的行为。生产环境应配置更低权限角色，或切换
 * {@code aegis.id.admin.security.mode=EXTERNAL} 并提供公司 SSO / RBAC 适配。</p>
 */
public final class StaticTokenAdminSecurityManager implements AdminSecurityManager {

    /** Token 校验器。 */
    private final AdminTokenVerifier tokenVerifier;

    /** 本地 Token 对应的账号 ID，将作为可信操作人写入审计。 */
    private final String operatorId;

    /** 本地 Token 对应的展示名。 */
    private final String operatorName;

    /** 本地 Token 对应的默认角色。 */
    private final AdminRole role;

    /** 身份来源，写入审计便于区分本地 Token 和 SSO。 */
    private final String sourceType;

    public StaticTokenAdminSecurityManager(AdminTokenVerifier tokenVerifier,
                                           String operatorId,
                                           String operatorName,
                                           AdminRole role,
                                           String sourceType) {
        if (tokenVerifier == null) {
            throw new IllegalArgumentException("tokenVerifier must not be null");
        }
        if (operatorId == null || operatorId.trim().isEmpty()) {
            throw new IllegalArgumentException("operatorId must not be blank");
        }
        if (role == null) {
            throw new IllegalArgumentException("role must not be null");
        }
        this.tokenVerifier = tokenVerifier;
        this.operatorId = operatorId;
        this.operatorName = operatorName;
        this.role = role;
        this.sourceType = sourceType == null || sourceType.trim().isEmpty()
                ? "LOCAL_TOKEN" : sourceType;
    }

    @Override
    public AdminPrincipal authenticate(String presentedToken) {
        if (!tokenVerifier.verify(presentedToken)) {
            throw new AdminAuthenticationException("invalid admin credential");
        }
        return new AdminPrincipal(operatorId, operatorName,
                Collections.singleton(role), sourceType,
                Collections.<String, String>emptyMap());
    }

    @Override
    public void requirePermission(AdminPrincipal principal,
                                  AdminPermission permission) {
        if (principal == null) {
            throw new AdminAuthenticationException("admin principal is missing");
        }
        if (permission == null) {
            throw new IllegalArgumentException("permission must not be null");
        }
        for (AdminRole current : principal.getRoles()) {
            if (current.implies(permission)) {
                return;
            }
        }
        throw new AdminAuthorizationException(
                "admin principal '" + principal.getUserId()
                        + "' lacks permission " + permission.name());
    }
}
