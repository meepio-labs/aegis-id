package com.meepio.middleware.aegis.id.admin.failover;

import java.util.Objects;

/**
 * 一次槽入口隔离与 DB_ONLY 代次切换的完整会话快照。
 *
 * <p>该对象只保存编排证据和操作员输入，不保存权威发号状态。会话中的
 * {@code safeAuthorizedEnd} 是“已收集证据的最大值”，执行提升前仍会实时
 * 读取 DB 槽状态并做 CAS，因此会话字段不能被当成绕过 DB 权威的凭据。</p>
 *
 * <p>核心执行顺序：</p>
 * <pre>
 * start        -> 冻结槽，创建 FROZEN 会话
 * isolate      -> 物理隔离旧入口并验证，写入 ISOLATED
 * collect      -> 取 DB / 隔离器 / 操作员前沿最大值
 * promote      -> 消费审批后提升 epoch，写入 PROMOTED
 * cancel/fail  -> 提升前的终态或失败证据
 * </pre>
 */
public final class SlotFailoverSession {

    /** 服务端生成的会话 ID，也是事后审计和恢复的唯一入口。 */
    private final String sessionId;

    /** 目标场景 ID。 */
    private final String sceneId;

    /** 目标逻辑槽 ID，V1 布局范围为 0～255。 */
    private final int slotId;

    /** 发起会话时锁定的 epoch；隔离和提升都必须仍处于该代次。 */
    private final long expectedEpoch;

    /** 会话状态机；所有推进必须由 SlotFailoverStore 做 expectedStatus CAS。 */
    private final SlotFailoverStatus status;

    /** 创建会话时从 DB 读取的权威授权前沿，仅作为初始证据。 */
    private final long dbAuthorizedEnd;

    /** 隔离适配器返回的证据，例如代理变更单或封禁命令 ID。 */
    private final String isolationEvidence;

    /** 隔离适配器确认的入口前沿；可为 null，表示没有额外前沿。 */
    private final Long isolatedFrontier;

    /** 操作员显式确认的安全前沿；可为 null，表示操作员没有额外证据。 */
    private final Long operatorSafeEnd;

    /**
     * 收集阶段计算出的安全前沿。
     *
     * <p>该值等于 DB authorizedEnd、isolatedFrontier 与 operatorSafeEnd 的
     * 最大值。它只能向前，不能作为回收未使用号码的依据。</p>
     */
    private final long safeAuthorizedEnd;

    /** epoch 提升成功后的新代次；提升前为 0。 */
    private final long promotedEpoch;

    /** 服务端认证出的创建人，写入会话用于恢复和审计。 */
    private final String operator;

    /** 故障原因或工单上下文。 */
    private final String reason;

    /** 失败原因；状态为 FAILED 时必须能解释底层异常或 CAS 冲突。 */
    private final String errorMessage;

    /** 创建时间，毫秒时间戳。 */
    private final long createdAtMillis;

    /** 最后更新时间，毫秒时间戳。 */
    private final long updatedAtMillis;

    public SlotFailoverSession(String sessionId,
                               String sceneId,
                               int slotId,
                               long expectedEpoch,
                               SlotFailoverStatus status,
                               long dbAuthorizedEnd,
                               String isolationEvidence,
                               Long isolatedFrontier,
                               Long operatorSafeEnd,
                               long safeAuthorizedEnd,
                               long promotedEpoch,
                               String operator,
                               String reason,
                               String errorMessage,
                               long createdAtMillis,
                               long updatedAtMillis) {
        this.sessionId = Objects.requireNonNull(sessionId, "sessionId");
        this.sceneId = Objects.requireNonNull(sceneId, "sceneId");
        this.slotId = slotId;
        this.expectedEpoch = expectedEpoch;
        this.status = Objects.requireNonNull(status, "status");
        this.dbAuthorizedEnd = dbAuthorizedEnd;
        this.isolationEvidence = isolationEvidence;
        this.isolatedFrontier = isolatedFrontier;
        this.operatorSafeEnd = operatorSafeEnd;
        this.safeAuthorizedEnd = safeAuthorizedEnd;
        this.promotedEpoch = promotedEpoch;
        this.operator = Objects.requireNonNull(operator, "operator");
        this.reason = reason;
        this.errorMessage = errorMessage;
        this.createdAtMillis = createdAtMillis;
        this.updatedAtMillis = updatedAtMillis;
    }

    /** 创建 FROZEN 会话；后续所有字段都通过不可变拷贝方法推进。 */
    public static SlotFailoverSession frozen(String sessionId,
                                             String sceneId,
                                             int slotId,
                                             long expectedEpoch,
                                             long dbAuthorizedEnd,
                                             String operator,
                                             String reason,
                                             long nowMillis) {
        return new SlotFailoverSession(sessionId, sceneId, slotId,
                expectedEpoch, SlotFailoverStatus.FROZEN, dbAuthorizedEnd,
                null, null, null, dbAuthorizedEnd, 0L, operator, reason,
                null, nowMillis, nowMillis);
    }

