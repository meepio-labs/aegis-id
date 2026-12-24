CREATE TABLE IF NOT EXISTS id_scene (
    scene_id VARCHAR(64) NOT NULL PRIMARY KEY,
    mode VARCHAR(32) NOT NULL,
    id_layout_version VARCHAR(32) NOT NULL,
    initial_local_seq BIGINT UNSIGNED NOT NULL,
    scene_status VARCHAR(32) NOT NULL,
    owner_app VARCHAR(64) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    CONSTRAINT ck_id_scene_mode CHECK (mode IN ('UNIQUE_TREND', 'STRICT_CONTIGUOUS')),
    CONSTRAINT ck_id_scene_status CHECK (scene_status IN ('ACTIVE', 'FROZEN', 'CLOSED'))
);

CREATE TABLE IF NOT EXISTS id_slot_state (
    scene_id VARCHAR(64) NOT NULL,
    slot_id TINYINT UNSIGNED NOT NULL,
    epoch BIGINT UNSIGNED NOT NULL,
    route_version BIGINT UNSIGNED NOT NULL,
    authorized_end BIGINT UNSIGNED NOT NULL,
    runtime_state VARCHAR(32) NOT NULL,
    owner VARCHAR(64) NOT NULL,
    version BIGINT UNSIGNED NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (scene_id, slot_id),
    KEY idx_id_slot_scene_runtime (scene_id, runtime_state),
    CONSTRAINT ck_id_slot_runtime CHECK (runtime_state IN ('NORMAL', 'SUSPECT', 'DB_ONLY', 'FROZEN'))
);

CREATE TABLE IF NOT EXISTS id_range_grant (
    range_id CHAR(36) NOT NULL PRIMARY KEY,
    scene_id VARCHAR(64) NOT NULL,
    slot_id TINYINT UNSIGNED NOT NULL,
    epoch BIGINT UNSIGNED NOT NULL,
    start BIGINT UNSIGNED NOT NULL,
    end BIGINT UNSIGNED NOT NULL,
    owner VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    KEY idx_id_range_slot (scene_id, slot_id, epoch, start),
    KEY idx_id_range_status (scene_id, slot_id, status),
    CONSTRAINT uq_id_range_slot_epoch_start UNIQUE (scene_id, slot_id, epoch, start),
    CONSTRAINT ck_id_range_status CHECK (status IN ('REQUESTED', 'GRANTED', 'INSTALLED', 'CONSUMING', 'CLOSED', 'ABANDONED', 'UNCERTAIN')),
    CONSTRAINT ck_id_range_boundary CHECK (end > start)
);

CREATE TABLE IF NOT EXISTS id_route (
    scene_id VARCHAR(64) NOT NULL,
    slot_id TINYINT UNSIGNED NOT NULL,
    route_version BIGINT UNSIGNED NOT NULL,
    epoch BIGINT UNSIGNED NOT NULL,
    redis_bucket VARCHAR(255) NOT NULL,
    status VARCHAR(32) NOT NULL,
    published_at DATETIME(3) NOT NULL,
    PRIMARY KEY (scene_id, slot_id, route_version),
    KEY idx_id_route_active (scene_id, slot_id, status),
    CONSTRAINT ck_id_route_status CHECK (status IN ('ACTIVE', 'DRAINING', 'CLOSED'))
);

CREATE TABLE IF NOT EXISTS id_control_operation (
    operation_id CHAR(36) NOT NULL PRIMARY KEY,
    scene_id VARCHAR(64) NOT NULL,
    slot_id TINYINT UNSIGNED NULL,
    operation_type VARCHAR(64) NOT NULL,
    expected_epoch BIGINT UNSIGNED NOT NULL,
    actual_epoch BIGINT UNSIGNED NOT NULL,
    operator VARCHAR(64) NOT NULL,
    result VARCHAR(32) NOT NULL,
    detail JSON NULL,
    created_at DATETIME(3) NOT NULL,
    KEY idx_id_control_slot_time (scene_id, slot_id, created_at),
    KEY idx_id_control_type (operation_type, result, created_at)
);

