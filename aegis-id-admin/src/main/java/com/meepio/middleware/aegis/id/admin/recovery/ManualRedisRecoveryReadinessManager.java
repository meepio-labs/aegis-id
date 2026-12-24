package com.meepio.middleware.aegis.id.admin.recovery;

/**
 * 人工 Redis 就绪适配器。
 *
 * <p>该实现不连接 Redis，只登记操作员提供的初始化证据，并认为声明 bucket
 * 已经人工验证。它只能用于本地演练或公司平台暂无自动探测能力时的显式
 * 人工流程；生产必须提供真实适配器 Bean。</p>
 */
public final class ManualRedisRecoveryReadinessManager
        implements RedisRecoveryReadinessManager {

    @Override
    public RedisRecoveryReadinessResult verify(
            RedisRecoveryReadinessCommand command) {
        if (command == null) {
            throw new IllegalArgumentException("command must not be null");
        }
        command.validate();
        // 人工模式的 verified 语义来自操作员证据，不是系统探测。evidence
        // 必须包含初始化工单、执行人或复核记录，供事后审计。
        if (command.getOperatorEvidence() == null
                || command.getOperatorEvidence().trim().isEmpty()) {
            return new RedisRecoveryReadinessResult(null, null, false);
        }
        return new RedisRecoveryReadinessResult(
                command.getOperatorEvidence(), command.getNewRedisBucket(),
                true);
    }
}
