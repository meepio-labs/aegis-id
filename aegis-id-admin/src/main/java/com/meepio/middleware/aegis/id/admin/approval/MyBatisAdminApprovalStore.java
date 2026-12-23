package com.meepio.middleware.aegis.id.admin.approval;

import com.meepio.middleware.aegis.id.admin.approval.entity.AdminApprovalRecordEntity;
import com.meepio.middleware.aegis.id.admin.approval.mapper.AdminApprovalRecordMapper;
import org.apache.ibatis.session.Configuration;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 基于 MyBatis 的审批持久化存储。
 *
 * <p>所有状态推进都放在 Spring 事务中执行，条件 UPDATE 依赖数据库唯一键、
 * 行锁和影响行数。这样即使两个控制面实例并发处理同一审批单，也只有一个
 * 决策或消费会成功。</p>
 */
public final class MyBatisAdminApprovalStore implements AdminApprovalStore {

    /** MyBatis 会话模板，与业务 DataSource 共用事务。 */
    private final SqlSessionTemplate sqlSessionTemplate;

    /** Spring 事务模板，用于审批状态 CAS。 */
    private final TransactionTemplate transactionTemplate;

    public MyBatisAdminApprovalStore(SqlSessionTemplate sqlSessionTemplate,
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

    /** 幂等注册 Mapper，宿主是否配置 @MapperScan 都不影响可用性。 */
    private static void registerMapper(Configuration configuration) {
        if (!configuration.hasMapper(AdminApprovalRecordMapper.class)) {
            configuration.addMapper(AdminApprovalRecordMapper.class);
        }
    }

    @Override
    public boolean insert(final AdminApprovalRecord record) {
        Boolean inserted = transactionTemplate.execute(
                new TransactionCallback<Boolean>() {
                    @Override
                    public Boolean doInTransaction(TransactionStatus status) {
                        return mapper().insert(toEntity(record)) == 1;
                    }
                });
        return inserted != null && inserted.booleanValue();
    }

    @Override
    public AdminApprovalRecord get(String approvalId) {
        if (approvalId == null) {
            return null;
        }
        AdminApprovalRecordEntity entity =
                mapper().selectByApprovalId(approvalId);
        return entity == null ? null : toRecord(entity);
    }

    @Override
    public boolean decide(final String approvalId,
                          final AdminApprovalStatus expectedStatus,
                          final AdminApprovalRecord target) {
        Boolean updated = transactionTemplate.execute(
                new TransactionCallback<Boolean>() {
                    @Override
                    public Boolean doInTransaction(TransactionStatus status) {
                        return mapper().decide(approvalId,
                                expectedStatus.name(), toEntity(target)) == 1;
                    }
                });
        return updated != null && updated.booleanValue();
    }

    @Override
    public boolean consume(final String approvalId,
                           final AdminApprovalStatus expectedStatus,
                           final long consumedAtMillis) {
        Boolean updated = transactionTemplate.execute(
                new TransactionCallback<Boolean>() {
                    @Override
                    public Boolean doInTransaction(TransactionStatus status) {
                        return mapper().consume(approvalId,
                                expectedStatus.name(), consumedAtMillis) == 1;
                    }
                });
        return updated != null && updated.booleanValue();
    }

    @Override
    public List<AdminApprovalRecord> list(AdminApprovalQuery query) {
        if (query == null || query.getLimit() <= 0) {
            throw new IllegalArgumentException("approval query limit must be positive");
        }
        List<AdminApprovalRecord> records = new ArrayList<AdminApprovalRecord>();
        for (AdminApprovalRecordEntity entity : mapper().list(query)) {
            records.add(toRecord(entity));
        }
        return records;
    }

    private AdminApprovalRecordMapper mapper() {
        return sqlSessionTemplate.getMapper(AdminApprovalRecordMapper.class);
    }

    private static AdminApprovalRecordEntity toEntity(AdminApprovalRecord record) {
        AdminApprovalRecordEntity entity = new AdminApprovalRecordEntity();
        entity.setApprovalId(record.getApprovalId());
        entity.setOperationType(record.getOperationType());
        entity.setSceneId(record.getSceneId());
        entity.setSlotId(record.getSlotId());
        entity.setRequesterId(record.getRequesterId());
        entity.setRequesterSource(record.getRequesterSource());
        entity.setReason(record.getReason());
        entity.setTargetSnapshot(record.getTargetSnapshot());
        entity.setStatus(record.getStatus().name());
        entity.setApproverId(record.getApproverId());
        entity.setApproverSource(record.getApproverSource());
        entity.setDecisionReason(record.getDecisionReason());
        entity.setCreatedAtMillis(record.getCreatedAtMillis());
        entity.setDecidedAtMillis(record.getDecidedAtMillis() == 0L
                ? null : Long.valueOf(record.getDecidedAtMillis()));
        entity.setConsumedAtMillis(record.getConsumedAtMillis() == 0L
                ? null : Long.valueOf(record.getConsumedAtMillis()));
        entity.setRecordedAt(new Date());
        return entity;
    }

    private static AdminApprovalRecord toRecord(AdminApprovalRecordEntity entity) {
        return new AdminApprovalRecord(
                entity.getApprovalId(),
                entity.getOperationType(),
                entity.getSceneId(),
                entity.getSlotId(),
                entity.getRequesterId(),
                entity.getRequesterSource(),
                entity.getReason(),
                entity.getTargetSnapshot(),
                AdminApprovalStatus.valueOf(entity.getStatus()),
                entity.getApproverId(),
                entity.getApproverSource(),
                entity.getDecisionReason(),
                entity.getCreatedAtMillis(),
                entity.getDecidedAtMillis() == null
                        ? 0L : entity.getDecidedAtMillis().longValue(),
                entity.getConsumedAtMillis() == null
                        ? 0L : entity.getConsumedAtMillis().longValue());
    }
}
