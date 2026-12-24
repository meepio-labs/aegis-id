package com.meepio.middleware.aegis.id.admin.recovery;

import java.util.Objects;

/**
 * 一次 DB_ONLY 槽受控恢复的完整会话快照。
 *
 * <p>会话只保存恢复证据和操作员输入，不是发号权威状态。执行恢复前仍会
 * 实时读取 DB 槽状态，并要求 epoch 与 routeVersion 精确匹配；会话字段不能
 * 成为绕过 DB CAS 的凭据。</p>
 *
 * <p>核心执行流程：</p>
 * <pre>
 * start         -> 校验 DB_ONLY 身份并创建 CREATED 会话
 * verifyRedis   -> 就绪管理器独立验证新 bucket，推进 REDIS_READY
 * isolateOldEntry -> 物理隔离并验证旧入口，推进 OLD_ENTRY_ISOLATED
 * recover       -> 消费审批后先推进 RECOVERING，再调用权威恢复原语
 * cancel/fail   -> 恢复前取消或失败留痕
 * </pre>
 */
public final class SlotRecoverySession {

    /** 服务端生成的会话 ID，是审计、恢复和查询的唯一入口。 */
    private final String sessionId;

    /** 目标场景 ID。 */
    private final String sceneId;

    /** 目标逻辑槽 ID；V1 布局范围为 0～255。 */
    private final int slotId;

    /** 会话锁定的 epoch。恢复不提升 epoch，身份变化必须拒绝执行。 */
    private final long expectedEpoch;

    /** 会话锁定的路由版本；权威恢复前必须仍精确匹配。 */
    private final long expectedRouteVersion;

    /** 状态机；所有推进必须通过 Store 的 expectedStatus CAS 完成。 */
    private final SlotRecoveryStatus status;

    /** 创建会话时从 DB 读取的权威授权前沿，仅作为恢复证据。 */
    private final long dbAuthorizedEnd;

    /** 操作员声明并最终由就绪管理器验证的新 Redis bucket。 */
    private final String newRedisBucket;

    /** 新 Redis bucket 就绪探测返回的可审计证据。 */
    private final String redisReadyEvidence;

    /** 旧入口隔离适配器返回的可审计证据。 */
    private final String oldEntryIsolationEvidence;

    /** 权威恢复成功后的新 routeVersion；恢复前为 0。 */
    private final long recoveredRouteVersion;

    /** 服务端认证出的创建人；请求体不能伪造该身份。 */
    private final String operator;

    /** 恢复原因，应包含事件单、工单或审批上下文。 */
    private final String reason;

    /** 失败原因；FAILED 状态必须能解释底层异常或 CAS 冲突。 */
    private final String errorMessage;

    /** 会话创建时间，毫秒时间戳。 */
    private final long createdAtMillis;

    /** 会话最后更新时间，毫秒时间戳。 */
    private final long updatedAtMillis;

    public SlotRecoverySession(String sessionId,
                               String sceneId,
                               int slotId,
                               long expectedEpoch,
                               long expectedRouteVersion,
                               SlotRecoveryStatus status,
                               long dbAuthorizedEnd,
                               String newRedisBucket,
                               String redisReadyEvidence,
                               String oldEntryIsolationEvidence,
                               long recoveredRouteVersion,
                               String operator,
                               String reason,
                               String errorMessage,
                               long createdAtMillis,
                               long updatedAtMillis) {
        this.sessionId = Objects.requireNonNull(sessionId, "sessionId");
        this.sceneId = Objects.requireNonNull(sceneId, "sceneId");
        this.slotId = slotId;
        this.expectedEpoch = expectedEpoch;
        this.expectedRouteVersion = expectedRouteVersion;
        this.status = Objects.requireNonNull(status, "status");
        this.dbAuthorizedEnd = dbAuthorizedEnd;
        this.newRedisBucket = Objects.requireNonNull(newRedisBucket,
                "newRedisBucket");
        this.redisReadyEvidence = redisReadyEvidence;
        this.oldEntryIsolationEvidence = oldEntryIsolationEvidence;
        this.recoveredRouteVersion = recoveredRouteVersion;
        this.operator = Objects.requireNonNull(operator, "operator");
        this.reason = Objects.requireNonNull(reason, "reason");
        this.errorMessage = errorMessage;
        this.createdAtMillis = createdAtMillis;
        this.updatedAtMillis = updatedAtMillis;
    }

    /** 创建初始 CREATED 会话；后续所有字段都通过不可变拷贝推进。 */
    public static SlotRecoverySession created(String sessionId,
                                              String sceneId,
                                              int slotId,
                                              long expectedEpoch,
                                              long expectedRouteVersion,
                                              long dbAuthorizedEnd,
                                              String newRedisBucket,
                                              String operator,
                                              String reason,
                                              long nowMillis) {
        return new SlotRecoverySession(sessionId, sceneId, slotId,
                expectedEpoch, expectedRouteVersion, SlotRecoveryStatus.CREATED,
                dbAuthorizedEnd, newRedisBucket, null, null, 0L, operator,
                reason, null, nowMillis, nowMillis);
    }

