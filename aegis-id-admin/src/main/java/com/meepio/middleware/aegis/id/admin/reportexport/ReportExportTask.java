package com.meepio.middleware.aegis.id.admin.reportexport;

import java.util.Date;

/**
 * 报表导出任务元数据。
 *
 * <p>该对象描述“谁在什么时候要求导出什么”，不保存 CSV 内容本身。
 * 内容单独存储可以保证任务列表查询不会把大字段拖进内存；下载接口再按
 * taskId 精确读取内容。</p>
 */
public class ReportExportTask {

    /** 服务端生成的任务 ID，全局唯一，调用方用它查询状态和下载内容。 */
    private String taskId;

    /** 导出类型：OBSERVATION / BUSINESS_SUMMARY / BUSINESS_DETAIL。 */
    private ReportExportType type;

    /** 可选场景过滤；null 表示全部场景。 */
    private String sceneId;

    /** BUSINESS_DETAIL 必填的目标报告 ID；其他类型必须为 null。 */
    private String targetReportId;

    /** 聚合或读取历史的条数上限，服务端限制在 [1,1000]。 */
    private int historyLimit;

    /** 服务端认证出的请求人 ID，不能来自请求体。 */
    private String requesterId;

    /** 请求人认证来源，例如 LOCAL_TOKEN / SSO / COMPANY_RBAC。 */
    private String requesterSource;

    /** 导出原因，应包含审批单、工单或合规上下文。 */
    private String reason;

    /** 任务当前状态。 */
    private ReportExportStatus status;

    /** 成功导出的数据行数（不含表头）。 */
    private int rowCount;

    /** 失败原因；成功时为 null。 */
    private String errorMessage;

    /** 任务创建时间，毫秒时间戳。 */
    private long createdAtMillis;

    /** 最近一次状态推进时间，毫秒时间戳。 */
    private long updatedAtMillis;

    /** 任务记录落库时间，与业务 created / updated 时间分开。 */
    private Date recordedAt;

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public ReportExportType getType() {
        return type;
    }

    public void setType(ReportExportType type) {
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

    public ReportExportStatus getStatus() {
        return status;
    }

    public void setStatus(ReportExportStatus status) {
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
}