CREATE TABLE IF NOT EXISTS id_alloc_observation (
    alloc_id CHAR(36) NOT NULL PRIMARY KEY,
    scene_id VARCHAR(64) NOT NULL,
    slot_id TINYINT UNSIGNED NOT NULL,
    epoch BIGINT UNSIGNED NOT NULL,
    range_id CHAR(36) NOT NULL,
    start BIGINT UNSIGNED NOT NULL,
    end BIGINT UNSIGNED NOT NULL,
    consumer VARCHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    observed_status VARCHAR(32) NOT NULL,
    collected_at DATETIME(3) NOT NULL,
    KEY idx_id_alloc_slot (scene_id, slot_id, epoch, range_id),
    KEY idx_id_alloc_consumer (consumer, collected_at),
    CONSTRAINT ck_id_alloc_status CHECK (observed_status IN ('REQUESTED', 'ALLOCATED', 'CONSUMING', 'CLOSED', 'ABANDONED', 'UNCERTAIN'))
);

CREATE TABLE IF NOT EXISTS id_strict_sequence (
    scene_id VARCHAR(64) NOT NULL PRIMARY KEY,
    current_seq BIGINT UNSIGNED NOT NULL,
    max_seq BIGINT UNSIGNED NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    CONSTRAINT ck_id_strict_status CHECK (status IN ('ACTIVE', 'CLOSED')),
    CONSTRAINT ck_id_strict_boundary CHECK (max_seq >= current_seq)
);

CREATE TABLE IF NOT EXISTS id_reconciliation_execution (
    report_id CHAR(36) NOT NULL PRIMARY KEY,
    scene_id VARCHAR(64) NOT NULL,
    slot_id TINYINT UNSIGNED NOT NULL,
    started_at DATETIME(3) NOT NULL,
    finished_at DATETIME(3) NOT NULL,
    duration_millis BIGINT UNSIGNED NOT NULL,
    execution_status VARCHAR(16) NOT NULL,
    healthy TINYINT(1) NOT NULL,
    critical TINYINT(1) NOT NULL,
    info_count INT NOT NULL,
    warn_count INT NOT NULL,
    critical_count INT NOT NULL,
    issue_count INT NOT NULL,
    error_message VARCHAR(1000) NULL,
    KEY idx_id_reconciliation_slot_time (scene_id, slot_id, started_at),
    CONSTRAINT ck_id_reconciliation_status CHECK (
        execution_status IN ('SUCCESS', 'FAILED'))
);

