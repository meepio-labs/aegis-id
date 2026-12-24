package com.meepio.middleware.aegis.id.admin.recovery.entity;

import java.util.Date;

/**
 * DB_ONLY 槽恢复会话表的 MyBatis 实体。
 *
 * <p>该实体是持久化边界对象；业务层不直接修改它。所有字段都保持与
 * {@code id_slot_recovery_session} 表一一对应，activeScope 由业务会话状态
 * 计算，用于数据库层强制“同槽只允许一个活跃恢复会话”。</p>
 */
public final class SlotRecoverySessionEntity {

    /** 恢复会话唯一 ID。 */
    private String sessionId;

    /** 目标场景 ID。 */
    private String sceneId;

    /** 目标逻辑槽 ID。 */
    private Integer slotId;

    /** 会话锁定的 epoch。 */
    private Long expectedEpoch;

    /** 会话锁定的 routeVersion。 */
    private Long expectedRouteVersion;

    /** 当前状态，取值为 SlotRecoveryStatus 名称。 */
    private String status;

    /** 创建时的 DB 权威授权前沿。 */
    private Long dbAuthorizedEnd;

    /** 声明并验证的新 Redis bucket。 */
    private String newRedisBucket;

    /** 新 Redis 就绪探测证据。 */
    private String redisReadyEvidence;

    /** 旧入口隔离证据。 */
    private String oldEntryIsolationEvidence;

    /** 恢复成功后的新 routeVersion。 */
    private Long recoveredRouteVersion;

    /** 服务端认证出的操作人。 */
    private String operator;

    /** 恢复原因。 */
    private String reason;

    /** 失败原因。 */
    private String errorMessage;

    /** 创建时间，毫秒时间戳。 */
    private Long createdAtMillis;

    /** 更新时间，毫秒时间戳。 */
    private Long updatedAtMillis;

    /**
     * 活跃槽占位。
     *
     * <p>非终态为 {@code sceneId:slotId}，终态为 null。数据库唯一索引允许多个
     * null，因此历史会话可保留，但同一槽不能同时存在两个非终态恢复。</p>
     */
    private String activeScope;

    /** DB 写入时间；由数据库或存储实现填充。 */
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

    public Long getExpectedRouteVersion() {
        return expectedRouteVersion;
    }

    public void setExpectedRouteVersion(Long expectedRouteVersion) {
        this.expectedRouteVersion = expectedRouteVersion;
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

    public String getNewRedisBucket() {
        return newRedisBucket;
    }

    public void setNewRedisBucket(String newRedisBucket) {
        this.newRedisBucket = newRedisBucket;
    }

    public String getRedisReadyEvidence() {
        return redisReadyEvidence;
    }

    public void setRedisReadyEvidence(String redisReadyEvidence) {
        this.redisReadyEvidence = redisReadyEvidence;
    }

    public String getOldEntryIsolationEvidence() {
        return oldEntryIsolationEvidence;
    }

    public void setOldEntryIsolationEvidence(
            String oldEntryIsolationEvidence) {
        this.oldEntryIsolationEvidence = oldEntryIsolationEvidence;
    }

    public Long getRecoveredRouteVersion() {
        return recoveredRouteVersion;
    }

    public void setRecoveredRouteVersion(Long recoveredRouteVersion) {
        this.recoveredRouteVersion = recoveredRouteVersion;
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

    public String getActiveScope() {
        return activeScope;
    }

    public void setActiveScope(String activeScope) {
        this.activeScope = activeScope;
    }

    public Date getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(Date recordedAt) {
        this.recordedAt = recordedAt;
    }
}
