package com.meepio.middleware.aegis.id.boot;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Aegis ID 健康检查的中立探测结果。
 *
 * <p>该对象刻意不依赖任何 Spring Boot 版本的健康 API。探测逻辑先产出这份
 * 中立结果，再由 Boot 2 / Boot 3 或 Boot 4 的适配器转换成对应版本的
 * {@code Health} 对象。这样核心判断只有一份，不会因为 Spring API 拆分
 * 而出现两套逻辑漂移。</p>
 */
final class AegisIdHealthSnapshot {

    /**
     * 只读健康检查的最终状态。
     *
     * <ul>
     *   <li>{@link #UP}：SDK 装配完成，且目标槽未处于停发状态；</li>
     *   <li>{@link #OUT_OF_SERVICE}：目标场景或槽被明确冻结 / 关闭；</li>
     *   <li>{@link #DOWN}：读取权威状态失败，或目标不存在。</li>
     * </ul>
     */
    enum Status {
        UP,
        DOWN,
        OUT_OF_SERVICE
    }

    /** 健康状态，映射到 Actuator 的 UP / DOWN / OUT_OF_SERVICE。 */
    private final Status status;

    /**
     * 只读观测详情。
     *
     * <p>使用 {@link LinkedHashMap} 保持输出顺序，便于值班人员按
     * “进程装配信息 → 目标配置 → DB 状态 → Redis 观测” 的顺序阅读。</p>
     */
    private final Map<String, Object> details;

    /**
     * 读取失败时的运行时异常；仅用于健康端点诊断，不参与发号决策。
     *
     * <p>字段类型使用 {@link RuntimeException} 而不是 Throwable，是因为
     * 探测逻辑只捕获运行时读取异常；同时 Boot 2 的
     * {@code Health.down} 方法只接受 Exception。</p>
     */
    private final RuntimeException error;

    private AegisIdHealthSnapshot(Status status, Map<String, Object> details,
            RuntimeException error) {
        this.status = status;
        this.details = Collections.unmodifiableMap(new LinkedHashMap<String, Object>(details));
        this.error = error;
    }

    /**
     * 创建 UP 结果。
     *
     * @param details 只读观测详情
     * @return 中立健康结果
     */
    static AegisIdHealthSnapshot up(Map<String, Object> details) {
        return new AegisIdHealthSnapshot(Status.UP, details, null);
    }

    /**
     * 创建 DOWN 结果。
     *
     * @param details 失败原因和目标信息
     * @param error   读取异常；可以为 null
     * @return 中立健康结果
     */
    static AegisIdHealthSnapshot down(Map<String, Object> details,
            RuntimeException error) {
        return new AegisIdHealthSnapshot(Status.DOWN, details, error);
    }

    /**
     * 创建 OUT_OF_SERVICE 结果。
     *
     * @param details 停发原因和权威状态
     * @return 中立健康结果
     */
    static AegisIdHealthSnapshot outOfService(Map<String, Object> details) {
        return new AegisIdHealthSnapshot(Status.OUT_OF_SERVICE, details, null);
    }

    Status getStatus() {
        return status;
    }

    Map<String, Object> getDetails() {
        return details;
    }

    RuntimeException getError() {
        return error;
    }
}
