package com.meepio.middleware.aegis.id.admin.observation;

import com.meepio.middleware.aegis.id.admin.observation.entity.ObservationSnapshotEntity;
import com.meepio.middleware.aegis.id.admin.observation.mapper.ObservationSnapshotMapper;
import com.meepio.middleware.aegis.id.core.AegisIdException;
import org.apache.ibatis.session.Configuration;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.dao.DuplicateKeyException;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 基于 MyBatis 的生产观测快照存储。
 *
 * <p>快照按写入顺序追加，不更新历史。调度任务重试同一个 snapshotId 时
 * 通过主键冲突返回 false，避免把一个时间点的指标覆盖成另一个时间点。</p>
 */
public final class MyBatisObservationSnapshotStore
        implements ObservationSnapshotStore {

    /** MyBatis 会话模板。 */
    private final SqlSessionTemplate sqlSessionTemplate;

    public MyBatisObservationSnapshotStore(SqlSessionTemplate sqlSessionTemplate) {
        if (sqlSessionTemplate == null) {
            throw new AegisIdException("sqlSessionTemplate must not be null");
        }
        this.sqlSessionTemplate = sqlSessionTemplate;
        registerMappers(sqlSessionTemplate.getConfiguration());
    }

    /** 幂等注册 Mapper，不要求宿主开启 MapperScan。 */
    private static void registerMappers(Configuration configuration) {
        if (!configuration.hasMapper(ObservationSnapshotMapper.class)) {
            configuration.addMapper(ObservationSnapshotMapper.class);
        }
    }

    @Override
    public boolean insert(ObservationSnapshot snapshot) {
        if (snapshot == null) {
            throw new AegisIdException("snapshot must not be null");
        }
        try {
            return mapper().insert(toEntity(snapshot)) == 1;
        } catch (DuplicateKeyException ex) {
            // snapshotId 是服务端生成的幂等键；冲突表示同一意图已落库。
            return false;
        }
    }

    @Override
    public List<ObservationSnapshot> list(ObservationSnapshotQuery query) {
        if (query == null || query.getLimit() <= 0) {
            throw new AegisIdException("snapshot query limit must be positive");
        }
        List<ObservationSnapshotEntity> entities = mapper().list(
                query.getSceneId(), query.getFromMillis(),
                query.getToMillis(), query.getLimit());
        List<ObservationSnapshot> result =
                new ArrayList<ObservationSnapshot>(entities.size());
        for (ObservationSnapshotEntity entity : entities) {
            result.add(toSnapshot(entity));
        }
        return result;
    }

    private ObservationSnapshotMapper mapper() {
        return sqlSessionTemplate.getMapper(ObservationSnapshotMapper.class);
    }

    private static ObservationSnapshotEntity toEntity(
            ObservationSnapshot snapshot) {
        ObservationSnapshotEntity entity = new ObservationSnapshotEntity();
        entity.setSnapshotId(snapshot.getSnapshotId());
        entity.setSceneId(snapshot.getSceneId());
        entity.setCapturedAtMillis(snapshot.getCapturedAtMillis());
        entity.setReconciliationHistoryAvailable(
                snapshot.isReconciliationHistoryAvailable());
        entity.setFailoverHistoryAvailable(
                snapshot.isFailoverHistoryAvailable());
        entity.setRecoveryHistoryAvailable(
                snapshot.isRecoveryHistoryAvailable());
        entity.setConfirmedDuplicateCount(snapshot.getConfirmedDuplicateCount());
        entity.setDuplicateRiskCount(snapshot.getDuplicateRiskCount());
        entity.setSkipSessionCount(snapshot.getSkipSessionCount());
        entity.setEstimatedSkippedIdCount(snapshot.getEstimatedSkippedIdCount());
        entity.setStalledSlotCount(snapshot.getStalledSlotCount());
        entity.setActiveRecoveryCount(snapshot.getActiveRecoveryCount());
        entity.setRecoveredRecoveryCount(snapshot.getRecoveredRecoveryCount());
        entity.setMaxRecoveryLatencyMillis(
                snapshot.getMaxRecoveryLatencyMillis());
        entity.setCapacityWarningCount(snapshot.getCapacityWarningCount());
        entity.setCapacityCriticalCount(snapshot.getCapacityCriticalCount());
        entity.setRecordedAt(new Date());
        return entity;
    }

    private static ObservationSnapshot toSnapshot(
            ObservationSnapshotEntity entity) {
        return new ObservationSnapshot(
                entity.getSnapshotId(),
                entity.getSceneId(),
                entity.getCapturedAtMillis(),
                entity.isReconciliationHistoryAvailable(),
                entity.isFailoverHistoryAvailable(),
                entity.isRecoveryHistoryAvailable(),
                entity.getConfirmedDuplicateCount(),
                entity.getDuplicateRiskCount(),
                entity.getSkipSessionCount(),
                entity.getEstimatedSkippedIdCount(),
                entity.getStalledSlotCount(),
                entity.getActiveRecoveryCount(),
                entity.getRecoveredRecoveryCount(),
                entity.getMaxRecoveryLatencyMillis(),
                entity.getCapacityWarningCount(),
                entity.getCapacityCriticalCount());
    }
}
