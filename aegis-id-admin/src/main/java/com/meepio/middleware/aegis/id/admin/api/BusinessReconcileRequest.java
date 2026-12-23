package com.meepio.middleware.aegis.id.admin.api;

/**
 * 业务 ID 采样对账请求。
 *
 * <p>该请求触发的是“只读采样对账”：平台从业务侧读取有限样本，检查业务
 * 实际保存的 ID 是否能被平台授权、拆段或严格序列状态解释。它不会修改
 * 槽、epoch、授权边界，也不会把未确认区间标记为废弃。</p>
 *
 * <p>执行语义：</p>
 * <ol>
 *   <li>必须携带明确的操作原因，便于审计和事故复盘；</li>
 *   <li>{@code sampleLimit} 是保护业务数据源的上限，而不是建议值；
 *       Reader 实现必须严格按该值截断；</li>
 *   <li>发现 CRITICAL 时接口仍返回报告，后续是否冻结槽由值班按 Runbook
 *       决定，对账动作本身不自动止血。</li>
 * </ol>
 */
public final class BusinessReconcileRequest extends AdminOperationRequest {

    /**
     * 目标场景 ID。
     *
     * <p>业务样本和平台观测都必须归属该场景；跨场景样本会在报告中输出
     * CRITICAL 差异，而不是被静默丢弃。</p>
     */
    private String sceneId;

    /**
     * 本次最大采样条数。
     *
     * <p>默认 100、上限 10000。采样越大，对业务库和平台查询的压力越高；
     * 大规模对账应拆成多次执行，而不是一次性读取全表。</p>
     */
    private int sampleLimit = 100;

    /** 校验请求字段。调用方必须先完成鉴权，再执行本方法。 */
    public void validate() {
        requireReason();
        if (isBlank(sceneId)) {
            throw new IllegalArgumentException("sceneId must not be blank");
        }
        if (sampleLimit <= 0 || sampleLimit > 10000) {
            throw new IllegalArgumentException(
                    "sampleLimit must be between 1 and 10000");
        }
    }

    public String getSceneId() {
        return sceneId;
    }

    public void setSceneId(String sceneId) {
        this.sceneId = sceneId;
    }

    public int getSampleLimit() {
        return sampleLimit;
    }

    public void setSampleLimit(int sampleLimit) {
        this.sampleLimit = sampleLimit;
    }
}
