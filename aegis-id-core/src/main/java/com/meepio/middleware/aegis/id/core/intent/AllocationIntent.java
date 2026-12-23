package com.meepio.middleware.aegis.id.core.intent;

/**
 * JVM 在请求 Redis 前持久化的 alloc_id 意图。
 *
 * <p>这是 Redis → JVM 小批领取的恢复凭证。它不是 DB 授权，也不代表号码已发，
 * 只证明“这个进程曾准备用该 allocId 拆出指定大小的小批”。进程重启后，
 * 只有根据该意图才能安全查询或重试原请求。</p>
 */
public final class AllocationIntent {
    /** 小批领取幂等键；同一逻辑请求的所有重试必须复用同一个值。 */
    private final String allocId;

    /** 发号场景 ID，用于防止意图被恢复到其他场景。 */
    private final String sceneId;

    /** 场景内固定逻辑槽 ID，用于防止意图被恢复到其他槽。 */
    private final int slotId;

    /** 发起申请时 JVM 认为的权威代次；重试时不能改变。 */
    private final long epoch;

    /** 该小批所属的 DB 大区间授权 ID。 */
    private final String rangeId;

    /** 计划从 Redis 拆出的数量，实际区间以 Redis 返回为准。 */
    private final int size;

    /** 发起申请的 JVM 消费者身份。 */
    private final String consumer;

    /** 本地意图状态，只描述发起方是否已确认结果。 */
    private final AllocationIntentStatus status;

    public AllocationIntent(String allocId, String sceneId, int slotId, long epoch,
                            String rangeId, int size, String consumer,
                            AllocationIntentStatus status) {
        this.allocId = allocId;
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.epoch = epoch;
        this.rangeId = rangeId;
        this.size = size;
        this.consumer = consumer;
        this.status = status;
    }

    public String getAllocId() {
        return allocId;
    }

    public String getSceneId() {
        return sceneId;
    }

    public int getSlotId() {
        return slotId;
    }

    public long getEpoch() {
        return epoch;
    }

    public String getRangeId() {
        return rangeId;
    }

    public int getSize() {
        return size;
    }

    public String getConsumer() {
        return consumer;
    }

    public AllocationIntentStatus getStatus() {
        return status;
    }

    /** 复制原意图并切换状态，其余身份字段不可修改。 */
    public AllocationIntent withStatus(AllocationIntentStatus newStatus) {
        return new AllocationIntent(allocId, sceneId, slotId, epoch, rangeId,
                size, consumer, newStatus);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof AllocationIntent)) {
            return false;
        }
        AllocationIntent that = (AllocationIntent) other;
        return slotId == that.slotId
                && epoch == that.epoch
                && size == that.size
                && allocId.equals(that.allocId)
                && sceneId.equals(that.sceneId)
                && rangeId.equals(that.rangeId)
                && consumer.equals(that.consumer)
                && status == that.status;
    }

    @Override
    public int hashCode() {
        int result = allocId.hashCode();
        result = 31 * result + sceneId.hashCode();
        result = 31 * result + slotId;
        result = 31 * result + (int) (epoch ^ (epoch >>> 32));
        result = 31 * result + rangeId.hashCode();
        result = 31 * result + size;
        result = 31 * result + consumer.hashCode();
        result = 31 * result + status.hashCode();
        return result;
    }
}
