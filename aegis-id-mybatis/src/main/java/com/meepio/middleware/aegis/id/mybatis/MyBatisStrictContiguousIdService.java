package com.meepio.middleware.aegis.id.mybatis;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.StrictSequenceState;
import com.meepio.middleware.aegis.id.core.model.StrictSequenceStatus;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneStatus;
import com.meepio.middleware.aegis.id.core.strict.StrictContiguousIdService;
import com.meepio.middleware.aegis.id.mybatis.entity.SceneEntity;
import com.meepio.middleware.aegis.id.mybatis.entity.StrictSequenceEntity;
import com.meepio.middleware.aegis.id.mybatis.mapper.SceneMapper;
import com.meepio.middleware.aegis.id.mybatis.mapper.StrictSequenceMapper;
import org.apache.ibatis.session.Configuration;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Date;

/**
 * 基于 MyBatis 的严格连号实现。
 *
 * <p>这条链路必须与业务事务绑定，不能自己另起事务。因此本类不使用
 * TransactionTemplate，而是通过当前 Spring 事务上下文执行 SQL：
 * 业务事务提交，编号推进一起提交；业务事务回滚，编号推进一起回滚。</p>
 *
 * <p>核心执行流程：</p>
 * <pre>
 * 1. 校验当前线程存在真实数据库事务
 * 2. 行锁读取 id_scene，确认场景为 STRICT_CONTIGUOUS / ACTIVE
 * 3. 行锁读取 id_strict_sequence
 * 4. 检查 current_seq 是否仍在布局容量内
 * 5. 条件推进 current_seq，并回读最新值
 * 6. 使用场景布局编码固定 slot=0 的完整 ID
 * </pre>
 */
public final class MyBatisStrictContiguousIdService implements StrictContiguousIdService {
    /** MyBatis 会话模板，必须与业务事务使用同一个 DataSource。 */
    private final SqlSessionTemplate sqlSessionTemplate;

    public MyBatisStrictContiguousIdService(SqlSessionTemplate sqlSessionTemplate) {
        if (sqlSessionTemplate == null) {
            throw new AegisIdException("sqlSessionTemplate must not be null");
        }
        this.sqlSessionTemplate = sqlSessionTemplate;
        registerMappers(sqlSessionTemplate.getConfiguration());
    }

    private static void registerMappers(Configuration configuration) {
        if (!configuration.hasMapper(SceneMapper.class)) {
            configuration.addMapper(SceneMapper.class);
        }
        if (!configuration.hasMapper(StrictSequenceMapper.class)) {
            configuration.addMapper(StrictSequenceMapper.class);
        }
    }

    @Override
    public long nextId(String sceneId) {
        validateSceneId(sceneId);
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new AegisIdException(
                    "STRICT_CONTIGUOUS allocation must run inside a business transaction");
        }

        SceneEntity scene = sceneMapper().selectBySceneIdForUpdate(sceneId);
        if (scene == null) {
            throw new AegisIdException("scene not found: " + sceneId);
        }
        if (!IdMode.STRICT_CONTIGUOUS.name().equals(scene.getMode())) {
            throw new AegisIdException("scene is not STRICT_CONTIGUOUS: " + sceneId);
        }
        if (!SceneStatus.ACTIVE.name().equals(scene.getSceneStatus())) {
            throw new AegisIdException("scene is not active: " + sceneId);
        }

        StrictSequenceEntity sequence = strictSequenceMapper().selectBySceneIdForUpdate(sceneId);
        if (sequence == null) {
            throw new AegisIdException("strict sequence not initialized: " + sceneId);
        }
        if (!"ACTIVE".equals(sequence.getStatus())) {
            throw new AegisIdException("strict sequence is closed: " + sceneId);
        }
        if (sequence.getCurrentSeq() > sequence.getMaxSeq()) {
            throw new AegisIdException("strict sequence exhausted: " + sceneId);
        }

        long sequenceValue = sequence.getCurrentSeq();
        long nextValue = sequenceValue + 1L;
        if (nextValue < sequenceValue) {
            throw new AegisIdException("strict sequence overflow: " + sceneId);
        }

