CREATE TABLE IF NOT EXISTS id_scene (
    scene_id VARCHAR(64) NOT NULL PRIMARY KEY,
    mode VARCHAR(32) NOT NULL,
    id_layout_version VARCHAR(32) NOT NULL,
    initial_local_seq BIGINT NOT NULL,
    scene_status VARCHAR(32) NOT NULL,
    owner_app VARCHAR(64) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL,
    updated_at TIMESTAMP(3) NOT NULL
);

CREATE TABLE IF NOT EXISTS id_slot_state (
    scene_id VARCHAR(64) NOT NULL,
    slot_id SMALLINT NOT NULL,
    epoch BIGINT NOT NULL,
    route_version BIGINT NOT NULL,
    authorized_end BIGINT NOT NULL,
    runtime_state VARCHAR(32) NOT NULL,
    owner VARCHAR(64) NOT NULL,
    version BIGINT NOT NULL,
    updated_at TIMESTAMP(3) NOT NULL,
    PRIMARY KEY (scene_id, slot_id)
);

CREATE TABLE IF NOT EXISTS id_range_grant (
    range_id VARCHAR(36) NOT NULL PRIMARY KEY,
    scene_id VARCHAR(64) NOT NULL,
    slot_id SMALLINT NOT NULL,
    epoch BIGINT NOT NULL,
    start BIGINT NOT NULL,
    end BIGINT NOT NULL,
    owner VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL,
    updated_at TIMESTAMP(3) NOT NULL,
    CONSTRAINT uq_id_range_slot_epoch_start UNIQUE (scene_id, slot_id, epoch, start)
);

CREATE TABLE IF NOT EXISTS id_route (
    scene_id VARCHAR(64) NOT NULL,
    slot_id SMALLINT NOT NULL,
    route_version BIGINT NOT NULL,
    epoch BIGINT NOT NULL,
    redis_bucket VARCHAR(255) NOT NULL,
    status VARCHAR(32) NOT NULL,
    published_at TIMESTAMP(3) NOT NULL,
    PRIMARY KEY (scene_id, slot_id, route_version)
);

CREATE TABLE IF NOT EXISTS id_control_operation (
    operation_id VARCHAR(36) NOT NULL PRIMARY KEY,
    scene_id VARCHAR(64) NOT NULL,
    slot_id SMALLINT,
    operation_type VARCHAR(64) NOT NULL,
    expected_epoch BIGINT NOT NULL,
    actual_epoch BIGINT NOT NULL,
    operator VARCHAR(64) NOT NULL,
    result VARCHAR(32) NOT NULL,
    detail VARCHAR(4000),
    created_at TIMESTAMP(3) NOT NULL
);

CREATE TABLE IF NOT EXISTS id_alloc_observation (
    alloc_id VARCHAR(36) NOT NULL PRIMARY KEY,
    scene_id VARCHAR(64) NOT NULL,
    slot_id SMALLINT NOT NULL,
    epoch BIGINT NOT NULL,
    range_id VARCHAR(36) NOT NULL,
    start BIGINT NOT NULL,
    end BIGINT NOT NULL,
    consumer VARCHAR(64) NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    observed_status VARCHAR(32) NOT NULL,
    collected_at TIMESTAMP(3) NOT NULL
);

CREATE TABLE IF NOT EXISTS id_strict_sequence (
    scene_id VARCHAR(64) NOT NULL PRIMARY KEY,
    current_seq BIGINT NOT NULL,
    max_seq BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL,
    updated_at TIMESTAMP(3) NOT NULL
);

