package com.meepio.middleware.aegis.id.admin.approval;

import java.util.List;

/**
 * 管理审批存储 SPI。
 *
 * <p>内存实现用于演示和单测；生产环境应提供 MyBatis 实现，或由宿主接入
 * 公司审批平台并映射到同一接口。审批证据必须持久化，不能只存在 JVM 内。</p>
 */
public interface AdminApprovalStore {

    /**
     * 插入新的 PENDING 审批单。
     *
     * @return false 表示 approvalId 已存在；调用方应把它视为冲突。
     */
    boolean insert(AdminApprovalRecord record);

    /** 按 ID 查询；不存在返回 null。 */
    AdminApprovalRecord get(String approvalId);

    /**
     * 原子执行审批决策。
     *
     * <p>只有当前状态为 expectedStatus 时才允许写入 targetStatus。返回
     * false 表示并发状态下 CAS 失败，调用方必须重新读取并返回冲突语义。</p>
     */
    boolean decide(String approvalId,
                   AdminApprovalStatus expectedStatus,
                   AdminApprovalRecord target);

    /**
     * 原子消费 APPROVED 审批单。
     *
     * <p>消费动作把状态推进为 CONSUMED。该操作必须一次性完成，防止同一
     * 审批单被两个并发高危请求同时使用。</p>
     */
    boolean consume(String approvalId,
                    AdminApprovalStatus expectedStatus,
                    long consumedAtMillis);

    /** 按查询条件返回审批记录，通常按创建时间倒序。 */
    List<AdminApprovalRecord> list(AdminApprovalQuery query);
}
