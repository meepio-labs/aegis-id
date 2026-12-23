package com.meepio.middleware.aegis.id.client;

import java.util.Objects;

/**
 * REMOTE 发号结果。
 *
 * <p>ID 已拆成 {@code long} 与字符串两个字段：Java 调用方使用 {@link #getId()}
 * 避免解析；日志、链路追踪和跨语言调用方应使用 {@link #getIdText()}，避免
 * JavaScript / Lua 将超过 2^53 的整数转换为 double 后丢失精度。</p>
 */
public final class NextIdResult {
    /** 场景 ID，客户端必须校验其与请求一致，防止路由或解析串号。 */
    private final String sceneId;

    /** 逻辑槽 ID，客户端必须校验其与请求一致。 */
    private final int slotId;

    /** 服务端返回的 ID。 */
    private final long id;

    /** 服务端生成时间，毫秒时间戳，仅用于观测，不参与唯一性判断。 */
    private final long generatedAtMillis;

    public NextIdResult(String sceneId, int slotId, long id,
            long generatedAtMillis) {
        if (sceneId == null || sceneId.trim().isEmpty()) {
            throw new IllegalArgumentException("sceneId must not be blank");
        }
        if (slotId < 0 || slotId > 255) {
            throw new IllegalArgumentException("slotId must be between 0 and 255");
        }
        if (generatedAtMillis < 0) {
            throw new IllegalArgumentException("generatedAtMillis must not be negative");
        }
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.id = id;
        this.generatedAtMillis = generatedAtMillis;
    }

    public String getSceneId() {
        return sceneId;
    }

    public int getSlotId() {
        return slotId;
    }

    public long getId() {
        return id;
    }

    /** 返回字符串 ID，用于日志和跨语言传输。 */
    public String getIdText() {
        return Long.toString(id);
    }

    public long getGeneratedAtMillis() {
        return generatedAtMillis;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof NextIdResult)) {
            return false;
        }
        NextIdResult other = (NextIdResult) obj;
        return slotId == other.slotId
                && id == other.id
                && generatedAtMillis == other.generatedAtMillis
                && Objects.equals(sceneId, other.sceneId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(sceneId, slotId, id, generatedAtMillis);
    }

    @Override
    public String toString() {
        return "NextIdResult{sceneId='" + sceneId + "', slotId=" + slotId
                + ", id=" + id + ", generatedAtMillis=" + generatedAtMillis + '}';
    }
}
