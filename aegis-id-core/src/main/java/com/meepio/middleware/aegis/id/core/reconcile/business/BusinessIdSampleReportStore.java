package com.meepio.middleware.aegis.id.core.reconcile.business;

import java.util.List;

/**
 * 业务 ID 抽样对账报告存储 SPI。
 *
 * <p>该存储只保存观测和审计数据，不保存发号权威状态。实现可以是内存、
 * DB、日志平台或审计平台；生产环境应优先使用 DB 实现，避免服务重启后
 * 丢失历史对账证据。</p>
 */
public interface BusinessIdSampleReportStore {

    /**
     * 写入一份业务抽样对账报告。
     *
     * @param report 不可变报告对象
     */
    void record(BusinessIdSampleReport report);

    /**
     * 按 reportId 查询完整报告。
     *
     * @param reportId 报告 ID
     * @return 报告；不存在时返回 null
     */
    BusinessIdSampleReport get(String reportId);

    /**
     * 查询最近报告。
     *
     * @param limit 最大返回条数
     * @param sceneId 场景过滤条件；null 表示不过滤
     * @return 按报告生成时间倒序的列表
     */
    List<BusinessIdSampleReport> list(int limit, String sceneId);
}
