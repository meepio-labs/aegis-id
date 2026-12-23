package com.meepio.middleware.aegis.id.admin.security;

/**
 * 管理后台安全 SPI。
 *
 * <p>该接口是 Aegis ID 管理控制面与公司 SSO / RBAC 系统之间唯一的适配点。
 * 实现方需要完成两件事：</p>
 * <ol>
 *   <li>{@link #authenticate(String)}：把请求凭据转换为服务端可信主体；</li>
 *   <li>{@link #requirePermission(AdminPrincipal, AdminPermission)}：
 *       判断主体是否具备当前控制面能力。</li>
 * </ol>
 *
 * <p>实现必须遵守以下规则：</p>
 * <ul>
 *   <li>不得信任请求体中的 operator 字段作为身份；</li>
 *   <li>认证失败抛出 {@code AdminAuthenticationException}；</li>
 *   <li>授权失败抛出 {@code AdminAuthorizationException}；</li>
 *   <li>不能在权限判断中修改 DB、Redis、epoch 或 route_version；</li>
 *   <li>SSO 会话过期、强制下线和账号锁定由外部系统负责，本接口只消费结果。</li>
 * </ul>
 */
public interface AdminSecurityManager {

    /**
     * 认证请求凭据。
     *
     * <p>当前 HTTP 仍通过 {@code X-Aegis-Admin-Token} 传递凭据。自定义实现
     * 可以把它解释为 SSO ticket、公司网关注入的加密 token 或内部会话 ID；
     * 未来增加 Cookie / Bearer 时，应扩展该接口入参模型，而不是让实现读取
     * Servlet 请求，避免破坏 Java 8 和 Spring 5/6/7 兼容。</p>
     *
     * @param presentedToken 请求携带的凭据，可能为 null
     * @return 非空认证主体
     */
    AdminPrincipal authenticate(String presentedToken);

    /**
     * 授权检查。
     *
     * <p>该方法只做判断，不返回布尔值；失败必须抛出授权异常，确保控制器
     * 无法忽略失败结果继续执行。</p>
     *
     * @param principal 认证主体，不为 null
     * @param permission 本次控制面动作所需权限
     */
    void requirePermission(AdminPrincipal principal, AdminPermission permission);
}
