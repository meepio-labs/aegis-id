package com.meepio.middleware.aegis.id.admin.api;

/**
 * 创建内置审批申请的请求。
 *
 * <p>请求方只声明目标操作和原因；requester 永远来自服务端认证主体。
 * targetSnapshot 可选，若不填写，控制面会尽量从权威层读取目标状态快照。</p>
 */
public final class CreateApprovalRequest extends AdminOperationRequest {

    /** 高危操作类型，当前支持 CREATE_SCENE / RESUME_SLOT / CLOSE_SCENE / PROMOTE_DB_ONLY / RECOVER_DB_ONLY。 */
    private String operationType;

    /** 目标场景。 */
    private String sceneId;

    /** 目标槽；场景级操作可为 null。 */
    private Integer slotId;

    /** 可选的目标状态快照；最长 4000 字符。 */
    private String targetSnapshot;

    public void validate() {
        requireReason();
        if (isBlank(operationType)) {
            throw new IllegalArgumentException("operationType must not be blank");
        }
        String normalized = operationType.trim();
        if (!"CREATE_SCENE".equals(normalized)
                && !"RESUME_SLOT".equals(normalized)
                && !"CLOSE_SCENE".equals(normalized)
                && !"PROMOTE_DB_ONLY".equals(normalized)
                && !"RECOVER_DB_ONLY".equals(normalized)) {
            throw new IllegalArgumentException(
                    "unsupported approval operationType: " + normalized);
        }
        if (isBlank(sceneId)) {
            throw new IllegalArgumentException("sceneId must not be blank");
        }
        if (slotId != null && (slotId < 0 || slotId > 255)) {
            throw new IllegalArgumentException("slotId must be between 0 and 255");
        }
        if ("RESUME_SLOT".equals(normalized)
                || "PROMOTE_DB_ONLY".equals(normalized)
                || "RECOVER_DB_ONLY".equals(normalized)) {
            if (slotId == null) {
                throw new IllegalArgumentException(
                        "slotId is required for " + normalized);
            }
        }
        if (targetSnapshot != null && targetSnapshot.length() > 4000) {
            throw new IllegalArgumentException(
                    "targetSnapshot must not exceed 4000 characters");
        }
        operationType = normalized;
    }

    public String getOperationType() {
        return operationType;
    }

    public void setOperationType(String operationType) {
        this.operationType = operationType;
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

    public String getTargetSnapshot() {
        return targetSnapshot;
    }

    public void setTargetSnapshot(String targetSnapshot) {
        this.targetSnapshot = targetSnapshot;
    }
}
