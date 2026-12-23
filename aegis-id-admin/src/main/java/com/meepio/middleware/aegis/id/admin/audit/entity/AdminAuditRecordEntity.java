package com.meepio.middleware.aegis.id.admin.audit.entity;

import java.util.Date;

/**
 * {@code id_admin_audit_record} 表的 MyBatis 映射对象。
 *
 * <p>同一 operationId 会写入多条快照（SUBMITTED / SUCCESS / FAILED），
 * 主键由 operationId + recordSeq 组成，因此审计历史是不可变的追加日志；
 * 查询层只把每个 operationId 的最大 recordSeq 视为当前结果。</p>
 */
public final class AdminAuditRecordEntity {
    /** 服务端生成的操作唯一 ID。 */
    private String operationId;
    /** 同一操作内的快照序号，从 1 开始递增。 */
    private int recordSeq;
    /** 操作类型，例如 CREATE_SCENE / FREEZE_SLOT / AUDIT_EXPORT。 */
    private String operationType;
    /** 目标场景；查询类操作可为 null。 */
    private String sceneId;
    /** 目标槽；场景级操作为 null。 */
    private Integer slotId;
    /** 服务端认证出的可信操作人。 */
    private String operator;
    /** 认证来源，例如 LOCAL_TOKEN / SSO / COMPANY_RBAC。 */
    private String principalSource;
    /** 操作原因，用于故障复盘和合规追溯。 */
    private String reason;
    /** 当前快照状态：SUBMITTED / SUCCESS / FAILED。 */
    private String status;
    /** 业务时间戳，单位毫秒。 */
    private long timestampMillis;
    /** 成功或失败的补充说明；失败时通常为异常消息。 */
    private String message;
    /** 审计快照落库时间，与业务时间戳分开存储。 */
    private Date recordedAt;

    public String getOperationId() {
        return operationId;
    }

    public void setOperationId(String operationId) {
        this.operationId = operationId;
    }

    public int getRecordSeq() {
        return recordSeq;
    }

    public void setRecordSeq(int recordSeq) {
        this.recordSeq = recordSeq;
    }

    public String getOperationType() {
        return operationType;
    }

    public void setOperationType(String operationType) {
        this.operationType = operationType;
    }

    public String getSceneId() {
        return sceneId;
    }

    public void setSceneId(String sceneId) {
        this.sceneId = sceneId;
    }

    public Integer getSlotId() {
        return slotId;
    }

    public void setSlotId(Integer slotId) {
        this.slotId = slotId;
    }

    public String getOperator() {
        return operator;
    }

    public void setOperator(String operator) {
        this.operator = operator;
    }

    public String getPrincipalSource() {
        return principalSource;
    }

    public void setPrincipalSource(String principalSource) {
        this.principalSource = principalSource;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public long getTimestampMillis() {
        return timestampMillis;
    }

    public void setTimestampMillis(long timestampMillis) {
        this.timestampMillis = timestampMillis;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public Date getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(Date recordedAt) {
        this.recordedAt = recordedAt;
    }
}
