package com.meepio.middleware.aegis.id.mybatis;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationExecutionRecord;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationExecutionStatus;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import com.meepio.middleware.aegis.id.mybatis.entity.ReconciliationExecutionEntity;
import com.meepio.middleware.aegis.id.mybatis.entity.ReconciliationIssueEntity;
import com.meepio.middleware.aegis.id.mybatis.mapper.ReconciliationExecutionMapper;
import com.meepio.middleware.aegis.id.mybatis.mapper.ReconciliationIssueMapper;
import org.apache.ibatis.session.Configuration;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/**
 * 基于 MyBatis 的对账执行记录持久化存储。
 *
 * <p>该存储把一次对账的摘要和差异明细写入 DB，重启后仍可查询。
 * 它只保存观测和审计数据，不保存发号权威状态，也不参与任何恢复决策。</p>
 *
 * <p>核心执行流程：</p>
 * <pre>
 * 1. record：
 *    同一事务内先删除旧摘要 / 明细，再写入新摘要和差异明细
 * 2. get：
 *    先按 reportId 读取摘要，再读取差异明细并还原领域对象
 * 3. list：
 *    只查询摘要表，按开始时间倒序分页
 * </pre>
 */
public final class MyBatisReconciliationReportStore
        implements ReconciliationReportStore {
    /** MyBatis 会话模板，与事务模板必须共用同一 DataSource。 */
    private final SqlSessionTemplate sqlSessionTemplate;

    /** Spring 事务模板，保证摘要与差异明细原子写入。 */
    private final TransactionTemplate transactionTemplate;

    public MyBatisReconciliationReportStore(SqlSessionTemplate sqlSessionTemplate,
                                            TransactionTemplate transactionTemplate) {
        if (sqlSessionTemplate == null) {
            throw new AegisIdException("sqlSessionTemplate must not be null");
        }
        if (transactionTemplate == null) {
            throw new AegisIdException("transactionTemplate must not be null");
        }
        this.sqlSessionTemplate = sqlSessionTemplate;
        this.transactionTemplate = transactionTemplate;
        registerMappers(sqlSessionTemplate.getConfiguration());
    }

    /**
     * 注册本存储需要的 Mapper。
     *
     * <p>与 authority 一样做幂等注册，避免应用是否开启
     * {@code @MapperScan} 影响可用性。</p>
     */
    private static void registerMappers(Configuration configuration) {
        registerMapper(configuration, ReconciliationExecutionMapper.class);
        registerMapper(configuration, ReconciliationIssueMapper.class);
    }

    private static void registerMapper(Configuration configuration, Class<?> mapperType) {
        if (!configuration.hasMapper(mapperType)) {
            configuration.addMapper(mapperType);
        }
    }

    /** 写入一次执行记录。摘要和差异明细在同一事务内提交。 */
    @Override
    public void record(final ReconciliationExecutionRecord record) {
        if (record == null || record.getReportId() == null
                || record.getReportId().trim().isEmpty()) {
            throw new AegisIdException("reconciliation record must have reportId");
        }
        transactionTemplate.execute(new TransactionCallback<Void>() {
            @Override
            public Void doInTransaction(TransactionStatus status) {
                String reportId = record.getReportId();

                // Step 1：删除同 reportId 的旧数据，保持与内存实现一致的覆盖语义。
                issueMapper().deleteByReportId(reportId);
                executionMapper().deleteByReportId(reportId);

                // Step 2：写入摘要。issue_count 直接来自领域对象，便于列表页统计。
                executionMapper().insert(toEntity(record));

                // Step 3：逐条写入差异明细，issueSeq 保留原始顺序。
                int issueSeq = 0;
                for (ReconciliationIssue issue : record.getIssues()) {
                    issueMapper().insert(toEntity(reportId, issueSeq, issue));
                    issueSeq++;
                }
                return null;
            }
        });
    }

    /** 按 reportId 查询完整执行记录；不存在时返回 null。 */
    @Override
    public ReconciliationExecutionRecord get(String reportId) {
        if (reportId == null || reportId.trim().isEmpty()) {
            return null;
        }
        ReconciliationExecutionEntity entity =
                executionMapper().selectByReportId(reportId);
        if (entity == null) {
            return null;
        }
        List<ReconciliationIssue> issues = new ArrayList<ReconciliationIssue>();
        for (ReconciliationIssueEntity issueEntity
                : issueMapper().listByReportId(reportId)) {
            issues.add(toIssue(issueEntity));
        }
        return toRecord(entity, issues);
    }

    /**
     * 查询最近执行摘要，支持场景、槽和状态过滤。
     *
     * <p>列表是摘要投影：差异明细保持为空列表，数量使用写入时保存的
     * issue_count 快照。管理后台需要展开明细时，应按 reportId 调用
     * {@link #get(String)}，避免一次列表请求触发 N+1 查询。</p>
     */
    @Override
    public List<ReconciliationExecutionRecord> list(int limit, String sceneId,
            Integer slotId, ReconciliationExecutionStatus status) {
        if (limit <= 0) {
            throw new AegisIdException("limit must be positive");
        }
        List<ReconciliationExecutionRecord> result =
                new ArrayList<ReconciliationExecutionRecord>();
        List<ReconciliationExecutionEntity> entities = executionMapper().list(
                limit, sceneId, slotId,
                status == null ? null : status.name());
        for (ReconciliationExecutionEntity entity : entities) {
            result.add(toRecord(entity,
                    Collections.<ReconciliationIssue>emptyList()));
        }
        return result;
    }

    private ReconciliationExecutionMapper executionMapper() {
        return sqlSessionTemplate.getMapper(ReconciliationExecutionMapper.class);
    }

    private ReconciliationIssueMapper issueMapper() {
        return sqlSessionTemplate.getMapper(ReconciliationIssueMapper.class);
    }

    private static ReconciliationExecutionEntity toEntity(
            ReconciliationExecutionRecord record) {
        ReconciliationExecutionEntity entity = new ReconciliationExecutionEntity();
        entity.setReportId(record.getReportId());
        entity.setSceneId(record.getSceneId());
        entity.setSlotId(record.getSlotId());
        entity.setStartedAt(new Date(record.getStartedAtMillis()));
        entity.setFinishedAt(new Date(record.getFinishedAtMillis()));
        entity.setDurationMillis(record.getDurationMillis());
        entity.setExecutionStatus(record.getStatus().name());
        entity.setHealthy(record.isHealthy());
        entity.setCritical(record.isCritical());
        entity.setInfoCount(record.getInfoCount());
        entity.setWarnCount(record.getWarnCount());
        entity.setCriticalCount(record.getCriticalCount());
        entity.setIssueCount(record.getIssueCount());
        entity.setErrorMessage(record.getErrorMessage());
        return entity;
    }

    private static ReconciliationIssueEntity toEntity(String reportId, int issueSeq,
            ReconciliationIssue issue) {
        ReconciliationIssueEntity entity = new ReconciliationIssueEntity();
        entity.setReportId(reportId);
        entity.setIssueSeq(issueSeq);
        entity.setCode(issue.getCode());
        entity.setSeverity(issue.getSeverity().name());
        entity.setMessage(issue.getMessage());
        entity.setExpected(issue.getExpected());
        entity.setObserved(issue.getObserved());
        return entity;
    }

    private static ReconciliationIssue toIssue(ReconciliationIssueEntity entity) {
        return new ReconciliationIssue(entity.getCode(),
                ReconciliationSeverity.valueOf(entity.getSeverity()),
                entity.getMessage(), entity.getExpected(), entity.getObserved());
    }

    private static ReconciliationExecutionRecord toRecord(
            ReconciliationExecutionEntity entity,
            List<ReconciliationIssue> issues) {
        return ReconciliationExecutionRecord.restore(entity.getReportId(),
                entity.getSceneId(), entity.getSlotId(),
                entity.getStartedAt().getTime(), entity.getFinishedAt().getTime(),
                ReconciliationExecutionStatus.valueOf(entity.getExecutionStatus()),
                entity.isHealthy(), entity.isCritical(), entity.getInfoCount(),
                entity.getWarnCount(), entity.getCriticalCount(), issues,
                entity.getErrorMessage());
    }
}
