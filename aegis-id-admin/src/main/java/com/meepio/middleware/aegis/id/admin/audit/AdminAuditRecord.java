package com.meepio.middleware.aegis.id.admin.audit;

/**
 * 一条管理操作审计记录。
 *
 * <p>审计记录是不可变快照。控制面先记录 SUBMITTED，再根据执行结果记录
 * SUCCESS 或 FAILED；如果进程在动作提交后崩溃，审计层应能保留至少一个
 * 未终态记录，供事后恢复和复盘。</p>
 */
public final class AdminAuditRecord {

    /** 服务端生成的操作唯一 ID，用于把请求、响应和审计串联起来。 */
    private final String operationId;

    /** 操作类型，例如 CREATE_SCENE、FREEZE_SLOT、PROMOTE_DB_ONLY。 */
    private final String operationType;

    /** 目标场景；查询类操作可为 null。 */
    private final String sceneId;

    /** 目标槽；场景级操作为 null。 */
    private final Integer slotId;

    /**
     * 可信操作人。
     *
     * <p>自安全底座引入后，该字段来自服务端认证主体，不再取请求体中的
     * operator 字段。这样调用方无法伪造审计中的操作人。</p>
     */
    private final String operator;

    /** 认证来源，例如 LOCAL_TOKEN / SSO / COMPANY_RBAC，用于解释审计证据。 */
    private final String principalSource;

    /** 操作原因。写操作必须非空，用于故障复盘和审批追踪。 */
    private final String reason;

    /** 当前审计状态。 */
    private final AdminAuditStatus status;

    /** 审计时间戳，单位毫秒。 */
    private final long timestampMillis;

    /** 成功或失败的补充说明；失败时通常为异常消息。 */
    private final String message;

    public AdminAuditRecord(String operationId, String operationType, String sceneId,
                            Integer slotId, String operator, String reason,
                            AdminAuditStatus status, long timestampMillis,
                            String message) {
        this(operationId, operationType, sceneId, slotId, operator, null,
                reason, status, timestampMillis, message);
    }

    /**
     * 创建带认证来源的审计记录。
     *
     * @param principalSource 服务端认证来源；旧调用路径可为 null
     */
    public AdminAuditRecord(String operationId, String operationType, String sceneId,
                            Integer slotId, String operator, String principalSource,
                            String reason, AdminAuditStatus status,
                            long timestampMillis, String message) {
        this.operationId = operationId;
        this.operationType = operationType;
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.operator = operator;
        this.principalSource = principalSource;
        this.reason = reason;
        this.status = status;
        this.timestampMillis = timestampMillis;
        this.message = message;
    }

    /**
     * 基于当前记录生成新的状态快照。
     *
     * <p>用于 SUBMITTED -> SUCCESS / FAILED 的状态推进。保留原操作身份，
     * 只允许更新状态、时间和说明，避免审计记录被随意改写。</p>
     */
    public AdminAuditRecord withStatus(AdminAuditStatus newStatus,
                                       long newTimestampMillis,
                                       String newMessage) {
        return new AdminAuditRecord(operationId, operationType, sceneId, slotId,
                operator, principalSource, reason, newStatus,
                newTimestampMillis, newMessage);
    }

    public String getOperationId() {
        return operationId;
    }

    public String getOperationType() {
        return operationType;
    }

    public String getSceneId() {
        return sceneId;
    }

    public Integer getSlotId() {
        return slotId;
    }

    public String getOperator() {
        return operator;
    }

    public String getPrincipalSource() {
        return principalSource;
    }

    public String getReason() {
        return reason;
    }

    public AdminAuditStatus getStatus() {
        return status;
    }

    public long getTimestampMillis() {
        return timestampMillis;
    }

    public String getMessage() {
        return message;
    }
}
