package com.meepio.middleware.aegis.id.admin.recovery;

/**
 * 新 Redis bucket 就绪探测命令。
 *
 * <p>命令描述“要验证哪个槽的哪个 DB_ONLY 身份”和操作员声明的目标
 * bucket，不携带任何修改 DB 状态的参数。真实适配器应连接目标 Redis，
 * 独立确认 bucket 存在、路由元数据可用、写入口健康，并返回可审计证据。</p>
 */
public final class RedisRecoveryReadinessCommand {

    /** 目标场景 ID。 */
    private final String sceneId;

    /** 目标逻辑槽 ID。 */
    private final int slotId;

    /** 当前 DB_ONLY 槽的 epoch；适配器必须拒绝旧代次或错误代次。 */
    private final long expectedEpoch;

    /** 当前 DB_ONLY 槽的路由版本；适配器必须精确校验。 */
    private final long expectedRouteVersion;

    /** 操作员声明的新 Redis bucket。 */
    private final String newRedisBucket;

    /** 服务端认证出的操作人，不能由请求体伪造。 */
    private final String operator;

    /** 恢复原因，应包含事件单或工单上下文。 */
    private final String reason;

    /** 操作员提供的辅助证据，例如 bucket 初始化工单号。 */
    private final String operatorEvidence;

    public RedisRecoveryReadinessCommand(String sceneId,
                                         int slotId,
                                         long expectedEpoch,
                                         long expectedRouteVersion,
                                         String newRedisBucket,
                                         String operator,
                                         String reason,
                                         String operatorEvidence) {
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.expectedEpoch = expectedEpoch;
        this.expectedRouteVersion = expectedRouteVersion;
        this.newRedisBucket = newRedisBucket;
        this.operator = operator;
        this.reason = reason;
        this.operatorEvidence = operatorEvidence;
    }

    /** 校验基础身份字段；真实可用性由适配器探测，不能在这里伪造结论。 */
    public void validate() {
        if (isBlank(sceneId)) {
            throw new IllegalArgumentException("sceneId must not be blank");
        }
        if (slotId < 0) {
            throw new IllegalArgumentException("slotId must not be negative");
        }
        if (expectedEpoch < 0) {
            throw new IllegalArgumentException(
                    "expectedEpoch must not be negative");
        }
        if (expectedRouteVersion < 0) {
            throw new IllegalArgumentException(
                    "expectedRouteVersion must not be negative");
        }
        if (isBlank(newRedisBucket)) {
            throw new IllegalArgumentException(
                    "newRedisBucket must not be blank");
        }
        if (isBlank(operator)) {
            throw new IllegalArgumentException("operator must not be blank");
        }
        if (isBlank(reason)) {
            throw new IllegalArgumentException("reason must not be blank");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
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

    public String getNewRedisBucket() {
        return newRedisBucket;
    }

    public String getOperator() {
        return operator;
    }

    public String getReason() {
        return reason;
    }

    public String getOperatorEvidence() {
        return operatorEvidence;
    }
}
