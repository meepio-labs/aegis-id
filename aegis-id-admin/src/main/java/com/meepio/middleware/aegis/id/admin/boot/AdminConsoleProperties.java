package com.meepio.middleware.aegis.id.admin.boot;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Aegis ID 管理后台配置。
 *
 * <p>管理后台默认关闭。只有显式开启且配置非空 Token 时，控制面 HTTP API
 * 才会被装配。这是最小安全基线，生产环境应接入统一 SSO / RBAC，并把
 * Token 方案视为本地开发或内网应急通道。</p>
 */
@ConfigurationProperties(prefix = "aegis.id.admin")
public class AdminConsoleProperties {

    /**
     * 是否启用管理后台。
     *
     * <p>默认 false。管理 API 能修改场景和槽状态，不能跟随业务 SDK 默认开启。</p>
     */
    private boolean enabled = false;

    /**
     * 管理访问 Token。
     *
     * <p>启用管理后台时必须配置。请求必须通过 {@code X-Aegis-Admin-Token}
     * 请求头携带完全一致的值。配置为空白时自动装配直接失败，避免出现
     * “API 已暴露但没有鉴权”的窗口。</p>
     */
    private String token;

    /**
     * 内存审计记录容量。
     *
     * <p>仅影响默认 InMemoryAdminAuditRecorder。到达容量后移除最老记录。
     * 生产平台应提供数据库审计实现，此配置只用于本地开发和最小可用验证。</p>
     */
    private int auditCapacity = 500;

    /**
     * 内存对账报告容量。
     *
     * <p>仅影响默认 InMemoryReconciliationReportStore。生产应提供数据库
     * 或审计平台实现，此配置只用于本地开发和最小控制面验证。</p>
     */
    private int reconciliationCapacity = 1000;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public int getAuditCapacity() {
        return auditCapacity;
    }

    public void setAuditCapacity(int auditCapacity) {
        this.auditCapacity = auditCapacity;
    }

    public int getReconciliationCapacity() {
        return reconciliationCapacity;
    }

    public void setReconciliationCapacity(int reconciliationCapacity) {
        this.reconciliationCapacity = reconciliationCapacity;
    }

    /**
     * 校验启用状态下的最小安全要求。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>只有 enabled=true 才继续校验；关闭状态允许 token 为空；</li>
     *   <li>token 必须非空白；</li>
     *   <li>审计容量必须为正数，避免自动装配后立即无法记录操作。</li>
     * </ol>
     */
    public void validateForEnabled() {
        if (!enabled) {
            return;
        }
        if (token == null || token.trim().isEmpty()) {
            throw new IllegalStateException(
                    "aegis.id.admin.token must not be blank when admin console is enabled");
        }
        if (auditCapacity <= 0) {
            throw new IllegalStateException(
                    "aegis.id.admin.audit-capacity must be positive");
        }
        if (reconciliationCapacity <= 0) {
            throw new IllegalStateException(
                    "aegis.id.admin.reconciliation-capacity must be positive");
        }
    }
}
