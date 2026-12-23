package com.meepio.middleware.aegis.id.core.intent;

/**
 * DB 大区间授权的发起方意图。
 *
 * <p>该对象解决的是 “DB 响应丢失后的授权恢复” 问题：发起方在调用 DB
 * {@code authorize(rangeId, ...)} 之前，必须先把这个 rangeId 及完整请求身份
 * 持久化。若 DB 提交成功但响应超时，重启后只能用同一个 rangeId 查询原授权，
 * 不能生成新的 rangeId 再申请一次，否则可能产生两个不重叠但都被视为有效的
 * 大区间授权，造成额外跳号甚至状态混乱。</p>
 *
 * <p>它与 {@link AllocationIntent} 的层级不同：</p>
 * <ul>
 *   <li>{@code RangeAuthorizationIntent}：DB → Redis 的大区间授权意图；</li>
 *   <li>{@code AllocationIntent}：Redis → JVM 的小批领取意图。</li>
 * </ul>
 */
public final class RangeAuthorizationIntent {
    /** DB 大区间授权幂等键；同一逻辑授权的所有重试必须复用同一个 rangeId。 */
    private final String rangeId;

    /** 发号场景 ID，防止同一个 rangeId 被恢复到其他场景。 */
    private final String sceneId;

    /** 场景内逻辑槽 ID，防止同一个 rangeId 被恢复到其他槽。 */
    private final int slotId;

    /** 申请的授权大小；同一 rangeId 重试时不允许改变。 */
    private final long size;

    /** 申请授权的 owner 身份，用于 owner fencing 和审计。 */
    private final String owner;

    /** 同一逻辑授权的请求指纹；同一 rangeId 重试时不允许改变。 */
    private final String requestFingerprint;

    /** 本地意图状态，只表示发起方是否已确认 DB 响应，不是 DB 状态机。 */
    private final RangeAuthorizationIntentStatus status;

    public RangeAuthorizationIntent(String rangeId, String sceneId, int slotId, long size,
                                    String owner, String requestFingerprint,
                                    RangeAuthorizationIntentStatus status) {
        this.rangeId = rangeId;
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.size = size;
        this.owner = owner;
        this.requestFingerprint = requestFingerprint;
        this.status = status;
    }

    public String getRangeId() {
        return rangeId;
    }

    public String getSceneId() {
        return sceneId;
    }

    public int getSlotId() {
        return slotId;
    }

    public long getSize() {
        return size;
    }

    public String getOwner() {
        return owner;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public RangeAuthorizationIntentStatus getStatus() {
        return status;
    }

    /**
     * 判断当前意图是否代表同一个授权请求。
     *
     * <p>size 必须参与比较。不能只比较 rangeId 和 fingerprint：调用方重试时
     * 如果把 1000 写成 10000，必须被判定为冲突，而不是默认复用旧授权。</p>
     */
    public boolean sameRequest(String expectedSceneId, int expectedSlotId, long expectedSize,
                               String expectedOwner, String expectedFingerprint) {
        return sceneId.equals(expectedSceneId)
                && slotId == expectedSlotId
                && size == expectedSize
                && owner.equals(expectedOwner)
                && requestFingerprint.equals(expectedFingerprint);
    }

    /** 复制原意图并切换状态，身份字段不可修改。 */
    public RangeAuthorizationIntent withStatus(RangeAuthorizationIntentStatus newStatus) {
        return new RangeAuthorizationIntent(rangeId, sceneId, slotId, size,
                owner, requestFingerprint, newStatus);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof RangeAuthorizationIntent)) {
            return false;
        }
        RangeAuthorizationIntent that = (RangeAuthorizationIntent) other;
        return slotId == that.slotId
                && size == that.size
                && rangeId.equals(that.rangeId)
                && sceneId.equals(that.sceneId)
                && owner.equals(that.owner)
                && requestFingerprint.equals(that.requestFingerprint)
                && status == that.status;
    }

    @Override
    public int hashCode() {
        int result = rangeId.hashCode();
        result = 31 * result + sceneId.hashCode();
        result = 31 * result + slotId;
        result = 31 * result + (int) (size ^ (size >>> 32));
        result = 31 * result + owner.hashCode();
        result = 31 * result + requestFingerprint.hashCode();
        result = 31 * result + status.hashCode();
        return result;
    }
}