    /** 写入新 Redis bucket 就绪证据，并推进到 REDIS_READY。 */
    public SlotRecoverySession withRedisReady(String evidence,
                                              long nowMillis) {
        return new SlotRecoverySession(sessionId, sceneId, slotId,
                expectedEpoch, expectedRouteVersion,
                SlotRecoveryStatus.REDIS_READY, dbAuthorizedEnd,
                newRedisBucket, evidence, oldEntryIsolationEvidence,
                recoveredRouteVersion, operator, reason, errorMessage,
                createdAtMillis, nowMillis);
    }

    /** 写入旧入口隔离证据，并推进到 OLD_ENTRY_ISOLATED。 */
    public SlotRecoverySession withOldEntryIsolated(String evidence,
                                                    long nowMillis) {
        return new SlotRecoverySession(sessionId, sceneId, slotId,
                expectedEpoch, expectedRouteVersion,
                SlotRecoveryStatus.OLD_ENTRY_ISOLATED, dbAuthorizedEnd,
                newRedisBucket, redisReadyEvidence, evidence,
                recoveredRouteVersion, operator, reason, errorMessage,
                createdAtMillis, nowMillis);
    }

    /**
     * 审批消费后、权威恢复前推进到 RECOVERING。
     *
     * <p>该状态专门用于标记崩溃窗口。若进程在此处宕机，会话必须留给人工
     * 对账，不能被自动恢复流程覆盖。</p>
     */
    public SlotRecoverySession withRecovering(long nowMillis) {
        return new SlotRecoverySession(sessionId, sceneId, slotId,
                expectedEpoch, expectedRouteVersion,
                SlotRecoveryStatus.RECOVERING, dbAuthorizedEnd,
                newRedisBucket, redisReadyEvidence,
                oldEntryIsolationEvidence, recoveredRouteVersion, operator,
                reason, errorMessage, createdAtMillis, nowMillis);
    }

    /** 恢复成功后写入新 routeVersion，并进入 RECOVERED 终态。 */
    public SlotRecoverySession withRecovered(long newRouteVersion,
                                             long nowMillis) {
        return new SlotRecoverySession(sessionId, sceneId, slotId,
                expectedEpoch, expectedRouteVersion,
                SlotRecoveryStatus.RECOVERED, dbAuthorizedEnd,
                newRedisBucket, redisReadyEvidence,
                oldEntryIsolationEvidence, newRouteVersion, operator,
                reason, errorMessage, createdAtMillis, nowMillis);
    }

    /** 恢复前取消；槽保持 DB_ONLY，已有证据全部保留。 */
    public SlotRecoverySession withCanceled(long nowMillis) {
        return new SlotRecoverySession(sessionId, sceneId, slotId,
                expectedEpoch, expectedRouteVersion,
                SlotRecoveryStatus.CANCELED, dbAuthorizedEnd,
                newRedisBucket, redisReadyEvidence,
                oldEntryIsolationEvidence, recoveredRouteVersion, operator,
                reason, errorMessage, createdAtMillis, nowMillis);
    }

    /** 写入失败证据并进入 FAILED 终态。 */
    public SlotRecoverySession withFailed(String newErrorMessage,
                                          long nowMillis) {
        return new SlotRecoverySession(sessionId, sceneId, slotId,
                expectedEpoch, expectedRouteVersion,
                SlotRecoveryStatus.FAILED, dbAuthorizedEnd, newRedisBucket,
                redisReadyEvidence, oldEntryIsolationEvidence,
                recoveredRouteVersion, operator, reason, newErrorMessage,
                createdAtMillis, nowMillis);
    }

    /** 判断是否为终态；RECOVERED / CANCELED / FAILED 不能继续推进。 */
    public boolean isTerminal() {
        return status == SlotRecoveryStatus.RECOVERED
                || status == SlotRecoveryStatus.CANCELED
                || status == SlotRecoveryStatus.FAILED;
    }

    /**
     * 计算跨进程“同槽只允许一个活跃恢复会话”的唯一键。
     *
     * <p>非终态返回 {@code sceneId:slotId}；终态返回 null。DB 唯一索引允许多个
     * null，因此历史终态可以保留，活跃会话却只能有一个。</p>
     */
    public String activeScope() {
        return isTerminal() ? null : sceneId + ":" + slotId;
    }

    public String getSessionId() {
        return sessionId;
    }

    public String getSceneId() {
        return sceneId;
    }

    public int getSlotId() {
        return slotId;
    }

    public long getExpectedEpoch() {
        return expectedEpoch;
    }

    public long getExpectedRouteVersion() {
        return expectedRouteVersion;
    }

    public SlotRecoveryStatus getStatus() {
        return status;
    }

    public long getDbAuthorizedEnd() {
        return dbAuthorizedEnd;
    }

    public String getNewRedisBucket() {
        return newRedisBucket;
    }

    public String getRedisReadyEvidence() {
        return redisReadyEvidence;
    }

    public String getOldEntryIsolationEvidence() {
        return oldEntryIsolationEvidence;
    }

    public long getRecoveredRouteVersion() {
        return recoveredRouteVersion;
    }

    public String getOperator() {
        return operator;
    }

    public String getReason() {
        return reason;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public long getCreatedAtMillis() {
        return createdAtMillis;
    }

    public long getUpdatedAtMillis() {
        return updatedAtMillis;
    }
}
