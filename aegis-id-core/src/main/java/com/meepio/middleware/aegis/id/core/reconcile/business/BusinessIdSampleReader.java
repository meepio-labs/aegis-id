package com.meepio.middleware.aegis.id.core.reconcile.business;

import java.util.List;

/**
 * 业务 ID 样本采集 SPI。
 *
 * <p>平台不直接理解业务表结构，因此由宿主或业务侧提供该实现，从订单表、
 * 消息表、审计日志等位置读取一批只读样本。该接口只承担“取样”，不承担
 * 判断；所有差异由 {@link BusinessIdSampleReconciler} 统一输出。</p>
 *
 * <p>实现必须遵守：</p>
 * <ol>
 *   <li>只读：不得修改业务数据或平台状态；</li>
 *   <li>有界：必须尊重 {@code limit}，避免一次采样拖垮业务库；</li>
 *   <li>稳定：同一输入尽量返回稳定排序，便于重复执行和故障复盘；</li>
 *   <li>幂等语义：重复调用不要求返回完全相同数据，但不得引入写放大。</li>
 * </ol>
 */
public interface BusinessIdSampleReader {

    /**
     * 采样源名称。
     *
     * <p>用于报告、审计和日志中区分数据来源，例如 {@code order-db}、
     * {@code payment-message-log}。必须非空，且在同一运行时内应保持唯一。</p>
     */
    String sourceName();

    /**
     * 读取一个场景下的业务 ID 样本。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>按 {@code sceneId} 过滤业务数据；</li>
     *   <li>按稳定字段排序并截取最多 {@code limit} 条；</li>
     *   <li>返回只读样本列表。</li>
     * </ol>
     *
     * @param sceneId 目标场景 ID，非空
     * @param limit 最大采样条数，调用方已保证为正数
     * @return 样本列表，不允许返回 null；没有数据时返回空列表
     */
    List<BusinessIdSample> readSamples(String sceneId, int limit);
}
