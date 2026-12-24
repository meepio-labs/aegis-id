package com.meepio.middleware.aegis.id.admin.recovery;

import com.meepio.middleware.aegis.id.admin.recovery.entity.SlotRecoverySessionEntity;
import com.meepio.middleware.aegis.id.admin.recovery.mapper.SlotRecoverySessionMapper;
import com.meepio.middleware.aegis.id.admin.recovery.mapper.SlotRecoverySessionQuery;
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
 * 基于 MyBatis 的恢复会话存储。
 *
 * <p>生产必须使用本实现或接入公司工单系统。RECOVERING 是崩溃窗口，只有
 * DB 持久化会话才能支持跨进程人工对账和事后解释。</p>
 */
public final class MyBatisSlotRecoveryStore implements SlotRecoveryStore {

    /** MyBatis 会话模板。 */
    private final SqlSessionTemplate sqlSessionTemplate;

    /** Spring 事务模板。 */
    private final TransactionTemplate transactionTemplate;

    public MyBatisSlotRecoveryStore(SqlSessionTemplate sqlSessionTemplate,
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
        if (!configuration.hasMapper(SlotRecoverySessionMapper.class)) {
            configuration.addMapper(SlotRecoverySessionMapper.class);
        }
    }

    @Override
    public boolean insert(final SlotRecoverySession session) {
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
            // sessionId 或 active_scope 冲突都返回 false；服务层随后读取
            //当前状态并给出明确错误，不能覆盖已有会话证据。
            return false;
        }
    }

    @Override
    public SlotRecoverySession get(String sessionId) {
        if (sessionId == null) {
            return null;
        }
        SlotRecoverySessionEntity entity =
                mapper().selectBySessionId(sessionId);
        return entity == null ? null : toSession(entity);
    }

    @Override
    public boolean update(final String sessionId,
                          final SlotRecoveryStatus expectedStatus,
                          final SlotRecoverySession target) {
        if (sessionId == null || expectedStatus == null || target == null) {
            return false;
        }
        Boolean updated = transactionTemplate.execute(
                new TransactionCallback<Boolean>() {
                    @Override
                    public Boolean doInTransaction(TransactionStatus status) {
                        return mapper().update(sessionId, expectedStatus.name(),
                                toEntity(target)) == 1;
                    }
                });
        return updated != null && updated.booleanValue();
    }

    @Override
    public List<SlotRecoverySession> list(SlotRecoveryQuery query) {
        if (query == null || query.getLimit() <= 0) {
            throw new IllegalArgumentException(
                    "slot recovery query limit must be positive");
        }
        SlotRecoverySessionQuery mapperQuery =
                new SlotRecoverySessionQuery(query.getLimit(),
                        query.getSceneId(), query.getSlotId(),
                        query.getStatus() == null
                                ? null : query.getStatus().name());
        List<SlotRecoverySessionEntity> entities = mapper().list(mapperQuery);
        List<SlotRecoverySession> result =
                new ArrayList<SlotRecoverySession>();
        for (SlotRecoverySessionEntity entity : entities) {
            result.add(toSession(entity));
        }
        return result;
    }

    private SlotRecoverySessionMapper mapper() {
        return sqlSessionTemplate.getMapper(SlotRecoverySessionMapper.class);
    }

    /** 业务对象转持久化对象，并计算活跃槽占位。 */
    private static SlotRecoverySessionEntity toEntity(
            SlotRecoverySession session) {
        SlotRecoverySessionEntity entity = new SlotRecoverySessionEntity();
        entity.setSessionId(session.getSessionId());
        entity.setSceneId(session.getSceneId());
        entity.setSlotId(Integer.valueOf(session.getSlotId()));
        entity.setExpectedEpoch(Long.valueOf(session.getExpectedEpoch()));
        entity.setExpectedRouteVersion(
                Long.valueOf(session.getExpectedRouteVersion()));
        entity.setStatus(session.getStatus().name());
        entity.setDbAuthorizedEnd(
                Long.valueOf(session.getDbAuthorizedEnd()));
        entity.setNewRedisBucket(session.getNewRedisBucket());
        entity.setRedisReadyEvidence(session.getRedisReadyEvidence());
        entity.setOldEntryIsolationEvidence(
                session.getOldEntryIsolationEvidence());
        entity.setRecoveredRouteVersion(
                Long.valueOf(session.getRecoveredRouteVersion()));
        entity.setOperator(session.getOperator());
        entity.setReason(session.getReason());
        entity.setErrorMessage(session.getErrorMessage());
        entity.setCreatedAtMillis(
                Long.valueOf(session.getCreatedAtMillis()));
        entity.setUpdatedAtMillis(
                Long.valueOf(session.getUpdatedAtMillis()));
        entity.setActiveScope(session.activeScope());
        entity.setRecordedAt(new Date());
        return entity;
    }

    /** 持久化对象转业务对象；recordedAt 不参与业务状态机。 */
    private static SlotRecoverySession toSession(
            SlotRecoverySessionEntity entity) {
        return new SlotRecoverySession(entity.getSessionId(),
                entity.getSceneId(), entity.getSlotId().intValue(),
                entity.getExpectedEpoch().longValue(),
                entity.getExpectedRouteVersion().longValue(),
                SlotRecoveryStatus.valueOf(entity.getStatus()),
                entity.getDbAuthorizedEnd().longValue(),
                entity.getNewRedisBucket(), entity.getRedisReadyEvidence(),
                entity.getOldEntryIsolationEvidence(),
                entity.getRecoveredRouteVersion().longValue(),
                entity.getOperator(), entity.getReason(),
                entity.getErrorMessage(), entity.getCreatedAtMillis().longValue(),
                entity.getUpdatedAtMillis().longValue());
    }
}
