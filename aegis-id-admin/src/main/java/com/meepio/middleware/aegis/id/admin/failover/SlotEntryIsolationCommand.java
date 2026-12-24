package com.meepio.middleware.aegis.id.admin.failover;

/**
 * 入口隔离管理器的输入命令。
 *
 * <p>命令只描述“要隔离哪个槽的哪个代次”和操作员提供的证据，不携带任何
 * 修改 DB 状态的参数。物理隔离方式由具体适配器决定，例如关闭代理路由、
 * 拒绝旧 owner 连接、摘除 Redis 写入口或下线旧进程。</p>
 */
public final class SlotEntryIsolationCommand {

    /** 目标场景 ID。 */
    private final String sceneId;

    /** 目标逻辑槽 ID。 */
    private final int slotId;

    /** 调用方认为的当前 epoch；隔离器应拒绝旧代次命令。 */
    private final long expectedEpoch;

    /** 服务端认证出的操作人，不允许由请求体伪造。 */
    private final String operator;

    /** 操作原因，应包含事件或工单编号。 */
    private final String reason;

    /** 隔离证据，例如代理变更单号、封禁命令 ID 或网络隔离记录。 */
    private final String evidence;

    /**
     * 操作员能确认的入口前沿。
     *
     * <p>该值可以为 null。若提供，只作为安全前沿候选之一参与取最大值，
     * 不能直接覆盖 DB authorized_end。</p>
     */
    private final Long confirmedFrontier;

    public SlotEntryIsolationCommand(String sceneId, int slotId, long expectedEpoch,
                                     String operator, String reason, String evidence,
                                     Long confirmedFrontier) {
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.expectedEpoch = expectedEpoch;
        this.operator = operator;
        this.reason = reason;
        this.evidence = evidence;
        this.confirmedFrontier = confirmedFrontier;
    }

    /** 校验隔离命令的必要身份字段；具体隔离结果由管理器实现判断。 */
    public void validate() {
        if (sceneId == null || sceneId.trim().isEmpty()) {
            throw new IllegalArgumentException("sceneId must not be blank");
        }
        if (slotId < 0) {
            throw new IllegalArgumentException("slotId must not be negative");
        }
        if (expectedEpoch < 0) {
            throw new IllegalArgumentException("expectedEpoch must not be negative");
        }
        if (operator == null || operator.trim().isEmpty()) {
            throw new IllegalArgumentException("operator must not be blank");
        }
        if (reason == null || reason.trim().isEmpty()) {
            throw new IllegalArgumentException("reason must not be blank");
        }
        if (evidence == null || evidence.trim().isEmpty()) {
            throw new IllegalArgumentException("isolation evidence must not be blank");
        }
        if (confirmedFrontier != null && confirmedFrontier < 0) {
            throw new IllegalArgumentException("confirmedFrontier must not be negative");
        }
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

    public String getOperator() {
        return operator;
    }

    public String getReason() {
        return reason;
    }

    public String getEvidence() {
        return evidence;
    }

    public Long getConfirmedFrontier() {
        return confirmedFrontier;
    }
}
