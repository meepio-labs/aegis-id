package com.meepio.middleware.aegis.id.admin.audit;

import com.meepio.middleware.aegis.id.admin.audit.entity.AdminAuditRecordEntity;
import com.meepio.middleware.aegis.id.admin.audit.mapper.AdminAuditRecordMapper;
import org.apache.ibatis.session.Configuration;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 基于 MyBatis 的管理审计持久化实现。
 *
 * <p>该实现把同一 operationId 的每个快照都追加到 DB，形成不可变审计日志；
 * 对外查询只返回每个 operationId 的最新快照。这样既能保留 SUBMITTED ->
 * SUCCESS / FAILED 的过程证据，又能维持 {@link AdminAuditRecorder} 的简单查询协议。</p>
 *
 * <p>核心执行流程：</p>
 * <pre>
 * record:
 *   1. 校验 operationId
 *   2. 在事务内读取当前最大 record_seq
 *   3. 追加下一条快照
 * get:
 *   1. 按 operationId 查询最新快照
 * list:
 *   1. 聚合每个 operationId 的最大 record_seq
 *   2. 回表取完整记录
 *   3. 按业务时间倒序返回
 * </pre>
 */
public final class MyBatisAdminAuditRecorder implements AdminAuditRecorder {

    /** MyBatis 会话模板，必须与事务模板共用同一 DataSource。 */
    private final SqlSessionTemplate sqlSessionTemplate;

    /** Spring 事务模板，保证快照序号计算与插入原子完成。 */
    private final TransactionTemplate transactionTemplate;

    public MyBatisAdminAuditRecorder(SqlSessionTemplate sqlSessionTemplate,
                                     TransactionTemplate transactionTemplate) {
        if (sqlSessionTemplate == null) {
            throw new IllegalArgumentException("sqlSessionTemplate must not be null");
        }
        if (transactionTemplate == null) {
            throw new IllegalArgumentException("transactionTemplate must not be null");
        }
        this.sqlSessionTemplate = sqlSessionTemplate;
        this.transactionTemplate = transactionTemplate;
        registerMapper(sqlSessionTemplate.getConfiguration());
    }

    /** 幂等注册 Mapper，避免宿主应用是否开启 @MapperScan 影响可用性。 */
    private static void registerMapper(Configuration configuration) {
        if (!configuration.hasMapper(AdminAuditRecordMapper.class)) {
            configuration.addMapper(AdminAuditRecordMapper.class);
        }
    }

    /** 追加一条审计快照，不允许覆盖历史。 */
    @Override
    public void record(final AdminAuditRecord record) {
        if (record == null || record.getOperationId() == null
                || record.getOperationId().trim().isEmpty()) {
            throw new IllegalArgumentException("audit record must have operationId");
        }

        transactionTemplate.execute(new TransactionCallback<Void>() {
            @Override
            public Void doInTransaction(TransactionStatus status) {
                AdminAuditRecordMapper mapper = mapper();

                // Step 1：读取当前 operationId 的最大快照序号。
                Integer maxSeq = mapper.selectMaxRecordSeq(record.getOperationId());

                // Step 2：计算下一条序号；首次写入从 1 开始。
                int nextSeq = maxSeq == null ? 1 : maxSeq + 1;

                // Step 3：追加不可变快照。recorded_at 记录的是落库时间，
                // 与业务 timestampMillis 分离，便于区分事件时间与存储时间。
                AdminAuditRecordEntity entity = toEntity(record, nextSeq);
                mapper.insert(entity);
                return null;
            }
        });
    }

    /** 按 operationId 查询最新快照；不存在时返回 null。 */
    @Override
    public AdminAuditRecord get(String operationId) {
        if (operationId == null) {
            return null;
        }
        AdminAuditRecordEntity entity =
                mapper().selectLatestByOperationId(operationId);
        return entity == null ? null : toRecord(entity);
    }

    /** 按业务时间倒序返回每个 operationId 的最新快照。 */
    @Override
    public List<AdminAuditRecord> list(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        List<AdminAuditRecord> records = new ArrayList<AdminAuditRecord>();
        for (AdminAuditRecordEntity entity : mapper().listLatest(limit)) {
            records.add(toRecord(entity));
        }
        return records;
    }

    private AdminAuditRecordMapper mapper() {
        return sqlSessionTemplate.getMapper(AdminAuditRecordMapper.class);
    }

    private static AdminAuditRecordEntity toEntity(AdminAuditRecord record,
                                                   int recordSeq) {
        AdminAuditRecordEntity entity = new AdminAuditRecordEntity();
        entity.setOperationId(record.getOperationId());
        entity.setRecordSeq(recordSeq);
        entity.setOperationType(record.getOperationType());
        entity.setSceneId(record.getSceneId());
        entity.setSlotId(record.getSlotId());
        entity.setOperator(record.getOperator());
        entity.setPrincipalSource(record.getPrincipalSource());
        entity.setReason(record.getReason());
        entity.setStatus(record.getStatus() == null
                ? null : record.getStatus().name());
        entity.setTimestampMillis(record.getTimestampMillis());
        entity.setMessage(record.getMessage());
        entity.setRecordedAt(new Date());
        return entity;
    }

    private static AdminAuditRecord toRecord(AdminAuditRecordEntity entity) {
        return new AdminAuditRecord(
                entity.getOperationId(),
                entity.getOperationType(),
                entity.getSceneId(),
                entity.getSlotId(),
                entity.getOperator(),
                entity.getPrincipalSource(),
                entity.getReason(),
                entity.getStatus() == null
                        ? null : AdminAuditStatus.valueOf(entity.getStatus()),
                entity.getTimestampMillis(),
                entity.getMessage());
    }
}
