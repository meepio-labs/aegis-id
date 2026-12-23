package com.meepio.middleware.aegis.id.core.model;

import com.meepio.middleware.aegis.id.core.layout.IdMode;

/**
 * 管理后台场景列表查询条件。
 *
 * <p>查询对象只描述过滤条件和分页窗口，不携带任何排序字段或全量导出语义。
 * 这样可以防止管理 API 变成隐性全量扫描接口，也能让 DB 层稳定地使用
 * LIMIT/OFFSET 与索引过滤。</p>
 */
public final class SceneQuery {
    /** 每页返回数。限制在 [1,1000]，防止一次请求拖垮控制面。 */
    private final int limit;
    /** 偏移量。必须大于等于 0，0 表示第一页。 */
    private final int offset;
    /** 可选：按发号模式过滤；null 表示不过滤。 */
    private final IdMode mode;
    /** 可选：按场景状态过滤；null 表示不过滤。 */
    private final SceneStatus status;
    /** 可选：按归属应用过滤；null 表示不过滤。 */
    private final String ownerApp;

    public SceneQuery(int limit, int offset, IdMode mode,
                      SceneStatus status, String ownerApp) {
        this.limit = limit;
        this.offset = offset;
        this.mode = mode;
        this.status = status;
        this.ownerApp = ownerApp;
        validate();
    }

    /**
     * 校验分页和过滤条件。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>limit 必须在 [1,1000]；</li>
     *   <li>offset 必须非负；</li>
     *   <li>ownerApp 去除首尾空白，空字符串视为未过滤。</li>
     * </ol>
     */
    public void validate() {
        if (limit <= 0 || limit > 1000) {
            throw new IllegalArgumentException("limit must be between 1 and 1000");
        }
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative");
        }
    }

    public int getLimit() {
        return limit;
    }

    public int getOffset() {
        return offset;
    }

    public IdMode getMode() {
        return mode;
    }

    public SceneStatus getStatus() {
        return status;
    }

    /**
     * 返回归一化后的 ownerApp。
     *
     * <p>空白字符串统一转为 null，DB 层只需要判断 null，不需要重复处理
     * 半空格输入，避免不同实现产生不同过滤结果。</p>
     */
    /**
     * 返回归一化后的 ownerApp。
     *
     * <p>空白字符串统一转为 null，DB 层只需要判断 null，不需要重复处理
     * 半空格输入，避免不同实现产生不同过滤结果。该方法同时提供标准
     * getter 命名，便于 MyBatis 等反射框架直接读取。</p>
     */
    public String getOwnerApp() {
        if (ownerApp == null) {
            return null;
        }
        String normalized = ownerApp.trim();
        return normalized.isEmpty() ? null : normalized;
    }
}
