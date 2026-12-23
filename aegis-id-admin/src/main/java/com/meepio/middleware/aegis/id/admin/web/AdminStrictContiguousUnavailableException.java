package com.meepio.middleware.aegis.id.admin.web;

/**
 * 严格连号服务不可用。
 *
 * <p>MEMORY 后端只实现 UNIQUE_TREND 协议测试路径，没有独立严格连号服务。
 * 此时管理后台必须返回 503，而不是把空对象或零值伪装成查询结果。</p>
 */
public final class AdminStrictContiguousUnavailableException
        extends RuntimeException {
    /**
     * 创建异常。
     *
     * @param sceneId 被查询的场景，用于定位问题，不携带敏感数据
     */
    public AdminStrictContiguousUnavailableException(String sceneId) {
        super("STRICT_CONTIGUOUS service is unavailable for scene: " + sceneId);
    }
}
