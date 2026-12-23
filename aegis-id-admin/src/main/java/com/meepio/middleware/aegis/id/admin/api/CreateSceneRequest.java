package com.meepio.middleware.aegis.id.admin.api;

import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;

/**
 * 创建场景请求。
 *
 * <p>模式与布局是场景创建时冻结的契约。confirmed=true 表示调用方已经理解：
 * UNIQUE_TREND 允许跳号，不承诺跨槽全局严格递增；STRICT_CONTIGUOUS 走
 * 独立低 TPS 串行链路，必须与业务事务绑定。</p>
 */
public final class CreateSceneRequest extends AdminOperationRequest {

    /** 场景 ID，全局唯一，创建后不可修改。 */
    private String sceneId;

    /** 发号模式：UNIQUE_TREND 或 STRICT_CONTIGUOUS；创建后不可修改。 */
    private IdMode mode;

    /** ID 位宽布局。当前只允许 V1_SLOT8_SEQ55。 */
    private IdLayout layout;

    /** 初始槽内序列，必须在布局容量内。 */
    private long initialLocalSeq;

    /** 场景归属应用，用于审计和权限治理。 */
    private String ownerApp;

    /** 必须显式传 true，防止误点击创建正式场景。 */
    private boolean confirmed;

    /**
     * 内置审批单 ID。
     *
     * <p>场景模式与布局创建后永久冻结，因此创建正式场景也必须绑定审批。
     * 该审批单必须为 CREATE_SCENE、目标 scene 一致，且由当前认证主体申请、
     * 其他主体审批通过后一次性消费。</p>
     */
    private String approvalId;

    public void validate() {
        requireReason();
        if (isBlank(sceneId)) {
            throw new IllegalArgumentException("sceneId must not be blank");
        }
        if (mode == null) {
            throw new IllegalArgumentException("mode must not be null");
        }
        if (layout == null) {
            throw new IllegalArgumentException("layout must not be null");
        }
        if (isBlank(ownerApp)) {
            throw new IllegalArgumentException("ownerApp must not be blank");
        }
        if (!confirmed) {
            throw new IllegalArgumentException(
                    "confirmed must be true before creating a scene");
        }
        if (isBlank(approvalId)) {
            throw new IllegalArgumentException(
                    "approvalId must not be blank before creating a scene");
        }
    }

    public String getSceneId() {
        return sceneId;
    }

    public void setSceneId(String sceneId) {
        this.sceneId = sceneId;
    }

    public IdMode getMode() {
        return mode;
    }

    public void setMode(IdMode mode) {
        this.mode = mode;
    }

    public IdLayout getLayout() {
        return layout;
    }

    public void setLayout(IdLayout layout) {
        this.layout = layout;
    }

    public long getInitialLocalSeq() {
        return initialLocalSeq;
    }

    public void setInitialLocalSeq(long initialLocalSeq) {
        this.initialLocalSeq = initialLocalSeq;
    }

    public String getOwnerApp() {
        return ownerApp;
    }

    public void setOwnerApp(String ownerApp) {
        this.ownerApp = ownerApp;
    }

    public boolean isConfirmed() {
        return confirmed;
    }

    public void setConfirmed(boolean confirmed) {
        this.confirmed = confirmed;
    }

    public String getApprovalId() {
        return approvalId;
    }

    public void setApprovalId(String approvalId) {
        this.approvalId = approvalId;
    }
}
