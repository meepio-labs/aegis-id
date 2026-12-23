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