    /** 写入隔离证据并推进到 ISOLATED。 */
    public SlotFailoverSession withIsolation(String evidence,
                                             Long frontier,
                                             long nowMillis) {
        return new SlotFailoverSession(sessionId, sceneId, slotId,
                expectedEpoch, SlotFailoverStatus.ISOLATED, dbAuthorizedEnd,
                evidence, frontier, operatorSafeEnd,
                safeEnd(evidence, frontier), promotedEpoch, operator, reason,
                errorMessage, createdAtMillis, nowMillis);
    }

    /** 写入操作员前沿并推进到 FRONTIER_COLLECTED。 */
    public SlotFailoverSession withCollectedFrontier(Long operatorFrontier,
                                                     long newSafeEnd,
                                                     long nowMillis) {
        return new SlotFailoverSession(sessionId, sceneId, slotId,
                expectedEpoch, SlotFailoverStatus.FRONTIER_COLLECTED,
                dbAuthorizedEnd, isolationEvidence, isolatedFrontier,
                operatorFrontier, newSafeEnd, promotedEpoch, operator,
                reason, errorMessage, createdAtMillis, nowMillis);
    }

    /** 提升前先推进到 PROMOTING；该状态用于标记审批已被消费。 */
    public SlotFailoverSession withPromoting(long nowMillis) {
        return new SlotFailoverSession(sessionId, sceneId, slotId,
                expectedEpoch, SlotFailoverStatus.PROMOTING,
                dbAuthorizedEnd, isolationEvidence, isolatedFrontier,
                operatorSafeEnd, safeAuthorizedEnd, promotedEpoch,
                operator, reason, errorMessage, createdAtMillis, nowMillis);
    }

    /** 提升成功后写入新代次并进入终态 PROMOTED。 */
    public SlotFailoverSession withPromoted(long newEpoch,
                                            long newAuthorizedEnd,
                                            long nowMillis) {
        return new SlotFailoverSession(sessionId, sceneId, slotId,
                expectedEpoch, SlotFailoverStatus.PROMOTED, dbAuthorizedEnd,
                isolationEvidence, isolatedFrontier, operatorSafeEnd,
                newAuthorizedEnd, newEpoch, operator, reason,
                errorMessage, createdAtMillis, nowMillis);
    }

    /** 推进到 CANCELED，保留已有隔离和前沿证据。 */
    public SlotFailoverSession withCanceled(long nowMillis) {
        return new SlotFailoverSession(sessionId, sceneId, slotId,
                expectedEpoch, SlotFailoverStatus.CANCELED,
                dbAuthorizedEnd, isolationEvidence, isolatedFrontier,
                operatorSafeEnd, safeAuthorizedEnd, promotedEpoch,
                operator, reason, errorMessage, createdAtMillis, nowMillis);
    }

    /** 推进到 FAILED，errorMessage 是事后解释的关键证据。 */
    public SlotFailoverSession withFailed(String newErrorMessage,
                                          long nowMillis) {
        return new SlotFailoverSession(sessionId, sceneId, slotId,
                expectedEpoch, SlotFailoverStatus.FAILED, dbAuthorizedEnd,
                isolationEvidence, isolatedFrontier, operatorSafeEnd,
                safeAuthorizedEnd, promotedEpoch, operator, reason,
                newErrorMessage, createdAtMillis, nowMillis);
    }

    /** 判断会话是否仍可能继续执行；PROMOTED / FAILED / CANCELED 是终态。 */
    public boolean isTerminal() {
        return status == SlotFailoverStatus.PROMOTED
                || status == SlotFailoverStatus.FAILED
                || status == SlotFailoverStatus.CANCELED;
    }

    /** 计算隔离阶段的安全前沿，只允许向前，不允许覆盖已有 DB 边界。 */
    private long safeEnd(String evidence, Long frontier) {
        long candidate = safeAuthorizedEnd;
        if (frontier != null && frontier > candidate) {
            candidate = frontier;
        }
        return candidate;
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

    public SlotFailoverStatus getStatus() {
        return status;
    }

    public long getDbAuthorizedEnd() {
        return dbAuthorizedEnd;
    }

    public String getIsolationEvidence() {
        return isolationEvidence;
    }

    public Long getIsolatedFrontier() {
        return isolatedFrontier;
    }

    public Long getOperatorSafeEnd() {
        return operatorSafeEnd;
    }

    public long getSafeAuthorizedEnd() {
        return safeAuthorizedEnd;
    }

    public long getPromotedEpoch() {
        return promotedEpoch;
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
