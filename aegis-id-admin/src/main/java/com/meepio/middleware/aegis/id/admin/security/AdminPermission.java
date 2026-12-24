package com.meepio.middleware.aegis.id.admin.security;

/**
 * 管理后台权限点。
 *
 * <p>权限点以“能力”为粒度，而不是以 URL 为粒度。原因是同一个能力可能被
 * HTTP、未来管理后台 UI 或内部运维脚本复用；如果权限绑定 URL，后续改路由
 * 就会悄悄改变安全边界。</p>
 *
 * <p>当前只覆盖已实现的控制面能力。槽迁移、审计导出、审批流等能力落地时
 * 必须新增权限点，不允许复用宽泛的写权限绕过权限矩阵。</p>
 */
public enum AdminPermission {

    /** 查看场景契约和场景级授权列表。 */
    SCENE_READ,

    /** 创建场景、创建槽、关闭场景。 */
    SCENE_WRITE,

    /** 查看槽状态和槽级观测数据。 */
    SLOT_READ,

    /** 查看严格连号独立序列状态。该权限不隐含任何写或修复能力。 */
    STRICT_SEQUENCE_READ,

    /** 冻结槽。这是值班止损动作，授权后应尽量短路径执行。 */
    SLOT_FREEZE,

    /** 恢复冻结槽。该动作仍需请求中的审批确认字段。 */
    SLOT_RESUME,

    /** 提升 epoch 并切换 DB_ONLY。这是最高风险控制面动作。 */
    SLOT_PROMOTE_DB_ONLY,

    /**
     * 从 DB_ONLY 受控恢复 NORMAL。
     *
     * <p>该动作会发布新路由并废弃当前 DB_ONLY 小批，未消费尾部永久跳号；
     * 必须与普通 SLOT_RESUME 分离，避免把冻结槽恢复误用于故障代次恢复。</p>
     */
    SLOT_RECOVER_DB_ONLY,

    /**
     * 编排槽入口隔离与 DB_ONLY 切换会话。
     *
     * <p>该权限覆盖冻结、隔离登记、前沿收集、提升和取消。它与直接提升
     * 权限分离，便于公司 RBAC 只把完整故障恢复流程授予平台运营。</p>
     */
    SLOT_FAILOVER_ORCHESTRATE,

    /**
     * 编排 DB_ONLY 槽恢复会话。
     *
     * <p>该权限覆盖新 Redis bucket 就绪验证、旧入口隔离、审批后恢复和
     * 取消。它与一次性恢复权限分离，便于平台把完整证据链流程单独授权给
     * 平台运营，而不会让所有能直接恢复的人绕过编排。</p>
     */
    SLOT_RECOVERY_ORCHESTRATE,

    /** 查询 range 授权详情。 */
    RANGE_READ,

    /** 查询 alloc 观测详情。观测值只用于对账，不允许回收号码。 */
    ALLOCATION_READ,

    /** 查询对账执行历史和单次报告。 */
    RECONCILIATION_READ,

    /** 触发单槽只读对账。对账不修改状态，但可能消耗 DB / Redis 读资源。 */
    RECONCILIATION_EXECUTE,

    /** 查询管理操作审计。 */
    AUDIT_READ,

    /**
     * 导出管理操作审计。
     *
     * <p>导出是读取型高危动作，可能带出操作人、原因和故障信息，因此与
     * AUDIT_READ 分离，不能因为能查看审计就默认能批量导出。</p>
     */
    AUDIT_EXPORT,

    /** 查询内置管理审批单和审批历史。 */
    APPROVAL_READ,

    /** 提交或撤销高危操作审批申请。撤销仅允许发起人操作。 */
    APPROVAL_REQUEST,

    /**
     * 审批或拒绝高危操作申请。
     *
     * <p>该权限只表示“可成为审批人”，服务仍强制审批人不能是发起人；
     * 审批通过也不会绕过原高危操作所需的执行权限。</p>
     */
    APPROVAL_DECIDE,

    /** 查询平台事件、事件详情和恢复建议。 */
    INCIDENT_READ,

    /**
     * 查询生产观测报表。
     *
     * <p>报表聚合重复、跳号、停滞、恢复延迟和容量五类证据。它是只读
     * 能力，但可能暴露业务样本键、槽容量和故障窗口，因此独立于普通槽
     * 状态读取，便于公司 RBAC 精确授权。</p>
     */
    OBSERVATION_REPORT_READ,

    /**
     * 接手平台事件。
     *
     * <p>接手只推进事件状态，不改变发号权威状态，因此与关闭权限分离。</p>
     */
    INCIDENT_ACK,

    /**
     * 关闭平台事件。
     *
     * <p>关闭代表处理结论已经完成，必须保留根因、审批单和业务补偿证据。</p>
     */
    INCIDENT_RESOLVE
}
