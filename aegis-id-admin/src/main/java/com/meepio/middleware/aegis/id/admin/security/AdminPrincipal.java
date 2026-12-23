package com.meepio.middleware.aegis.id.admin.security;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 管理后台认证主体。
 *
 * <p>该对象只保存身份和角色信息，不保存任何 DB / Redis 控制面资格。
 * 换句话说，认证主体不能因为来自 SSO 就绕过 epoch、route_version 或
 * 审批确认协议。</p>
 *
 * <p>核心字段说明：</p>
 * <ul>
 *   <li>{@code userId}：服务端认证得到的账号，是审计中的可信操作人；</li>
 *   <li>{@code roles}：角色集合，可为空；空角色代表只完成认证、无任何授权；</li>
 *   <li>{@code sourceType}：身份来源，例如 LOCAL_TOKEN / SSO / COMPANY_RBAC，
       用于解释审计证据，不参与权限判断；</li>
 *   <li>{@code attributes}：SSO 侧扩展属性，只做透传和排障，不能当权限。</li>
 * </ul>
 */
public final class AdminPrincipal {

    /** 服务端认证出的用户 / 账号 ID，不允许为空。 */
    private final String userId;

    /** 展示名，可为空；审计不依赖展示名。 */
    private final String displayName;

    /** 角色集合；空集合表示已认证但未授权任何管理能力。 */
    private final Set<AdminRole> roles;

    /** 身份来源类型，仅用于审计解释。 */
    private final String sourceType;

    /** 身份系统扩展属性；不可变，且不能作为权限凭据。 */
    private final Map<String, String> attributes;

    public AdminPrincipal(String userId, String displayName,
                          Set<AdminRole> roles, String sourceType,
                          Map<String, String> attributes) {
        if (userId == null || userId.trim().isEmpty()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        this.userId = userId;
        this.displayName = displayName;
        this.roles = roles == null
                ? Collections.<AdminRole>emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<AdminRole>(roles));
        this.sourceType = sourceType == null ? "UNKNOWN" : sourceType;
        this.attributes = attributes == null
                ? Collections.<String, String>emptyMap()
                : Collections.unmodifiableMap(
                        new LinkedHashMap<String, String>(attributes));
    }

    public String getUserId() {
        return userId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Set<AdminRole> getRoles() {
        return roles;
    }

    public boolean hasRole(AdminRole role) {
        return role != null && roles.contains(role);
    }

    public String getSourceType() {
        return sourceType;
    }

    public Map<String, String> getAttributes() {
        return attributes;
    }

    @Override
    public String toString() {
        return "AdminPrincipal{userId='" + userId + "', sourceType='"
                + sourceType + "', roles=" + roles + "}";
    }
}
