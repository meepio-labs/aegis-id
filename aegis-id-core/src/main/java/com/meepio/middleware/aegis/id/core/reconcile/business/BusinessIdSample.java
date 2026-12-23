package com.meepio.middleware.aegis.id.core.reconcile.business;

/**
 * 业务侧采到的一条 ID 样本。
 *
 * <p>样本来自业务表、消息、日志或旁路采集系统，只用于“平台观测 vs 业务观测”
 * 的对账，不参与发号热路径，也不允许反向修改平台权威状态。</p>
 *
 * <p>字段语义：</p>
 * <ul>
 *   <li>{@code sceneId}：样本归属场景。由采集端显式提供，用于发现“读错场景 /
 *       混用场景”这类配置事故；</li>
 *   <li>{@code businessKey}：业务记录唯一键，例如订单号、主键、消息 ID。
 *       只用于定位差异，不要求与发号 ID 相同；</li>
 *   <li>{@code id}：业务实际保存的 64 位发号 ID，允许先透传，后续由对账器解码；</li>
 *   <li>{@code observedAtMillis}：业务观测时间。可为 0，表示采集端无法提供。</li>
 * </ul>
 */
public final class BusinessIdSample {
    /** 样本归属场景 ID，必须与对账请求的 sceneId 完全一致。 */
    private final String sceneId;

    /** 业务记录唯一键，用于差异定位和复盘，不参与号码空间判断。 */
    private final String businessKey;

    /** 业务实际保存的完整 64 位发号 ID。 */
    private final long id;

    /** 业务观测时间，毫秒时间戳；0 表示采集端未提供。 */
    private final long observedAtMillis;

    /**
     * 创建一条业务样本。
     *
     * <p>这里不校验 {@code id} 的正负和 slot 编码，原因是“非法 ID”本身就是
     * 对账要发现的问题；如果构造期提前拒绝，问题会在采集端被吞掉，反而不利于
     * 平台定位事故。</p>
     */
    public BusinessIdSample(String sceneId, String businessKey, long id,
                            long observedAtMillis) {
        this.sceneId = sceneId;
        this.businessKey = businessKey;
        this.id = id;
        this.observedAtMillis = observedAtMillis;
    }

    public String getSceneId() {
        return sceneId;
    }

    public String getBusinessKey() {
        return businessKey;
    }

    public long getId() {
        return id;
    }

    public long getObservedAtMillis() {
        return observedAtMillis;
    }
}
