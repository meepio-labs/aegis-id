package com.meepio.middleware.aegis.id.admin.incident;

import com.meepio.middleware.aegis.id.admin.incident.entity.AdminIncidentRecordEntity;
import com.meepio.middleware.aegis.id.admin.incident.mapper.AdminIncidentRecordMapper;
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
 * 基于 MyBatis 的管理事件持久化存储。
 *
 * <p>核心执行流程：</p>
 * <pre>
 * insert:
 *   1. 开启 DB 事务
 *   2. 写入完整事件快照
 *   3. source_fingerprint 唯一键冲突时返回 false，由服务层读取已有事件
 *
 * updateStatus / attachTicket:
 *   1. 开启 DB 事务
 *   2. 执行带条件的 UPDATE
 *   3. 影响行数为 0 时返回 false，不猜测当前状态
 *
 * list:
 *   1. 使用已校验的过滤条件查询
 *   2. 按创建时间倒序返回
 * </pre>
 */
public final class MyBatisAdminIncidentStore implements AdminIncidentStore {

    /** MyBatis 会话模板，与业务 DataSource 共用事务。 */
    private final SqlSessionTemplate sqlSessionTemplate;

    /** Spring 事务模板，用于插入和条件更新。 */
    private final TransactionTemplate transactionTemplate;

