package com.meepio.middleware.aegis.id.admin.reportexport;

import java.util.List;

/**
 * 报表导出任务存储 SPI。
 *
 * <p>存储必须先落 PENDING 任务，再允许后台线程执行。这个顺序保证任务
 * 提交本身可恢复：即使进程在提交响应前崩溃，DB 中仍能看到是谁发起了
 * 导出以及导出范围。</p>
 */
public interface ReportExportStore {

    /** 创建 PENDING 任务；taskId 必须由调用方先生成。 */
    void create(ReportExportTask task);

    /** 按 taskId 查询任务元数据；不存在时返回 null。 */
    ReportExportTask get(String taskId);

    /**
     * 将 PENDING 推进为 RUNNING。
     *
     * @return true 表示 CAS 成功；false 表示任务不存在、已终态或已被其他线程执行
     */
    boolean markRunning(String taskId, long updatedAtMillis);

    /**
     * 将 RUNNING 推进为 SUCCESS 并保存 CSV 内容。
     *
     * @return true 表示 CAS 成功；false 表示任务不在 RUNNING 状态
     */
    boolean complete(String taskId, String content, int rowCount,
                     long updatedAtMillis);

    /**
     * 将 PENDING 或 RUNNING 推进为 FAILED。
     *
     * <p>允许 PENDING 是为了覆盖线程池拒绝等尚未进入 RUNNING 的失败；
     * 但 SUCCESS 不可被覆盖，避免下载内容与任务终态不一致。</p>
     */
    boolean fail(String taskId, String errorMessage, long updatedAtMillis);

    /** 按创建时间倒序返回任务元数据，不读取 CSV 大字段。 */
    List<ReportExportTask> list(int limit);

    /** 读取 SUCCESS 任务内容；不存在或非 SUCCESS 时返回 null。 */
    String getContent(String taskId);

    /**
     * 删除早于 cutoff 的终态任务及内容。
     *
     * @return 删除的任务数
     */
    int deleteTerminalOlderThan(long cutoffMillis);
}
