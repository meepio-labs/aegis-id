package com.meepio.middleware.aegis.id.admin.api;

/**
 * 开始槽故障切换编排的请求。
 *
 * <p>该动作会立即冻结槽。expectedEpoch 必须来自操作员刚读取的权威状态；
 * 如果服务端发现 epoch 已变化，会拒绝创建会话，避免把隔离证据绑定到旧代次。</p>
 */
public final class StartSlotFailoverRequest extends AdminOperationRequest {

    /** 操作员认为的当前 epoch。 */
    private long expectedEpoch;

    public void validate() {
        requireReason();
        if (expectedEpoch < 0) {
            throw new IllegalArgumentException(
                    "expectedEpoch must not be negative");
        }
    }

    public long getExpectedEpoch() {
        return expectedEpoch;
    }

    public void setExpectedEpoch(long expectedEpoch) {
        this.expectedEpoch = expectedEpoch;
    }
}
