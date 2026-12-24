package com.meepio.middleware.aegis.id.admin.failover.entity;

import java.util.Date;

/**
 * {@code id_slot_failover_session} 表的 MyBatis 映射对象。
 *
 * <p>实体层不包含业务判断。状态字符串、前沿证据和错误信息在
 * {@code MyBatisSlotFailoverStore} 中与领域对象互转；数据库只负责持久化
 * 和并发 CAS。</p>
 */
public final class SlotFailoverSessionEntity {

    /** 会话唯一 ID。 */
    private String sessionId;

    /** 目标场景 ID。 */
    private String sceneId;

    /** 目标逻辑槽 ID。 */
    private Integer slotId;

    /** 会话创建时锁定的 epoch。 */
    private Long expectedEpoch;

    /** 会话状态，存储枚举名称。 */
    private String status;

    /** 创建会话时的 DB 授权前沿。 */
    private Long dbAuthorizedEnd;

    /** 隔离适配器返回的证据。 */
    private String isolationEvidence;

    /** 隔离适配器确认的入口前沿。 */
    private Long isolatedFrontier;

    /** 操作员显式确认的安全前沿。 */
    private Long operatorSafeEnd;

    /** 会话内计算出的安全授权前沿。 */
    private Long safeAuthorizedEnd;

    /** 提升成功后的新 epoch。 */
    private Long promotedEpoch;

    /** 会话创建人，来自服务端认证主体。 */
    private String operator;

    /** 故障原因。 */
    private String reason;

    /** 失败原因。 */
    private String errorMessage;

    /** 创建时间，毫秒时间戳。 */
    private Long createdAtMillis;

    /** 最后更新时间，毫秒时间戳。 */
    private Long updatedAtMillis;

    /** 数据库记录写入时间。 */
    private Date recordedAt;

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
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

    public Long getExpectedEpoch() {
        return expectedEpoch;
    }

    public void setExpectedEpoch(Long expectedEpoch) {
        this.expectedEpoch = expectedEpoch;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Long getDbAuthorizedEnd() {
        return dbAuthorizedEnd;
    }

    public void setDbAuthorizedEnd(Long dbAuthorizedEnd) {
        this.dbAuthorizedEnd = dbAuthorizedEnd;
    }

    public String getIsolationEvidence() {
        return isolationEvidence;
    }

    public void setIsolationEvidence(String isolationEvidence) {
        this.isolationEvidence = isolationEvidence;
    }

    public Long getIsolatedFrontier() {
        return isolatedFrontier;
    }

    public void setIsolatedFrontier(Long isolatedFrontier) {
        this.isolatedFrontier = isolatedFrontier;
    }

    public Long getOperatorSafeEnd() {
        return operatorSafeEnd;
    }

    public void setOperatorSafeEnd(Long operatorSafeEnd) {
        this.operatorSafeEnd = operatorSafeEnd;
    }

    public Long getSafeAuthorizedEnd() {
        return safeAuthorizedEnd;
    }

    public void setSafeAuthorizedEnd(Long safeAuthorizedEnd) {
        this.safeAuthorizedEnd = safeAuthorizedEnd;
    }

    public Long getPromotedEpoch() {
        return promotedEpoch;
    }

    public void setPromotedEpoch(Long promotedEpoch) {
        this.promotedEpoch = promotedEpoch;
    }

    public String getOperator() {
        return operator;
    }

    public void setOperator(String operator) {
        this.operator = operator;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public Long getCreatedAtMillis() {
        return createdAtMillis;
    }

    public void setCreatedAtMillis(Long createdAtMillis) {
        this.createdAtMillis = createdAtMillis;
    }

    public Long getUpdatedAtMillis() {
        return updatedAtMillis;
    }

    public void setUpdatedAtMillis(Long updatedAtMillis) {
        this.updatedAtMillis = updatedAtMillis;
    }

    public Date getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(Date recordedAt) {
        this.recordedAt = recordedAt;
    }
}
