package com.meepio.middleware.aegis.id.core.segment;

import com.meepio.middleware.aegis.id.core.model.RangeGrant;

/**
 * Redis 安装命令。
 *
 * <p>首次安装时 expectedOldRangeId 和 expectedOldEnd 为 null；耗尽替换时必须提供完整
 * 旧身份与新区间起点校验。expectedEpoch 是调用方认为的当前生效代次。</p>
 */
public final class InstallSegmentCommand {
    /** DB 已持久化的授权区间；Redis 只能安装该区间，不能自行扩大。 */
    private final RangeGrant grant;

    /** 调用方认为的当前路由版本，用于槽迁移和 Redis bucket 切换。 */
    private final long routeVersion;

    /** 调用方认为的当前 epoch；与服务端不一致时必须拒绝。 */
    private final Long expectedEpoch;

    /**
     * 耗尽替换时预期的旧 rangeId。
     *
     * <p>首次安装为 null/空值；替换时必须与 Redis 当前状态完全一致。</p>
     */
    private final String expectedOldRangeId;

    /**
     * 耗尽替换时预期的旧授权末端。
     *
     * <p>它同时用于证明旧区间已耗尽，并要求新授权 start 与该值连续。</p>
     */
    private final Long expectedOldEnd;

    public InstallSegmentCommand(RangeGrant grant, long routeVersion, Long expectedEpoch,
                                 String expectedOldRangeId, Long expectedOldEnd) {
        this.grant = grant;
        this.routeVersion = routeVersion;
        this.expectedEpoch = expectedEpoch;
        this.expectedOldRangeId = expectedOldRangeId;
        this.expectedOldEnd = expectedOldEnd;
    }

    /** 构造首次安装命令：Redis 要求目标状态不存在，不携带旧身份。 */
    public static InstallSegmentCommand first(RangeGrant grant, long routeVersion, long expectedEpoch) {
        return new InstallSegmentCommand(grant, routeVersion, expectedEpoch, null, null);
    }

    /** 构造耗尽替换命令：必须携带完整旧身份与旧末端。 */
    public static InstallSegmentCommand replace(RangeGrant grant, long routeVersion, long expectedEpoch,
                                                String expectedOldRangeId, long expectedOldEnd) {
        return new InstallSegmentCommand(grant, routeVersion, expectedEpoch,
                expectedOldRangeId, expectedOldEnd);
    }

    public RangeGrant getGrant() {
        return grant;
    }

    public long getRouteVersion() {
        return routeVersion;
    }

    public Long getExpectedEpoch() {
        return expectedEpoch;
    }

    public String getExpectedOldRangeId() {
        return expectedOldRangeId;
    }

    public Long getExpectedOldEnd() {
        return expectedOldEnd;
    }
}
