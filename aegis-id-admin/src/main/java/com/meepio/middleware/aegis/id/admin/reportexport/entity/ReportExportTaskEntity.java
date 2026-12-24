package com.meepio.middleware.aegis.id.admin.reportexport.entity;

import java.util.Date;

/**
 * {@code id_report_export_task} 表的 MyBatis 映射对象。
 *
 * <p>该表同时保存任务元数据和成功后的 CSV 内容。列表查询使用专用 SQL
 * 排除 content 字段，避免任务列表接口把大 CSV 拉入内存。</p>
 */
public class ReportExportTaskEntity {
    /** 服务端生成的任务 ID。 */
    private String taskId;
    /** 导出类型：OBSERVATION / BUSINESS_SUMMARY / BUSINESS_DETAIL。 */
    private String type;
    /** 可选场景过滤；NULL 表示全部场景。 */
    private String sceneId;
    /** 单报告导出的目标报告 ID；其他类型为 NULL。 */
    private String targetReportId;
    /** 历史窗口上限。 */
    private int historyLimit;
    /** 服务端认证出的请求人。 */
    private String requesterId;
    /** 请求人认证来源。 */
    private String requesterSource;
    /** 导出原因。 */
    private String reason;
    /** 任务状态：PENDING / RUNNING / SUCCESS / FAILED。 */
    private String status;
    /** 成功导出的数据行数，不含 CSV 表头。 */
    private int rowCount;
    /** 失败原因。 */
    private String errorMessage;
    /** 任务创建时间，毫秒。 */
    private long createdAtMillis;
    /** 最近状态推进时间，毫秒。 */
    private long updatedAtMillis;
    /** 记录落库时间。 */
    private Date recordedAt;
    /** 成功后的 CSV 内容；仅下载接口读取。 */
    private String content;

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getSceneId() {
        return sceneId;
    }

    public void setSceneId(String sceneId) {
        this.sceneId = sceneId;
    }

    public String getTargetReportId() {
        return targetReportId;
    }

    public void setTargetReportId(String targetReportId) {
        this.targetReportId = targetReportId;
    }

    public int getHistoryLimit() {
        return historyLimit;
    }

    public void setHistoryLimit(int historyLimit) {
        this.historyLimit = historyLimit;
    }

    public String getRequesterId() {
        return requesterId;
    }

    public void setRequesterId(String requesterId) {
        this.requesterId = requesterId;
    }

    public String getRequesterSource() {
        return requesterSource;
    }

    public void setRequesterSource(String requesterSource) {
        this.requesterSource = requesterSource;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public int getRowCount() {
        return rowCount;
    }

    public void setRowCount(int rowCount) {
        this.rowCount = rowCount;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public long getCreatedAtMillis() {
        return createdAtMillis;
    }

    public void setCreatedAtMillis(long createdAtMillis) {
        this.createdAtMillis = createdAtMillis;
    }

    public long getUpdatedAtMillis() {
        return updatedAtMillis;
    }

    public void setUpdatedAtMillis(long updatedAtMillis) {
        this.updatedAtMillis = updatedAtMillis;
    }

    public Date getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(Date recordedAt) {
        this.recordedAt = recordedAt;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }
}