        int updated = strictSequenceMapper().updateCurrentSeq(
                sceneId, sequenceValue, nextValue, new Date());
        if (updated != 1) {
            throw new AegisIdException("strict sequence changed during allocation");
        }

        IdLayout layout = IdLayout.valueOf(scene.getIdLayoutVersion());
        return layout.encode(0, sequenceValue);
    }

    @Override
    public Scene getScene(String sceneId) {
        validateSceneId(sceneId);
        SceneEntity entity = sceneMapper().selectBySceneId(sceneId);
        if (entity == null) {
            throw new AegisIdException("scene not found: " + sceneId);
        }
        return toScene(entity);
    }

    /**
     * 查询严格连号独立序列的只读状态。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>读取场景契约并确认 mode 为 STRICT_CONTIGUOUS；</li>
     *   <li>读取独立序列行；</li>
     *   <li>把 DB 字符串状态转换为核心枚举并返回。</li>
     * </ol>
     *
     * <p>该方法不加行锁，也不会推进状态；它只服务管理后台可见性。</p>
     */
    @Override
    public StrictSequenceState getSequence(String sceneId) {
        validateSceneId(sceneId);
        SceneEntity scene = sceneMapper().selectBySceneId(sceneId);
        if (scene == null) {
            throw new AegisIdException("scene not found: " + sceneId);
        }
        if (!IdMode.STRICT_CONTIGUOUS.name().equals(scene.getMode())) {
            throw new AegisIdException("scene is not STRICT_CONTIGUOUS: " + sceneId);
        }

        StrictSequenceEntity entity = strictSequenceMapper().selectBySceneId(sceneId);
        if (entity == null) {
            throw new AegisIdException("strict sequence not found: " + sceneId);
        }
        return new StrictSequenceState(
                entity.getSceneId(),
                entity.getCurrentSeq(),
                entity.getMaxSeq(),
                StrictSequenceStatus.valueOf(entity.getStatus()));
    }

    @Override
    public void closeScene(String sceneId) {
        validateSceneId(sceneId);
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new AegisIdException(
                    "STRICT_CONTIGUOUS close must run inside a transaction");
        }
        SceneEntity scene = sceneMapper().selectBySceneIdForUpdate(sceneId);
        if (scene == null) {
            throw new AegisIdException("scene not found: " + sceneId);
        }
        if (!IdMode.STRICT_CONTIGUOUS.name().equals(scene.getMode())) {
            throw new AegisIdException("scene is not STRICT_CONTIGUOUS: " + sceneId);
        }
        if (!SceneStatus.ACTIVE.name().equals(scene.getSceneStatus())) {
            throw new AegisIdException("scene is already closed: " + sceneId);
        }

        Date now = new Date();
        int sceneUpdated = sceneMapper().updateStatus(
                sceneId, SceneStatus.ACTIVE.name(), SceneStatus.CLOSED.name(), now);
        if (sceneUpdated != 1) {
            throw new AegisIdException("scene state changed during close");
        }
        int sequenceUpdated = strictSequenceMapper().updateStatus(
                sceneId, "ACTIVE", "CLOSED", now);
        if (sequenceUpdated != 1) {
            throw new AegisIdException("strict sequence state changed during close");
        }
    }

    private SceneMapper sceneMapper() {
        return sqlSessionTemplate.getMapper(SceneMapper.class);
    }

    private StrictSequenceMapper strictSequenceMapper() {
        return sqlSessionTemplate.getMapper(StrictSequenceMapper.class);
    }

    private static void validateSceneId(String sceneId) {
        if (sceneId == null || sceneId.trim().isEmpty()) {
            throw new AegisIdException("sceneId must not be empty");
        }
    }

    private static Scene toScene(SceneEntity entity) {
        return new Scene(
                entity.getSceneId(),
                IdMode.valueOf(entity.getMode()),
                IdLayout.valueOf(entity.getIdLayoutVersion()),
                entity.getInitialLocalSeq(),
                entity.getOwnerApp(),
                SceneStatus.valueOf(entity.getSceneStatus()));
    }
}
