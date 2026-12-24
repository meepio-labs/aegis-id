package com.meepio.middleware.aegis.id.admin.business;

import com.meepio.middleware.aegis.id.admin.business.entity.BusinessIdSampleIssueEntity;
import com.meepio.middleware.aegis.id.admin.business.entity.BusinessIdSampleReportEntity;
import com.meepio.middleware.aegis.id.admin.business.mapper.BusinessIdSampleIssueMapper;
import com.meepio.middleware.aegis.id.admin.business.mapper.BusinessIdSampleReportMapper;
import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReport;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReportStore;
import org.apache.ibatis.session.Configuration;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 基于 MyBatis 的业务 ID 抽样对账报告持久化存储。
 *
 * <p>该存储把一次业务抽样对账的摘要和差异明细写入 DB，重启后仍可查询。
 * 它只保存观测和审计数据，不保存发号权威状态，也不参与任何恢复决策。</p>
 *
 * <p>核心执行流程：</p>
 * <pre>
 * 1. record：
 *    同一事务内先删除旧摘要 / 明细，再写入新摘要和差异明细
 * 2. get：
 *    先按 reportId 读取摘要，再读取差异明细并还原领域对象
 * 3. list：
 *    只查询摘要表，按报告生成时间倒序分页
 * </pre>
 */
public final class MyBatisBusinessIdSampleReportStore
        implements BusinessIdSampleReportStore {
    /** MyBatis 会话模板，与事务模板必须共用同一 DataSource。 */
    private final SqlSessionTemplate sqlSessionTemplate;

    /** Spring 事务模板，保证摘要与差异明细原子写入。 */
    private final TransactionTemplate transactionTemplate;

    public MyBatisBusinessIdSampleReportStore(
            SqlSessionTemplate sqlSessionTemplate,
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
     * <p>与 audit / incident 一样做幂等注册，避免应用是否开启
     * {@code @MapperScan} 影响可用性。</p>
     */
    private static void registerMappers(Configuration configuration) {
        registerMapper(configuration, BusinessIdSampleReportMapper.class);
        registerMapper(configuration, BusinessIdSampleIssueMapper.class);
    }

    private static void registerMapper(Configuration configuration,
            Class<?> mapperType) {
        if (!configuration.hasMapper(mapperType)) {
            configuration.addMapper(mapperType);
        }
    }

    /** 写入一份报告。摘要和差异明细在同一事务内提交。 */
    @Override
    public void record(final BusinessIdSampleReport report) {
        if (report == null || report.getReportId() == null
                || report.getReportId().trim().isEmpty()) {
            throw new AegisIdException("business report must have reportId");
        }
        transactionTemplate.execute(new TransactionCallback<Void>() {
            @Override
            public Void doInTransaction(TransactionStatus status) {
                String reportId = report.getReportId();

                // Step 1：删除同 reportId 的旧数据，保持与内存实现一致的覆盖语义。
                issueMapper().deleteByReportId(reportId);
                reportMapper().deleteByReportId(reportId);

                // Step 2：写入摘要。各计数直接来自领域对象，便于列表页统计。
                reportMapper().insert(toEntity(report));

                // Step 3：逐条写入差异明细，issueSeq 保留原始顺序。
                int issueSeq = 0;
                for (ReconciliationIssue issue : report.getIssues()) {
                    issueMapper().insert(toIssueEntity(reportId, issueSeq, issue));
                    issueSeq++;
                }
                return null;
            }
        });
    }

    /** 按 reportId 查询完整报告；不存在时返回 null。 */
    @Override
    public BusinessIdSampleReport get(String reportId) {
        if (reportId == null || reportId.trim().isEmpty()) {
            return null;
        }
        BusinessIdSampleReportEntity entity =
                reportMapper().selectByReportId(reportId);
        if (entity == null) {
            return null;
        }
        List<BusinessIdSampleIssueEntity> issueEntities =
                issueMapper().listByReportId(reportId);
        return toReport(entity, issueEntities);
    }

    /** 查询最近报告摘要，按生成时间倒序返回。 */
    @Override
    public List<BusinessIdSampleReport> list(int limit, String sceneId) {
        if (limit <= 0) {
            throw new AegisIdException("limit must be positive");
        }
        List<BusinessIdSampleReportEntity> entities =
                reportMapper().list(limit, sceneId);
        List<BusinessIdSampleReport> result =
                new ArrayList<BusinessIdSampleReport>();
        for (BusinessIdSampleReportEntity entity : entities) {
            List<BusinessIdSampleIssueEntity> issues =
                    issueMapper().listByReportId(entity.getReportId());
            result.add(toReport(entity, issues));
        }
        return result;
    }

    private BusinessIdSampleReportMapper reportMapper() {
        return sqlSessionTemplate.getMapper(
                BusinessIdSampleReportMapper.class);
    }

    private BusinessIdSampleIssueMapper issueMapper() {
        return sqlSessionTemplate.getMapper(
                BusinessIdSampleIssueMapper.class);
    }

    private static BusinessIdSampleReportEntity toEntity(
            BusinessIdSampleReport report) {
        BusinessIdSampleReportEntity entity = new BusinessIdSampleReportEntity();
        entity.setReportId(report.getReportId());
        entity.setSceneId(report.getSceneId());
        entity.setSceneMode(report.getMode().name());
        entity.setSourceName(report.getSourceName());
        entity.setSampleCount(report.getSampleCount());
        entity.setCheckedAt(new Date(report.getCheckedAtMillis()));
        entity.setHealthy(report.isHealthy());
        entity.setCritical(report.isCritical());
        entity.setInfoCount(report.getInfoCount());
        entity.setWarnCount(report.getWarnCount());
        entity.setCriticalCount(report.getCriticalCount());
        entity.setIssueCount(report.getIssueCount());
        entity.setRecordedAt(new Date());
        return entity;
    }

    private static BusinessIdSampleIssueEntity toIssueEntity(
            String reportId, int issueSeq, ReconciliationIssue issue) {
        BusinessIdSampleIssueEntity entity = new BusinessIdSampleIssueEntity();
        entity.setReportId(reportId);
        entity.setIssueSeq(issueSeq);
        entity.setCode(issue.getCode());
        entity.setSeverity(issue.getSeverity().name());
        entity.setMessage(issue.getMessage());
        entity.setExpected(issue.getExpected());
        entity.setObserved(issue.getObserved());
        return entity;
    }

    private static BusinessIdSampleReport toReport(
            BusinessIdSampleReportEntity entity,
            List<BusinessIdSampleIssueEntity> issueEntities) {
        List<ReconciliationIssue> issues =
                new ArrayList<ReconciliationIssue>();
        for (BusinessIdSampleIssueEntity issueEntity : issueEntities) {
            issues.add(new ReconciliationIssue(
                    issueEntity.getCode(),
                    ReconciliationSeverity.valueOf(issueEntity.getSeverity()),
                    issueEntity.getMessage(),
                    issueEntity.getExpected(),
                    issueEntity.getObserved()));
        }
        return new BusinessIdSampleReport(
                entity.getReportId(),
                entity.getSceneId(),
                IdMode.valueOf(entity.getSceneMode()),
                entity.getSourceName(),
                entity.getSampleCount(),
                entity.getCheckedAt().getTime(),
                issues);
    }
}