CREATE TABLE IF NOT EXISTS id_reconciliation_issue (
    report_id CHAR(36) NOT NULL,
    issue_seq SMALLINT UNSIGNED NOT NULL,
    code VARCHAR(64) NOT NULL,
    severity VARCHAR(16) NOT NULL,
    message VARCHAR(1000) NOT NULL,
    expected VARCHAR(512) NULL,
    observed VARCHAR(512) NULL,
    PRIMARY KEY (report_id, issue_seq),
    CONSTRAINT fk_id_reconciliation_issue_report FOREIGN KEY (report_id)
        REFERENCES id_reconciliation_execution (report_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_id_reconciliation_severity CHECK (
        severity IN ('INFO', 'WARN', 'CRITICAL'))
);

CREATE TABLE IF NOT EXISTS id_admin_audit_record (
    operation_id CHAR(36) NOT NULL,
    record_seq SMALLINT UNSIGNED NOT NULL,
    operation_type VARCHAR(64) NOT NULL,
    scene_id VARCHAR(64) NULL,
    slot_id TINYINT UNSIGNED NULL,
    operator VARCHAR(64) NOT NULL,
    principal_source VARCHAR(64) NULL,
    reason VARCHAR(512) NULL,
    status VARCHAR(16) NOT NULL,
    timestamp_millis BIGINT UNSIGNED NOT NULL,
    message VARCHAR(1000) NULL,
    recorded_at DATETIME(3) NOT NULL,
    PRIMARY KEY (operation_id, record_seq),
    KEY idx_id_admin_audit_time (timestamp_millis),
    KEY idx_id_admin_audit_type_time (operation_type, timestamp_millis),
    KEY idx_id_admin_audit_operator_time (operator, timestamp_millis),
    CONSTRAINT ck_id_admin_audit_status CHECK (
        status IN ('SUBMITTED', 'SUCCESS', 'FAILED'))
);

CREATE TABLE IF NOT EXISTS id_admin_approval_record (
    approval_id CHAR(36) NOT NULL,
    operation_type VARCHAR(32) NOT NULL,
    scene_id VARCHAR(64) NULL,
    slot_id TINYINT UNSIGNED NULL,
    requester_id VARCHAR(64) NOT NULL,
    requester_source VARCHAR(64) NOT NULL,
    reason VARCHAR(512) NULL,
    target_snapshot VARCHAR(4000) NOT NULL,
    status VARCHAR(16) NOT NULL,
    approver_id VARCHAR(64) NULL,
    approver_source VARCHAR(64) NULL,
    decision_reason VARCHAR(512) NULL,
    created_at_millis BIGINT UNSIGNED NOT NULL,
    decided_at_millis BIGINT UNSIGNED NULL,
    consumed_at_millis BIGINT UNSIGNED NULL,
    recorded_at DATETIME(3) NOT NULL,
    PRIMARY KEY (approval_id),
    KEY idx_id_admin_approval_created (created_at_millis),
    KEY idx_id_admin_approval_scene_status (scene_id, status),
    KEY idx_id_admin_approval_requester (requester_id, created_at_millis),
    CONSTRAINT ck_id_admin_approval_status CHECK (
        status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELED', 'CONSUMED'))
);

CREATE TABLE IF NOT EXISTS id_admin_incident_record (
    event_id CHAR(36) NOT NULL,
    source_type VARCHAR(64) NOT NULL,
    source_fingerprint CHAR(64) NOT NULL,
    scene_id VARCHAR(64) NOT NULL,
    slot_id TINYINT UNSIGNED NOT NULL,
    severity VARCHAR(8) NOT NULL,
    critical_codes VARCHAR(1000) NOT NULL,
    status VARCHAR(16) NOT NULL,
    title VARCHAR(255) NOT NULL,
    summary VARCHAR(1000) NOT NULL,
    recommended_approval_type VARCHAR(64) NOT NULL,
    recommendation_reason VARCHAR(512) NOT NULL,
    ticket_id VARCHAR(128) NULL,
    ticket_url VARCHAR(512) NULL,
    ticket_status VARCHAR(16) NOT NULL,
    ticket_error VARCHAR(512) NULL,
    created_at_millis BIGINT UNSIGNED NOT NULL,
    updated_at_millis BIGINT UNSIGNED NOT NULL,
    recorded_at DATETIME(3) NOT NULL,
    PRIMARY KEY (event_id),
    KEY idx_id_admin_incident_created (created_at_millis),
    KEY idx_id_admin_incident_scene_status (scene_id, status, created_at_millis),
    KEY idx_id_admin_incident_slot (scene_id, slot_id, created_at_millis),
    CONSTRAINT uq_id_admin_incident_fingerprint UNIQUE (source_fingerprint),
    CONSTRAINT ck_id_admin_incident_severity CHECK (
        severity IN ('P0', 'P1', 'P2')),
    CONSTRAINT ck_id_admin_incident_status CHECK (
        status IN ('OPEN', 'PROCESSING', 'CLOSED')),
    CONSTRAINT ck_id_admin_incident_ticket_status CHECK (
        ticket_status IN ('NONE', 'LINKED', 'FAILED'))
);

CREATE TABLE IF NOT EXISTS id_slot_failover_session (
    session_id CHAR(36) NOT NULL,
    scene_id VARCHAR(64) NOT NULL,
    slot_id TINYINT UNSIGNED NOT NULL,
    expected_epoch BIGINT UNSIGNED NOT NULL,
    status VARCHAR(24) NOT NULL,
    db_authorized_end BIGINT UNSIGNED NOT NULL,
    isolation_evidence VARCHAR(512) NULL,
    isolated_frontier BIGINT UNSIGNED NULL,
    operator_safe_end BIGINT UNSIGNED NULL,
    safe_authorized_end BIGINT UNSIGNED NOT NULL,
    promoted_epoch BIGINT UNSIGNED NOT NULL,
    operator VARCHAR(64) NOT NULL,
    reason VARCHAR(512) NOT NULL,
    error_message VARCHAR(1000) NULL,
    created_at_millis BIGINT UNSIGNED NOT NULL,
    updated_at_millis BIGINT UNSIGNED NOT NULL,
    recorded_at DATETIME(3) NOT NULL,
    PRIMARY KEY (session_id),
    KEY idx_id_slot_failover_created (created_at_millis),
    KEY idx_id_slot_failover_scene_slot (scene_id, slot_id, created_at_millis),
    KEY idx_id_slot_failover_scene_status (scene_id, status, created_at_millis),
    CONSTRAINT ck_id_slot_failover_status CHECK (
        status IN ('FROZEN', 'ISOLATED', 'FRONTIER_COLLECTED',
                   'PROMOTING', 'PROMOTED', 'FAILED', 'CANCELED'))
);

-- DB_ONLY 槽恢复编排会话。active_scope 是“同槽只允许一个非终态恢复”
-- 的数据库层唯一占位：非终态写 scene_id:slot_id，终态写 NULL。
-- MySQL 唯一索引允许多个 NULL，因此历史终态可保留，活跃会话不能并发。
CREATE TABLE IF NOT EXISTS id_slot_recovery_session (
    session_id CHAR(36) NOT NULL,
    scene_id VARCHAR(64) NOT NULL,
    slot_id TINYINT UNSIGNED NOT NULL,
    expected_epoch BIGINT UNSIGNED NOT NULL,
    expected_route_version BIGINT UNSIGNED NOT NULL,
    status VARCHAR(24) NOT NULL,
    db_authorized_end BIGINT UNSIGNED NOT NULL,
    new_redis_bucket VARCHAR(256) NOT NULL,
    redis_ready_evidence VARCHAR(512) NULL,
    old_entry_isolation_evidence VARCHAR(512) NULL,
    recovered_route_version BIGINT UNSIGNED NOT NULL,
    operator VARCHAR(64) NOT NULL,
    reason VARCHAR(512) NOT NULL,
    error_message VARCHAR(1000) NULL,
    created_at_millis BIGINT UNSIGNED NOT NULL,
    updated_at_millis BIGINT UNSIGNED NOT NULL,
    active_scope VARCHAR(80) NULL,
    recorded_at DATETIME(3) NOT NULL,
    PRIMARY KEY (session_id),
    UNIQUE KEY uk_id_slot_recovery_active (active_scope),
    KEY idx_id_slot_recovery_created (created_at_millis),
    KEY idx_id_slot_recovery_scene_slot (scene_id, slot_id, created_at_millis),
    KEY idx_id_slot_recovery_scene_status (scene_id, status, created_at_millis),
    CONSTRAINT ck_id_slot_recovery_status CHECK (
        status IN ('CREATED', 'REDIS_READY', 'OLD_ENTRY_ISOLATED',
                   'RECOVERING', 'RECOVERED', 'FAILED', 'CANCELED'))
);

-- 业务 ID 抽样对账报告摘要。
-- 与单槽对账执行记录分开保存，避免把“平台状态对账”和“业务落库抽样”
-- 两种不同语义混在同一张表。
CREATE TABLE IF NOT EXISTS id_business_reconciliation_report (
    report_id CHAR(36) NOT NULL,
    scene_id VARCHAR(64) NOT NULL,
    scene_mode VARCHAR(32) NOT NULL,
    source_name VARCHAR(128) NOT NULL,
    sample_count INT NOT NULL,
    checked_at DATETIME(3) NOT NULL,
    healthy TINYINT(1) NOT NULL,
    critical TINYINT(1) NOT NULL,
    info_count INT NOT NULL,
    warn_count INT NOT NULL,
    critical_count INT NOT NULL,
    issue_count INT NOT NULL,
    recorded_at DATETIME(3) NOT NULL,
    PRIMARY KEY (report_id),
    KEY idx_id_business_reconciliation_scene_time (scene_id, checked_at),
    KEY idx_id_business_reconciliation_time (checked_at)
);

-- 业务抽样对账差异明细。
-- issue_seq 保留报告生成时的顺序，便于复盘时还原样本处理过程。
CREATE TABLE IF NOT EXISTS id_business_reconciliation_issue (
    report_id CHAR(36) NOT NULL,
    issue_seq SMALLINT UNSIGNED NOT NULL,
    code VARCHAR(64) NOT NULL,
    severity VARCHAR(16) NOT NULL,
    message VARCHAR(1000) NOT NULL,
    expected VARCHAR(512) NULL,
    observed VARCHAR(512) NULL,
    PRIMARY KEY (report_id, issue_seq),
    CONSTRAINT fk_id_business_issue_report FOREIGN KEY (report_id)
        REFERENCES id_business_reconciliation_report (report_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_id_business_severity CHECK (
        severity IN ('INFO', 'WARN', 'CRITICAL'))
);

-- 报表异步导出任务。
-- content 只在任务成功后写入；列表 SQL 会显式排除该大字段。MEDIUMTEXT
-- 足够容纳当前 1000 条上限的 CSV，并避免任务列表查询加载完整内容。
CREATE TABLE IF NOT EXISTS id_report_export_task (
    task_id CHAR(36) NOT NULL,
    type VARCHAR(32) NOT NULL,
    scene_id VARCHAR(64) NULL,
    target_report_id CHAR(36) NULL,
    history_limit INT NOT NULL,
    requester_id VARCHAR(64) NOT NULL,
    requester_source VARCHAR(64) NOT NULL,
    reason VARCHAR(512) NOT NULL,
    status VARCHAR(16) NOT NULL,
    row_count INT NOT NULL,
    error_message VARCHAR(1000) NULL,
    created_at_millis BIGINT NOT NULL,
    updated_at_millis BIGINT NOT NULL,
    recorded_at DATETIME(3) NOT NULL,
    content MEDIUMTEXT NULL,
    PRIMARY KEY (task_id),
    KEY idx_id_report_export_created (created_at_millis),
    KEY idx_id_report_export_status_created (status, created_at_millis),
    CONSTRAINT ck_id_report_export_type CHECK (
        type IN ('OBSERVATION', 'BUSINESS_SUMMARY', 'BUSINESS_DETAIL')),
    CONSTRAINT ck_id_report_export_status CHECK (
        status IN ('PENDING', 'RUNNING', 'SUCCESS', 'FAILED'))
);

-- 生产观测报表快照。
-- 只保存汇总指标：趋势页用于定位异常窗口，复盘时仍需读取完整观测报表
-- 或异步导出证据；三个 available 字段用于防止把数据源缺失误读为健康。
CREATE TABLE IF NOT EXISTS id_observation_snapshot (
    snapshot_id CHAR(36) NOT NULL,
    scene_id VARCHAR(64) NULL,
    captured_at_millis BIGINT NOT NULL,
    reconciliation_history_available TINYINT(1) NOT NULL,
    failover_history_available TINYINT(1) NOT NULL,
    recovery_history_available TINYINT(1) NOT NULL,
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
    recorded_at DATETIME(3) NOT NULL,
    PRIMARY KEY (snapshot_id),
    KEY idx_id_observation_snapshot_scene_time
        (scene_id, captured_at_millis),
    KEY idx_id_observation_snapshot_time (captured_at_millis)
);
