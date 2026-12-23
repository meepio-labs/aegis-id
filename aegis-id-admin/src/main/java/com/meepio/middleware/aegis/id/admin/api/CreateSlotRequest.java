package com.meepio.middleware.aegis.id.admin.api;

/**
 * 创建逻辑槽请求。
 *
 * <p>slotId 决定号码空间编码；epoch 是初始权威代次；routeVersion 是初始
 * 路由版本。三者创建后都不能随意修改，后续变化必须通过受控控制面动作。</p>
 */
public final class CreateSlotRequest extends AdminOperationRequest {

    /** 逻辑槽 ID，必须在场景布局范围内。 */
    private int slotId;

    /** 初始 epoch，通常从 1 开始。 */
    private long epoch;

    /** 初始 routeVersion，通常从 1 开始。 */
    private long routeVersion;

    /** 槽 owner，用于 fencing 与审计。 */
    private String owner;

    /** 必须显式传 true，防止误创建正式槽。 */
    private boolean confirmed;

    public void validate() {
        requireOperatorAndReason();
        if (slotId < 0) {
            throw new IllegalArgumentException("slotId must not be negative");
        }
        if (epoch < 0) {
            throw new IllegalArgumentException("epoch must not be negative");
        }
        if (routeVersion < 0) {
            throw new IllegalArgumentException("routeVersion must not be negative");
        }
        if (isBlank(owner)) {
            throw new IllegalArgumentException("owner must not be blank");
        }
        if (!confirmed) {
            throw new IllegalArgumentException(
                    "confirmed must be true before creating a slot");
        }
    }

    public int getSlotId() {
        return slotId;
    }

    public void setSlotId(int slotId) {
        this.slotId = slotId;
    }

    public long getEpoch() {
        return epoch;
    }

    public void setEpoch(long epoch) {
        this.epoch = epoch;
    }

    public long getRouteVersion() {
        return routeVersion;
    }

    public void setRouteVersion(long routeVersion) {
        this.routeVersion = routeVersion;
    }

    public String getOwner() {
        return owner;
    }

    public void setOwner(String owner) {
        this.owner = owner;
    }

    public boolean isConfirmed() {
        return confirmed;
    }

    public void setConfirmed(boolean confirmed) {
        this.confirmed = confirmed;
    }
}