CREATE TABLE IF NOT EXISTS id_reconciliation_execution (
    report_id VARCHAR(36) NOT NULL PRIMARY KEY,
    scene_id VARCHAR(64) NOT NULL,
    slot_id SMALLINT NOT NULL,
    started_at TIMESTAMP(3) NOT NULL,
    finished_at TIMESTAMP(3) NOT NULL,
    duration_millis BIGINT NOT NULL,
    execution_status VARCHAR(16) NOT NULL,
    healthy BOOLEAN NOT NULL,
    critical BOOLEAN NOT NULL,
    info_count INT NOT NULL,
    warn_count INT NOT NULL,
    critical_count INT NOT NULL,
    issue_count INT NOT NULL,
    error_message VARCHAR(1000),
    CONSTRAINT ck_id_reconciliation_status CHECK (
        execution_status IN ('SUCCESS', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS idx_id_reconciliation_slot_time
    ON id_reconciliation_execution (scene_id, slot_id, started_at);

CREATE TABLE IF NOT EXISTS id_reconciliation_issue (
    report_id VARCHAR(36) NOT NULL,
    issue_seq SMALLINT NOT NULL,
    code VARCHAR(64) NOT NULL,
    severity VARCHAR(16) NOT NULL,
    message VARCHAR(1000) NOT NULL,
    expected VARCHAR(512),
    observed VARCHAR(512),
    PRIMARY KEY (report_id, issue_seq),
    CONSTRAINT fk_id_reconciliation_issue_report FOREIGN KEY (report_id)
        REFERENCES id_reconciliation_execution (report_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_id_reconciliation_severity CHECK (
        severity IN ('INFO', 'WARN', 'CRITICAL'))
);

CREATE TABLE IF NOT EXISTS id_admin_audit_record (
    operation_id VARCHAR(36) NOT NULL,
    record_seq SMALLINT NOT NULL,
    operation_type VARCHAR(64) NOT NULL,
    scene_id VARCHAR(64),
    slot_id SMALLINT,
    operator VARCHAR(64) NOT NULL,
    principal_source VARCHAR(64),
    reason VARCHAR(512),
    status VARCHAR(16) NOT NULL,
    timestamp_millis BIGINT NOT NULL,
    message VARCHAR(1000),
    recorded_at TIMESTAMP(3) NOT NULL,
    PRIMARY KEY (operation_id, record_seq)
);

CREATE INDEX IF NOT EXISTS idx_id_admin_audit_time
    ON id_admin_audit_record (timestamp_millis);

CREATE INDEX IF NOT EXISTS idx_id_admin_audit_type_time
    ON id_admin_audit_record (operation_type, timestamp_millis);

CREATE INDEX IF NOT EXISTS idx_id_admin_audit_operator_time
    ON id_admin_audit_record (operator, timestamp_millis);

CREATE TABLE IF NOT EXISTS id_admin_approval_record (
    approval_id VARCHAR(36) NOT NULL,
    operation_type VARCHAR(32) NOT NULL,
    scene_id VARCHAR(64),
    slot_id SMALLINT,
    requester_id VARCHAR(64) NOT NULL,
    requester_source VARCHAR(64) NOT NULL,
    reason VARCHAR(512),
    target_snapshot VARCHAR(4000) NOT NULL,
    status VARCHAR(16) NOT NULL,
    approver_id VARCHAR(64),
    approver_source VARCHAR(64),
    decision_reason VARCHAR(512),
    created_at_millis BIGINT NOT NULL,
    decided_at_millis BIGINT,
    consumed_at_millis BIGINT,
    recorded_at TIMESTAMP(3) NOT NULL,
    PRIMARY KEY (approval_id),
    CONSTRAINT ck_id_admin_approval_status CHECK (
        status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELED', 'CONSUMED'))
);

CREATE INDEX IF NOT EXISTS idx_id_admin_approval_created
    ON id_admin_approval_record (created_at_millis);

CREATE INDEX IF NOT EXISTS idx_id_admin_approval_scene_status
    ON id_admin_approval_record (scene_id, status);

CREATE INDEX IF NOT EXISTS idx_id_admin_approval_requester
    ON id_admin_approval_record (requester_id, created_at_millis);

CREATE TABLE IF NOT EXISTS id_admin_incident_record (
    event_id VARCHAR(36) NOT NULL,
    source_type VARCHAR(64) NOT NULL,
    source_fingerprint VARCHAR(64) NOT NULL,
    scene_id VARCHAR(64) NOT NULL,
    slot_id SMALLINT NOT NULL,
    severity VARCHAR(8) NOT NULL,
    critical_codes VARCHAR(1000) NOT NULL,
    status VARCHAR(16) NOT NULL,
    title VARCHAR(255) NOT NULL,
    summary VARCHAR(1000) NOT NULL,
    recommended_approval_type VARCHAR(64) NOT NULL,
    recommendation_reason VARCHAR(512) NOT NULL,
    ticket_id VARCHAR(128),
    ticket_url VARCHAR(512),
    ticket_status VARCHAR(16) NOT NULL,
    ticket_error VARCHAR(512),
    created_at_millis BIGINT NOT NULL,
    updated_at_millis BIGINT NOT NULL,
    recorded_at TIMESTAMP(3) NOT NULL,
    PRIMARY KEY (event_id),
    CONSTRAINT uq_id_admin_incident_fingerprint UNIQUE (source_fingerprint),
    CONSTRAINT ck_id_admin_incident_severity CHECK (
        severity IN ('P0', 'P1', 'P2')),
    CONSTRAINT ck_id_admin_incident_status CHECK (
        status IN ('OPEN', 'PROCESSING', 'CLOSED')),
    CONSTRAINT ck_id_admin_incident_ticket_status CHECK (
        ticket_status IN ('NONE', 'LINKED', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS idx_id_admin_incident_created
    ON id_admin_incident_record (created_at_millis);

CREATE INDEX IF NOT EXISTS idx_id_admin_incident_scene_status
    ON id_admin_incident_record (scene_id, status, created_at_millis);

CREATE INDEX IF NOT EXISTS idx_id_admin_incident_slot
    ON id_admin_incident_record (scene_id, slot_id, created_at_millis);

CREATE TABLE IF NOT EXISTS id_slot_failover_session (
    session_id VARCHAR(36) NOT NULL,
    scene_id VARCHAR(64) NOT NULL,
    slot_id SMALLINT NOT NULL,
    expected_epoch BIGINT NOT NULL,
    status VARCHAR(24) NOT NULL,
    db_authorized_end BIGINT NOT NULL,
    isolation_evidence VARCHAR(512),
    isolated_frontier BIGINT,
    operator_safe_end BIGINT,
    safe_authorized_end BIGINT NOT NULL,
    promoted_epoch BIGINT NOT NULL,
    operator VARCHAR(64) NOT NULL,
    reason VARCHAR(512) NOT NULL,
    error_message VARCHAR(1000),
    created_at_millis BIGINT NOT NULL,
    updated_at_millis BIGINT NOT NULL,
    recorded_at TIMESTAMP(3) NOT NULL,
    PRIMARY KEY (session_id),
    CONSTRAINT ck_id_slot_failover_status CHECK (
        status IN ('FROZEN', 'ISOLATED', 'FRONTIER_COLLECTED',
                   'PROMOTING', 'PROMOTED', 'FAILED', 'CANCELED'))
);

CREATE INDEX IF NOT EXISTS idx_id_slot_failover_created
    ON id_slot_failover_session (created_at_millis);

CREATE INDEX IF NOT EXISTS idx_id_slot_failover_scene_slot
    ON id_slot_failover_session (scene_id, slot_id, created_at_millis);

CREATE INDEX IF NOT EXISTS idx_id_slot_failover_scene_status
    ON id_slot_failover_session (scene_id, status, created_at_millis);

-- DB_ONLY 槽恢复编排会话。active_scope 用于数据库层强制同一槽最多只有
-- 一个非终态恢复；终态写 NULL，H2 唯一索引允许多个 NULL。
CREATE TABLE IF NOT EXISTS id_slot_recovery_session (
    session_id VARCHAR(36) NOT NULL,
    scene_id VARCHAR(64) NOT NULL,
    slot_id SMALLINT NOT NULL,
    expected_epoch BIGINT NOT NULL,
    expected_route_version BIGINT NOT NULL,
    status VARCHAR(24) NOT NULL,
    db_authorized_end BIGINT NOT NULL,
    new_redis_bucket VARCHAR(256) NOT NULL,
    redis_ready_evidence VARCHAR(512),
    old_entry_isolation_evidence VARCHAR(512),
    recovered_route_version BIGINT NOT NULL,
    operator VARCHAR(64) NOT NULL,
    reason VARCHAR(512) NOT NULL,
    error_message VARCHAR(1000),
    created_at_millis BIGINT NOT NULL,
    updated_at_millis BIGINT NOT NULL,
    active_scope VARCHAR(80),
    recorded_at TIMESTAMP(3) NOT NULL,
    PRIMARY KEY (session_id),
    CONSTRAINT uk_id_slot_recovery_active UNIQUE (active_scope),
    CONSTRAINT ck_id_slot_recovery_status CHECK (
        status IN ('CREATED', 'REDIS_READY', 'OLD_ENTRY_ISOLATED',
                   'RECOVERING', 'RECOVERED', 'FAILED', 'CANCELED'))
);

CREATE INDEX IF NOT EXISTS idx_id_slot_recovery_created
    ON id_slot_recovery_session (created_at_millis);

CREATE INDEX IF NOT EXISTS idx_id_slot_recovery_scene_slot
    ON id_slot_recovery_session (scene_id, slot_id, created_at_millis);

CREATE INDEX IF NOT EXISTS idx_id_slot_recovery_scene_status
    ON id_slot_recovery_session (scene_id, status, created_at_millis);

-- 业务 ID 抽样对账报告摘要。
-- 与单槽对账执行记录分开保存，避免把“平台状态对账”和“业务落库抽样”
-- 两种不同语义混在同一张表。
CREATE TABLE IF NOT EXISTS id_business_reconciliation_report (
    report_id VARCHAR(36) NOT NULL,
    scene_id VARCHAR(64) NOT NULL,
    scene_mode VARCHAR(32) NOT NULL,
    source_name VARCHAR(128) NOT NULL,
    sample_count INT NOT NULL,
    checked_at TIMESTAMP(3) NOT NULL,
    healthy BOOLEAN NOT NULL,
    critical BOOLEAN NOT NULL,
    info_count INT NOT NULL,
    warn_count INT NOT NULL,
    critical_count INT NOT NULL,
    issue_count INT NOT NULL,
    recorded_at TIMESTAMP(3) NOT NULL,
    PRIMARY KEY (report_id)
);

CREATE INDEX IF NOT EXISTS idx_id_business_reconciliation_scene_time
    ON id_business_reconciliation_report (scene_id, checked_at);

CREATE INDEX IF NOT EXISTS idx_id_business_reconciliation_time
    ON id_business_reconciliation_report (checked_at);

-- 业务抽样对账差异明细。
-- issue_seq 保留报告生成时的顺序，便于复盘时还原样本处理过程。
CREATE TABLE IF NOT EXISTS id_business_reconciliation_issue (
    report_id VARCHAR(36) NOT NULL,
    issue_seq SMALLINT NOT NULL,
    code VARCHAR(64) NOT NULL,
    severity VARCHAR(16) NOT NULL,
    message VARCHAR(1000) NOT NULL,
    expected VARCHAR(512),
    observed VARCHAR(512),
    PRIMARY KEY (report_id, issue_seq),
    CONSTRAINT fk_id_business_issue_report FOREIGN KEY (report_id)
        REFERENCES id_business_reconciliation_report (report_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_id_business_severity CHECK (
        severity IN ('INFO', 'WARN', 'CRITICAL'))
);

-- 报表异步导出任务。
-- content 只在任务成功后写入，列表 SQL 会显式排除该大字段，避免管理
-- 后台刷新任务列表时把 CSV 全量拉入内存。
CREATE TABLE IF NOT EXISTS id_report_export_task (
    task_id VARCHAR(36) NOT NULL,
    type VARCHAR(32) NOT NULL,
    scene_id VARCHAR(64),
    target_report_id VARCHAR(36),
    history_limit INT NOT NULL,
    requester_id VARCHAR(64) NOT NULL,
    requester_source VARCHAR(64) NOT NULL,
    reason VARCHAR(512) NOT NULL,
    status VARCHAR(16) NOT NULL,
    row_count INT NOT NULL,
    error_message VARCHAR(1000),
    created_at_millis BIGINT NOT NULL,
    updated_at_millis BIGINT NOT NULL,
    recorded_at TIMESTAMP(3) NOT NULL,
    content CLOB,
    PRIMARY KEY (task_id),
    CONSTRAINT ck_id_report_export_type CHECK (
        type IN ('OBSERVATION', 'BUSINESS_SUMMARY', 'BUSINESS_DETAIL')),
    CONSTRAINT ck_id_report_export_status CHECK (
        status IN ('PENDING', 'RUNNING', 'SUCCESS', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS idx_id_report_export_created
    ON id_report_export_task (created_at_millis);

CREATE INDEX IF NOT EXISTS idx_id_report_export_status_created
    ON id_report_export_task (status, created_at_millis);

-- 生产观测报表快照。
-- 只保存汇总指标：趋势页用于定位异常窗口，复盘时仍需读取完整观测报表
-- 或异步导出证据；三个 available 字段用于防止把数据源缺失误读为健康。
CREATE TABLE IF NOT EXISTS id_observation_snapshot (
    snapshot_id VARCHAR(36) NOT NULL,
    scene_id VARCHAR(64),
    captured_at_millis BIGINT NOT NULL,
    reconciliation_history_available BOOLEAN NOT NULL,
    failover_history_available BOOLEAN NOT NULL,
    recovery_history_available BOOLEAN NOT NULL,
    confirmed_duplicate_count INT NOT NULL,
    duplicate_risk_count INT NOT NULL,
    skip_session_count INT NOT NULL,
    estimated_skipped_id_count BIGINT NOT NULL,
    stalled_slot_count INT NOT NULL,
    active_recovery_count INT NOT NULL,
    recovered_recovery_count INT NOT NULL,
    max_recovery_latency_millis BIGINT NOT NULL,
    capacity_warning_count INT NOT NULL,
    capacity_critical_count INT NOT NULL,
    recorded_at TIMESTAMP(3) NOT NULL,
    PRIMARY KEY (snapshot_id)
);

CREATE INDEX IF NOT EXISTS idx_id_observation_snapshot_scene_time
    ON id_observation_snapshot (scene_id, captured_at_millis);

CREATE INDEX IF NOT EXISTS idx_id_observation_snapshot_time
    ON id_observation_snapshot (captured_at_millis);
