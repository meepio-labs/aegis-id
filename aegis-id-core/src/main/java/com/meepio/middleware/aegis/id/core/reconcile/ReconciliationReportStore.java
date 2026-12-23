package com.meepio.middleware.aegis.id.core.reconcile;

import java.util.List;

/**
 * 对账执行记录存储。
 *
 * <p>存储层只保存观测和审计数据，不保存发号权威状态。实现可以是内存、
 * DB、日志平台或时序库；平台重启后的持久化要求由实现方自行保证。</p>
 */
public interface ReconciliationReportStore {
    /**
     * 写入一次对账执行记录。
     *
     * @param record 不可变执行记录
     */
    void record(ReconciliationExecutionRecord record);

    /**
     * 按报告 ID查询单条记录。
     *
     * @param reportId 对账报告 ID
     * @return 记录；不存在时返回 null
     */
    ReconciliationExecutionRecord get(String reportId);

    /**
     * 查询最近记录。
     *
     * @param limit 最大返回条数
     * @param sceneId 场景过滤条件；null 表示不过滤
     * @param slotId 槽过滤条件；null 表示不过滤
     * @param status 状态过滤条件；null 表示不过滤
     * @return 按开始时间倒序的记录列表
     */
    List<ReconciliationExecutionRecord> list(int limit, String sceneId, Integer slotId,
            ReconciliationExecutionStatus status);
}
