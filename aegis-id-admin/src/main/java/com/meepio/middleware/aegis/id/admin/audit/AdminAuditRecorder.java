package com.meepio.middleware.aegis.id.admin.audit;

import java.util.List;

/**
 * 管理操作审计 SPI。
 *
 * <p>默认实现保存在内存中，只适合本地开发和测试。生产平台应实现数据库
 * 版本，并保证控制动作与审计写入具备可解释的持久化关系。</p>
 */
public interface AdminAuditRecorder {

    /**
     * 写入或更新一条审计快照。
     *
     * <p>同一 operationId 可以写入 SUBMITTED 和终态两条快照；实现可覆盖
     * 旧快照，也可以保留历史版本，但必须保证按 operationId 查询到最终结果。</p>
     */
    void record(AdminAuditRecord record);

    /** 按 operationId 查询；不存在时返回 null。 */
    AdminAuditRecord get(String operationId);

    /** 按时间倒序返回最近记录；limit 必须为正数。 */
    List<AdminAuditRecord> list(int limit);
}