    public MyBatisAdminIncidentStore(SqlSessionTemplate sqlSessionTemplate,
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

    /** 幂等注册 Mapper，不依赖宿主应用是否开启 @MapperScan。 */
    private static void registerMapper(Configuration configuration) {
        if (!configuration.hasMapper(AdminIncidentRecordMapper.class)) {
            configuration.addMapper(AdminIncidentRecordMapper.class);
        }
    }

    @Override
    public boolean insert(final AdminIncidentRecord record) {
        if (record == null) {
            throw new IllegalArgumentException("incident record must not be null");
        }
        try {
            Boolean inserted = transactionTemplate.execute(
                    new TransactionCallback<Boolean>() {
                        @Override
                        public Boolean doInTransaction(TransactionStatus status) {
                            return mapper().insert(toEntity(record)) == 1;
                        }
                    });
            return inserted != null && inserted.booleanValue();
        } catch (DuplicateKeyException ex) {
            // 并发控制面实例可能已经插入同一 sourceFingerprint。这里不能
            // 把唯一键冲突当成失败，服务层会按指纹读取既有事件并幂等返回。
            return false;
        }
    }

    @Override
    public AdminIncidentRecord get(String eventId) {
        if (eventId == null) {
            return null;
        }
        AdminIncidentRecordEntity entity = mapper().selectByEventId(eventId);
        return entity == null ? null : toRecord(entity);
    }

    @Override
    public AdminIncidentRecord getBySourceFingerprint(String sourceFingerprint) {
        if (sourceFingerprint == null) {
            return null;
        }
        AdminIncidentRecordEntity entity =
                mapper().selectBySourceFingerprint(sourceFingerprint);
        return entity == null ? null : toRecord(entity);
    }

    @Override
    public boolean updateStatus(final String eventId,
            final AdminIncidentStatus expectedStatus,
            final AdminIncidentStatus targetStatus,
            final long updatedAtMillis) {
        Boolean updated = transactionTemplate.execute(
                new TransactionCallback<Boolean>() {
                    @Override
                    public Boolean doInTransaction(TransactionStatus status) {
                        return mapper().updateStatus(eventId,
                                expectedStatus.name(), targetStatus.name(),
                                updatedAtMillis) == 1;
                    }
                });
        return updated != null && updated.booleanValue();
    }

    @Override
    public boolean attachTicket(final String eventId,
            final String ticketId,
            final String ticketUrl,
            final AdminIncidentTicketStatus ticketStatus,
            final String ticketError,
            final long updatedAtMillis) {
        Boolean updated = transactionTemplate.execute(
                new TransactionCallback<Boolean>() {
                    @Override
                    public Boolean doInTransaction(TransactionStatus status) {
                        return mapper().attachTicket(eventId, ticketId, ticketUrl,
                                ticketStatus.name(), ticketError,
                                updatedAtMillis) == 1;
                    }
                });
        return updated != null && updated.booleanValue();
    }

    @Override
    public List<AdminIncidentRecord> list(AdminIncidentQuery query) {
        if (query == null || query.getLimit() <= 0) {
            throw new IllegalArgumentException("incident query limit must be positive");
        }
        List<AdminIncidentRecord> records = new ArrayList<AdminIncidentRecord>();
        for (AdminIncidentRecordEntity entity : mapper().list(query)) {
            records.add(toRecord(entity));
        }
        return records;
    }

    private AdminIncidentRecordMapper mapper() {
        return sqlSessionTemplate.getMapper(AdminIncidentRecordMapper.class);
    }

    private static AdminIncidentRecordEntity toEntity(AdminIncidentRecord record) {
        AdminIncidentRecordEntity entity = new AdminIncidentRecordEntity();
        entity.setEventId(record.getEventId());
        entity.setSourceType(record.getSourceType());
        entity.setSourceFingerprint(record.getSourceFingerprint());
        entity.setSceneId(record.getSceneId());
        entity.setSlotId(record.getSlotId());
        entity.setSeverity(record.getSeverity().name());
        entity.setCriticalCodes(joinCodes(record.getCriticalCodes()));
        entity.setStatus(record.getStatus().name());
        entity.setTitle(record.getTitle());
        entity.setSummary(record.getSummary());
        entity.setRecommendedApprovalType(record.getRecommendedApprovalType());
        entity.setRecommendationReason(record.getRecommendationReason());
        entity.setTicketId(record.getTicketId());
        entity.setTicketUrl(record.getTicketUrl());
        entity.setTicketStatus(record.getTicketStatus().name());
        entity.setTicketError(record.getTicketError());
        entity.setCreatedAtMillis(record.getCreatedAtMillis());
        entity.setUpdatedAtMillis(record.getUpdatedAtMillis());
        entity.setRecordedAt(new Date());
        return entity;
    }

    private static AdminIncidentRecord toRecord(
            AdminIncidentRecordEntity entity) {
        return new AdminIncidentRecord(
                entity.getEventId(),
                entity.getSourceType(),
                entity.getSourceFingerprint(),
                entity.getSceneId(),
                entity.getSlotId(),
                AdminIncidentSeverity.valueOf(entity.getSeverity()),
                splitCodes(entity.getCriticalCodes()),
                AdminIncidentStatus.valueOf(entity.getStatus()),
                entity.getTitle(),
                entity.getSummary(),
                entity.getRecommendedApprovalType(),
                entity.getRecommendationReason(),
                entity.getTicketId(),
                entity.getTicketUrl(),
                AdminIncidentTicketStatus.valueOf(entity.getTicketStatus()),
                entity.getTicketError(),
                entity.getCreatedAtMillis(),
                entity.getUpdatedAtMillis());
    }

    /** 用分号连接错误码；稳定错误码本身不包含分号。 */
    private static String joinCodes(List<String> codes) {
        StringBuilder builder = new StringBuilder();
        for (String code : codes) {
            if (builder.length() > 0) {
                builder.append(';');
            }
            builder.append(code);
        }
        return builder.toString();
    }

    /** 还原错误码列表；空值按空列表处理，保证模型不可变。 */
    private static List<String> splitCodes(String value) {
        List<String> codes = new ArrayList<String>();
        if (value == null || value.trim().isEmpty()) {
            return codes;
        }
        String[] items = value.split(";", -1);
        for (String item : items) {
            if (item != null && !item.trim().isEmpty()) {
                codes.add(item);
            }
        }
        return codes;
    }
}
