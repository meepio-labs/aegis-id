package com.meepio.middleware.aegis.id.server.web;

/**
 * REMOTE 发号响应。
 *
 * <p>ID 统一使用字符串返回，避免 JavaScript / Lua 等语言把 64 位整数折算成
 * double 后丢失精度。Java 调用方可用 {@link Long#parseLong(String)} 还原。</p>
 */
public final class NextIdResponse {
    /** 场景 ID。 */
    private final String sceneId;

    /** 逻辑槽 ID。 */
    private final int slotId;

    /** 发出的 ID，字符串形式。 */
    private final String id;

    /** 服务端生成时间，毫秒时间戳。 */
    private final long generatedAtMillis;

    public NextIdResponse(String sceneId, int slotId, long id,
            long generatedAtMillis) {
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.id = Long.toString(id);
        this.generatedAtMillis = generatedAtMillis;
    }

    public String getSceneId() {
        return sceneId;
    }

    public int getSlotId() {
        return slotId;
    }

    public String getId() {
        return id;
    }

    public long getGeneratedAtMillis() {
        return generatedAtMillis;
    }
}
