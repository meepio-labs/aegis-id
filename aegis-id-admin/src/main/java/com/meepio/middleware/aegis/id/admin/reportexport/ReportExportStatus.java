package com.meepio.middleware.aegis.id.admin.reportexport;

/**
 * 报表导出任务状态。
 *
 * <p>状态机固定为：</p>
 * <pre>
 * PENDING -> RUNNING -> SUCCESS
 * PENDING -> FAILED       （提交后线程池拒绝等提交期错误）
 * RUNNING -> FAILED       （报表读取或 CSV 生成失败）
 * </pre>
 *
 * <p>SUCCESS / FAILED 是终态。终态内容继续按留存策略保存，供审计下载；
 * 超过留存期后由清理任务删除，不做“部分内容续传”。</p>
 */
public enum ReportExportStatus {
    /** 任务已持久化，等待后台线程执行。 */
    PENDING,

    /** 任务正在读取报表并生成 CSV。状态推进必须由 PENDING CAS 得来。 */
    RUNNING,

    /** CSV 已生成并持久化，可下载。 */
    SUCCESS,

    /** 任务执行失败；错误信息和任务元数据必须保留到留存期结束。 */
    FAILED
}
