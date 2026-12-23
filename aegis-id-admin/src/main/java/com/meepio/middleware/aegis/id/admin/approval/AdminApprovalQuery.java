package com.meepio.middleware.aegis.id.admin.approval;

/**
 * 审批列表查询条件。
 *
 * <p>所有字段都是可选过滤条件。limit 由控制层校验，存储层只负责按条件
 * 返回最近记录，避免每个存储实现重复解析 HTTP 参数。</p>
 */
public final class AdminApprovalQuery {
    private final int limit;
    private final String sceneId;
    private final Integer slotId;
    private final String operationType;
    private final AdminApprovalStatus status;
    private final String requesterId;

    public AdminApprovalQuery(int limit,
                              String sceneId,
                              Integer slotId,
                              String operationType,
                              AdminApprovalStatus status,
                              String requesterId) {
        this.limit = limit;
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.operationType = operationType;
        this.status = status;
        this.requesterId = requesterId;
    }

    public int getLimit() {
        return limit;
    }

    public String getSceneId() {
        return sceneId;
    }

    public Integer getSlotId() {
        return slotId;
    }

    public String getOperationType() {
        return operationType;
    }

    public AdminApprovalStatus getStatus() {
        return status;
    }

    public String getRequesterId() {
        return requesterId;
    }
}
