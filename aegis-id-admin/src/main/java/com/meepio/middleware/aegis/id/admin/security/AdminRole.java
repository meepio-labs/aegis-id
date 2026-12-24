package com.meepio.middleware.aegis.id.admin.security;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * 管理后台内置角色。
 *
 * <p>角色是权限的默认打包，不是权限的来源。自定义 SSO / RBAC 实现可以在
 * {@link AdminPrincipal} 中返回公司权限系统映射后的角色；如果内置角色无法
 * 表达公司模型，应实现 {@link AdminSecurityManager#requirePermission}，由
 * 外部权限系统直接判断 {@link AdminPermission}。</p>
 *
 * <p>当前角色只做能力分级，不做资源级隔离。“业务研发只能查看自有场景”
 * 需要后续接入场景归属模型后实现，不能提前宣称已支持。</p>
 */
public enum AdminRole {

    /** 只读观察角色：查看场景、槽、授权、对账和审计。 */
    VIEWER(EnumSet.of(
            AdminPermission.SCENE_READ,
            AdminPermission.SLOT_READ,
            AdminPermission.STRICT_SEQUENCE_READ,
            AdminPermission.RANGE_READ,
            AdminPermission.ALLOCATION_READ,
            AdminPermission.RECONCILIATION_READ,
            AdminPermission.RECONCILIATION_EXECUTE,
            AdminPermission.AUDIT_READ,
            AdminPermission.APPROVAL_READ,
            AdminPermission.INCIDENT_READ,
            AdminPermission.OBSERVATION_REPORT_READ,
            AdminPermission.OBSERVATION_TREND_READ)),

    /** 值班角色：只读能力之外可以执行冻结和手动对账。 */
    ONCALL(EnumSet.of(
            AdminPermission.SCENE_READ,
            AdminPermission.SLOT_READ,
            AdminPermission.STRICT_SEQUENCE_READ,
            AdminPermission.RANGE_READ,
            AdminPermission.ALLOCATION_READ,
            AdminPermission.RECONCILIATION_READ,
            AdminPermission.RECONCILIATION_EXECUTE,
            AdminPermission.AUDIT_READ,
            AdminPermission.SLOT_FREEZE,
            AdminPermission.APPROVAL_READ,
            AdminPermission.APPROVAL_REQUEST,
            AdminPermission.INCIDENT_READ,
            AdminPermission.INCIDENT_ACK,
            AdminPermission.OBSERVATION_REPORT_READ,
            AdminPermission.OBSERVATION_TREND_READ,
            AdminPermission.OBSERVATION_ALERT_EVALUATE,
            AdminPermission.OBSERVATION_ALERT_NOTIFY)),

    /** 平台运营角色：可执行场景写操作和槽恢复。 */
    OPERATOR(EnumSet.of(
            AdminPermission.SCENE_READ,
            AdminPermission.SCENE_WRITE,
            AdminPermission.SLOT_READ,
            AdminPermission.STRICT_SEQUENCE_READ,
            AdminPermission.RANGE_READ,
            AdminPermission.ALLOCATION_READ,
            AdminPermission.RECONCILIATION_READ,
            AdminPermission.RECONCILIATION_EXECUTE,
            AdminPermission.AUDIT_READ,
            AdminPermission.SLOT_FREEZE,
            AdminPermission.SLOT_RESUME,
            AdminPermission.SLOT_RECOVER_DB_ONLY,
            AdminPermission.SLOT_FAILOVER_ORCHESTRATE,
            AdminPermission.SLOT_RECOVERY_ORCHESTRATE,
            AdminPermission.APPROVAL_READ,
            AdminPermission.APPROVAL_REQUEST,
            AdminPermission.APPROVAL_DECIDE,
            AdminPermission.INCIDENT_READ,
            AdminPermission.INCIDENT_ACK,
            AdminPermission.INCIDENT_RESOLVE,
            AdminPermission.OBSERVATION_REPORT_READ,
            AdminPermission.OBSERVATION_TREND_READ,
            AdminPermission.OBSERVATION_ALERT_EVALUATE,
            AdminPermission.OBSERVATION_ALERT_NOTIFY,
            AdminPermission.REPORT_EXPORT_SUBMIT,
            AdminPermission.REPORT_EXPORT_READ)),

    /** 平台管理员：当前已实现控制面的全部权限。 */
    ADMIN(EnumSet.allOf(AdminPermission.class)),

    /**
     * 审计人员角色：可查看和导出审计证据，但不具备任何发号控制能力。
     *
     * <p>该角色对应安全、合规和事后复盘人员；如需资源级隔离，仍应由
     * 公司 SSO / RBAC 在外部系统中进一步限制可见范围。</p>
     */
    AUDITOR(EnumSet.of(
            AdminPermission.SCENE_READ,
            AdminPermission.SLOT_READ,
            AdminPermission.STRICT_SEQUENCE_READ,
            AdminPermission.RANGE_READ,
            AdminPermission.ALLOCATION_READ,
            AdminPermission.RECONCILIATION_READ,
            AdminPermission.AUDIT_READ,
            AdminPermission.AUDIT_EXPORT,
            AdminPermission.APPROVAL_READ,
            AdminPermission.INCIDENT_READ,
            AdminPermission.OBSERVATION_REPORT_READ,
            AdminPermission.OBSERVATION_TREND_READ,
            AdminPermission.REPORT_EXPORT_SUBMIT,
            AdminPermission.REPORT_EXPORT_READ));

    /** 该角色的默认权限集合。构造后不可修改。 */
    private final Set<AdminPermission> permissions;

    AdminRole(Set<AdminPermission> permissions) {
        this.permissions = Collections.unmodifiableSet(
                EnumSet.copyOf(permissions));
    }

    /** 判断角色是否默认包含某个权限点。 */
    public boolean implies(AdminPermission permission) {
        return permission != null && permissions.contains(permission);
    }

    /** 返回不可变权限集合，供自定义管理器或测试检查。 */
    public Set<AdminPermission> getPermissions() {
        return permissions;
    }
}
