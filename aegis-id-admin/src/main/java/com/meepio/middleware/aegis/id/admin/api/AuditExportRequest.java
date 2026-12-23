package com.meepio.middleware.aegis.id.admin.api;

import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;

/**
 * 管理审计导出请求。
 *
 * <p>导出是“读取型高危操作”：它不改变发号状态，但可能带出操作人、原因和
 * 故障信息，因此必须单独授权并写入审计。请求本身不携带输出文件路径，
 * 服务端只返回 UTF-8 CSV 内容，由调用方决定落盘位置。</p>
 *
 * <p>过滤条件全部是可选字段。默认导出最近 1000 条；为避免一次性拖垮管理面，
 * 单次导出上限为 10000 条。若审计规模超过该值，应按时间窗口分批导出。</p>
 */
public final class AuditExportRequest extends AdminOperationRequest {

    /** 目标场景；null 表示不过滤。 */
    private String sceneId;

    /** 目标槽；null 表示不过滤。 */
    private Integer slotId;

    /** 操作类型；null 表示不过滤，例如 CREATE_SCENE / FREEZE_SLOT。 */
    private String operationType;

    /** 服务端认证出的操作人；null 表示不过滤。 */
    private String operator;

    /** 审计终态或中间态；null 表示不过滤。 */
    private AdminAuditStatus status;

    /** 起始时间，单位毫秒，包含该时间点；null 表示不限制起点。 */
    private Long fromTimestampMillis;

    /** 结束时间，单位毫秒，包含该时间点；null 表示不限制终点。 */
    private Long toTimestampMillis;

    /** 本次导出的最大行数，默认 1000，上限 10000。 */
    private int limit = 1000;

    /**
     * 校验导出条件。
     *
     * <p>校验顺序固定为：先 reason，再数值边界，最后时间窗口。这样测试和
     * 排错时能快速判断失败来自协议缺失还是条件冲突。</p>
     */
    public void validate() {
        requireReason();
        if (limit <= 0 || limit > 10000) {
            throw new IllegalArgumentException("limit must be between 1 and 10000");
        }
        if (fromTimestampMillis != null && toTimestampMillis != null
                && fromTimestampMillis > toTimestampMillis) {
            throw new IllegalArgumentException(
                    "fromTimestampMillis must not be greater than toTimestampMillis");
        }
    }

    public String getSceneId() {
        return sceneId;
    }

    public void setSceneId(String sceneId) {
        this.sceneId = sceneId;
    }

    public Integer getSlotId() {
        return slotId;
    }

    public void setSlotId(Integer slotId) {
        this.slotId = slotId;
    }

    public String getOperationType() {
        return operationType;
    }

    public void setOperationType(String operationType) {
        this.operationType = operationType;
    }

    public String getOperator() {
        return operator;
    }

    public void setOperator(String operator) {
        this.operator = operator;
    }

    public AdminAuditStatus getStatus() {
        return status;
    }

    public void setStatus(AdminAuditStatus status) {
        this.status = status;
    }

    public Long getFromTimestampMillis() {
        return fromTimestampMillis;
    }

    public void setFromTimestampMillis(Long fromTimestampMillis) {
        this.fromTimestampMillis = fromTimestampMillis;
    }

    public Long getToTimestampMillis() {
        return toTimestampMillis;
    }

    public void setToTimestampMillis(Long toTimestampMillis) {
        this.toTimestampMillis = toTimestampMillis;
    }

    public int getLimit() {
        return limit;
    }

    public void setLimit(int limit) {
        this.limit = limit;
    }
}
