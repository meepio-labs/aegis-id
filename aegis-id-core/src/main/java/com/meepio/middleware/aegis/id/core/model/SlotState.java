package com.meepio.middleware.aegis.id.core.model;

/**
 * 槽权威状态。
 *
 * <p>{@code epoch} 是发号权威代次，用于拒绝旧 owner 和旧实例；
 * {@code routeVersion} 是路由版本，用于槽迁移与 Redis bucket 切换。
 * 两者职责不同，不能互相替代。</p>
 *
 * <p>{@code authorizedEnd} 是已预占的权威前沿，不是“实际已发出”的位置。
 * currentSeq 等观测值只能用于监控和对账，不能用于回收号码。</p>
 */
public final class SlotState {
    private final String sceneId;
    private final int slotId;
    private final long epoch;
    private final long routeVersion;
    private final SlotRuntimeState runtimeState;
    private final long currentSeq;
    private final long authorizedEnd;
    private final String owner;
    private final long version;

    public SlotState(String sceneId, int slotId, long epoch, long routeVersion,
                     long currentSeq, long authorizedEnd, String owner) {
        this(sceneId, slotId, epoch, routeVersion, SlotRuntimeState.NORMAL,
                currentSeq, authorizedEnd, owner, 1L);
    }

    public SlotState(String sceneId, int slotId, long epoch, long routeVersion,
                     SlotRuntimeState runtimeState, long currentSeq, long authorizedEnd,
                     String owner, long version) {
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.epoch = epoch;
        this.routeVersion = routeVersion;
        this.runtimeState = runtimeState;
        this.currentSeq = currentSeq;
        this.authorizedEnd = authorizedEnd;
        this.owner = owner;
        this.version = version;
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

    public long getRouteVersion() {
        return routeVersion;
    }

    public SlotRuntimeState getRuntimeState() {
        return runtimeState;
    }

    public long getCurrentSeq() {
        return currentSeq;
    }

    public long getAuthorizedEnd() {
        return authorizedEnd;
    }

    public String getOwner() {
        return owner;
    }

    public long getVersion() {
        return version;
    }
}
