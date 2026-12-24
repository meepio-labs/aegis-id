package com.meepio.middleware.aegis.id.admin.failover;

import com.meepio.middleware.aegis.id.admin.failover.entity.SlotFailoverSessionEntity;
import com.meepio.middleware.aegis.id.admin.failover.mapper.SlotFailoverSessionMapper;
import com.meepio.middleware.aegis.id.admin.failover.mapper.SlotFailoverSessionQuery;
import org.apache.ibatis.session.Configuration;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 基于 MyBatis 的槽故障切换会话存储。
 *
 * <p>该实现把控制面编排证据持久化到 DB。生产必须使用本实现或公司审批 /
 * 工单平台适配；内存实现无法跨进程恢复 PROMOTING 状态。</p>
 */
public final class MyBatisSlotFailoverStore implements SlotFailoverStore {

    /** MyBatis 会话模板。 */
    private final SqlSessionTemplate sqlSessionTemplate;

    /** Spring 事务模板。 */
    private final TransactionTemplate transactionTemplate;

    public MyBatisSlotFailoverStore(SqlSessionTemplate sqlSessionTemplate,
                                    TransactionTemplate transactionTemplate) {
        if (sqlSessionTemplate == null) {
            throw new IllegalArgumentException(
                    "sqlSessionTemplate must not be null");
        }
        if (transactionTemplate == null) {
            throw new IllegalArgumentException(
                    "transactionTemplate must not be null");
        }
        this.sqlSessionTemplate = sqlSessionTemplate;
        this.transactionTemplate = transactionTemplate;
        registerMapper(sqlSessionTemplate.getConfiguration());
    }

    /** 幂等注册 Mapper，不要求宿主应用额外配置 @MapperScan。 */
    private static void registerMapper(Configuration configuration) {
        if (!configuration.hasMapper(SlotFailoverSessionMapper.class)) {
            configuration.addMapper(SlotFailoverSessionMapper.class);
        }
    }

    @Override
    public boolean insert(final SlotFailoverSession session) {
        if (session == null) {
            throw new IllegalArgumentException("session must not be null");
        }
        try {
            Boolean inserted = transactionTemplate.execute(
                    new TransactionCallback<Boolean>() {
                        @Override
                        public Boolean doInTransaction(TransactionStatus status) {
                            return mapper().insert(toEntity(session)) == 1;
                        }
                    });
            return inserted != null && inserted.booleanValue();
        } catch (DuplicateKeyException ex) {
            // sessionId 冲突表示并发方已经创建会话；返回 false 让服务层
            // 读取已有状态，而不是覆盖证据。
            return false;
        }
    }

    @Override
    public SlotFailoverSession get(String sessionId) {
        if (sessionId == null) {
            return null;
        }
        SlotFailoverSessionEntity entity =
                mapper().selectBySessionId(sessionId);
        return entity == null ? null : toSession(entity);
    }

    @Override
    public boolean update(final String sessionId,
                          final SlotFailoverStatus expectedStatus,
                          final SlotFailoverSession target) {
        if (sessionId == null || expectedStatus == null || target == null) {
            return false;
        }
        Boolean updated = transactionTemplate.execute(
                new TransactionCallback<Boolean>() {
                    @Override
                    public Boolean doInTransaction(TransactionStatus status) {
                        return mapper().update(sessionId,
                                expectedStatus.name(), toEntity(target)) == 1;
                    }
                });
        return updated != null && updated.booleanValue();
    }

    @Override
    public List<SlotFailoverSession> list(SlotFailoverQuery query) {
        if (query == null || query.getLimit() <= 0) {
            throw new IllegalArgumentException(
                    "slot failover query limit must be positive");
        }
        SlotFailoverSessionQuery mapperQuery =
                new SlotFailoverSessionQuery(query.getLimit(),
                query.getSceneId(), query.getSlotId(),
                query.getStatus() == null ? null : query.getStatus().name());
        List<SlotFailoverSessionEntity> entities = mapper().list(mapperQuery);
        List<SlotFailoverSession> result =
                new ArrayList<SlotFailoverSession>();
        for (SlotFailoverSessionEntity entity : entities) {
            result.add(toSession(entity));
        }
        return result;
    }

    private SlotFailoverSessionMapper mapper() {
        return sqlSessionTemplate.getMapper(
                SlotFailoverSessionMapper.class);
    }

    private static SlotFailoverSessionEntity toEntity(
            SlotFailoverSession session) {
        SlotFailoverSessionEntity entity = new SlotFailoverSessionEntity();
        entity.setSessionId(session.getSessionId());
        entity.setSceneId(session.getSceneId());
        entity.setSlotId(session.getSlotId());
        entity.setExpectedEpoch(session.getExpectedEpoch());
        entity.setStatus(session.getStatus().name());
        entity.setDbAuthorizedEnd(session.getDbAuthorizedEnd());
        entity.setIsolationEvidence(session.getIsolationEvidence());
        entity.setIsolatedFrontier(session.getIsolatedFrontier());
        entity.setOperatorSafeEnd(session.getOperatorSafeEnd());
        entity.setSafeAuthorizedEnd(session.getSafeAuthorizedEnd());
        entity.setPromotedEpoch(session.getPromotedEpoch());
        entity.setOperator(session.getOperator());
        entity.setReason(session.getReason());
        entity.setErrorMessage(session.getErrorMessage());
        entity.setCreatedAtMillis(session.getCreatedAtMillis());
        entity.setUpdatedAtMillis(session.getUpdatedAtMillis());
        entity.setRecordedAt(new Date());
        return entity;
    }

    private static SlotFailoverSession toSession(
            SlotFailoverSessionEntity entity) {
        return new SlotFailoverSession(
                entity.getSessionId(),
                entity.getSceneId(),
                entity.getSlotId() == null ? 0 : entity.getSlotId(),
                entity.getExpectedEpoch() == null ? 0L
                        : entity.getExpectedEpoch(),
                SlotFailoverStatus.valueOf(entity.getStatus()),
                entity.getDbAuthorizedEnd() == null ? 0L
                        : entity.getDbAuthorizedEnd(),
                entity.getIsolationEvidence(),
                entity.getIsolatedFrontier(),
                entity.getOperatorSafeEnd(),
                entity.getSafeAuthorizedEnd() == null ? 0L
                        : entity.getSafeAuthorizedEnd(),
                entity.getPromotedEpoch() == null ? 0L
                        : entity.getPromotedEpoch(),
                entity.getOperator(),
                entity.getReason(),
                entity.getErrorMessage(),
                entity.getCreatedAtMillis() == null ? 0L
                        : entity.getCreatedAtMillis(),
                entity.getUpdatedAtMillis() == null ? 0L
                        : entity.getUpdatedAtMillis());
    }

}
