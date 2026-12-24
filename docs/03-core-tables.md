# 核心表与字段清单

- 文档版本：v1.0
- 文档状态：冻结候选，评审通过后生效
- 配套文档：[技术方案](./00-technical-design.md)

本文只列发号平台的核心持久化结构。字段类型按 MySQL 8.0 表述，其他数据库需等价映射。所有 `start`、`end`、`authorized_end` 均表示**槽内 localSeq**，不是完整 ID；`end` 和 `authorized_end` 均为排他边界。

## 1. `id_scene`：场景契约表

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `scene_id` | `VARCHAR(64)` | PK | 场景唯一标识 |
| `mode` | `VARCHAR(32)` | NOT NULL | `UNIQUE_TREND` / `STRICT_CONTIGUOUS` |
| `id_layout_version` | `VARCHAR(32)` | NOT NULL | 默认 `V1_SLOT8_SEQ55` |
| `initial_local_seq` | `BIGINT UNSIGNED` | NOT NULL | 槽内初始序列，通常为 0 或 1 |
| `scene_status` | `VARCHAR(32)` | NOT NULL | `ACTIVE` / `FROZEN` / `CLOSED` |
| `owner_app` | `VARCHAR(64)` | NOT NULL | 场景归属应用 |
| `created_at` | `DATETIME(3)` | NOT NULL | 创建时间 |
| `updated_at` | `DATETIME(3)` | NOT NULL | 更新时间 |

关键规则：

- `mode` 与 `id_layout_version` 创建后不可修改。
- `scene_status` 只能由控制面条件更新。
- 业务防重与补偿方式建议另建接入审批表或配置表，不混入本表核心字段。

## 2. `id_slot_state`：槽状态权威表

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `scene_id` | `VARCHAR(64)` | PK 之一 | 场景 |
| `slot_id` | `TINYINT UNSIGNED` | PK 之一，0～255 | 逻辑槽 |
| `epoch` | `BIGINT UNSIGNED` | NOT NULL | 当前发号代次 |
| `route_version` | `BIGINT UNSIGNED` | NOT NULL | 当前有效路由版本 |
| `authorized_end` | `BIGINT UNSIGNED` | NOT NULL | DB 已授权排他前沿 |
| `runtime_state` | `VARCHAR(32)` | NOT NULL | `NORMAL` / `SUSPECT` / `DB_ONLY` / `FROZEN` |
| `owner` | `VARCHAR(64)` | NOT NULL | 当前合法 owner，用于 fencing |
| `version` | `BIGINT UNSIGNED` | NOT NULL | 乐观锁版本 |
| `updated_at` | `DATETIME(3)` | NOT NULL | 更新时间 |

索引：

- 主键：`(scene_id, slot_id)`
- 建议索引：`(scene_id, runtime_state)`

关键规则：

- `authorized_end` 是权威授权前沿，不能被 Redis 或 JVM 上报值直接覆盖。
- `epoch`、`route_version`、`owner` 只能通过条件更新变更。
- `runtime_state` 决定该槽当前是否允许 authorize、install、allocate 和本地发号。

## 3. `id_range_grant`：大区间授权表

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `range_id` | `CHAR(36)` | PK | 一次 DB 授权的唯一 ID |
| `scene_id` | `VARCHAR(64)` | NOT NULL | 场景 |
| `slot_id` | `TINYINT UNSIGNED` | NOT NULL | 逻辑槽 |
| `epoch` | `BIGINT UNSIGNED` | NOT NULL | 授权所属代次 |
| `start` | `BIGINT UNSIGNED` | NOT NULL | 槽内序列区间起点 |
| `end` | `BIGINT UNSIGNED` | NOT NULL | 槽内序列区间排他终点 |
| `owner` | `VARCHAR(64)` | NOT NULL | 授权发起方 |
| `status` | `VARCHAR(32)` | NOT NULL | `GRANTED` / `INSTALLED` / `CONSUMING` / `CLOSED` / `ABANDONED` / `UNCERTAIN` |
| `request_fingerprint` | `CHAR(64)` | NOT NULL | 幂等请求指纹 |
| `created_at` | `DATETIME(3)` | NOT NULL | 创建时间 |
| `updated_at` | `DATETIME(3)` | NOT NULL | 更新时间 |

索引：

- 主键：`range_id`
- 建议索引：`(scene_id, slot_id, epoch, start)`
- 建议索引：`(scene_id, slot_id, status)`

关键规则：

- `range_id` 全局唯一，用于授权幂等。
- `start` 必须等于授权时该槽的 `authorized_end`。
- `end` 必须大于 `start`，且不能超过布局允许的 `localSeq` 上限。
- `ABANDONED` 是终态，不能回到 `GRANTED`、`INSTALLED` 或 `CONSUMING`。
- 区间不重叠由同槽事务串行推进和条件更新保证，不依赖事后修复。

## 4. `id_route`：槽路由表

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `scene_id` | `VARCHAR(64)` | PK 之一 | 场景 |
| `slot_id` | `TINYINT UNSIGNED` | PK 之一 | 逻辑槽 |
| `route_version` | `BIGINT UNSIGNED` | PK 之一 | 路由版本 |
| `epoch` | `BIGINT UNSIGNED` | NOT NULL | 路由所属代次 |
| `redis_bucket` | `VARCHAR(255)` | NOT NULL | 物理 Redis bucket 标识 |
| `status` | `VARCHAR(32)` | NOT NULL | `ACTIVE` / `DRAINING` / `CLOSED` |
| `published_at` | `DATETIME(3)` | NOT NULL | 发布时间 |

索引：

- 主键：`(scene_id, slot_id, route_version)`
- 建议索引：`(scene_id, slot_id, status)`

关键规则：

- 一个 `(scene_id, slot_id, epoch)` 在同一时刻只能有一个 `ACTIVE` 路由。
- `DRAINING` 只允许消费已确认存量，不允许新领取。
- `CLOSED` 路由不能重新激活，只能通过新 `route_version` 和新 epoch 建立。

## 5. `id_control_operation`：控制面操作审计表

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `operation_id` | `CHAR(36)` | PK | 操作唯一 ID |
| `scene_id` | `VARCHAR(64)` | NOT NULL | 场景 |
| `slot_id` | `TINYINT UNSIGNED` | NULL | 槽，场景级操作可为 NULL |
| `operation_type` | `VARCHAR(64)` | NOT NULL | `SUSPECT` / `FENCE` / `EPOCH_UP` / `DB_ONLY` / `FREEZE` 等 |
| `expected_epoch` | `BIGINT UNSIGNED` | NOT NULL | 操作前期望 epoch |
| `actual_epoch` | `BIGINT UNSIGNED` | NOT NULL | 实际生效 epoch |
| `operator` | `VARCHAR(64)` | NOT NULL | 人或系统 |
| `result` | `VARCHAR(32)` | NOT NULL | `SUCCESS` / `FAILED` / `ABORTED` |
| `detail` | `JSON` | NULL | 影响范围、证据、拒绝原因等 |
| `created_at` | `DATETIME(3)` | NOT NULL | 创建时间 |

索引：

- 主键：`operation_id`
- 建议索引：`(scene_id, slot_id, created_at)`
- 建议索引：`(operation_type, result, created_at)`

关键规则：

- 所有 epoch、路由、DB_ONLY、冻结和废弃操作必须落审计。
- `expected_epoch` 与 `actual_epoch` 用于证明条件更新是否成功。
- `detail` 不得包含业务敏感明文，只保存审计必要字段。

## 6. `id_alloc_observation`：小批领取观测表

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `alloc_id` | `CHAR(36)` | PK | 一次 Redis→JVM 小批领取 ID |
| `scene_id` | `VARCHAR(64)` | NOT NULL | 场景 |
| `slot_id` | `TINYINT UNSIGNED` | NOT NULL | 逻辑槽 |
| `epoch` | `BIGINT UNSIGNED` | NOT NULL | 所属代次 |
| `range_id` | `CHAR(36)` | NOT NULL | 所属大区间 |
| `start` | `BIGINT UNSIGNED` | NOT NULL | 小批起点 |
| `end` | `BIGINT UNSIGNED` | NOT NULL | 小批排他终点 |
| `consumer` | `VARCHAR(64)` | NOT NULL | JVM 实例或服务标识 |
| `request_fingerprint` | `CHAR(64)` | NOT NULL | 幂等请求指纹 |
| `observed_status` | `VARCHAR(32)` | NOT NULL | `REQUESTED` / `ALLOCATED` / `CONSUMING` / `CLOSED` / `ABANDONED` / `UNCERTAIN` |
| `collected_at` | `DATETIME(3)` | NOT NULL | 采集时间 |

索引：

- 主键：`alloc_id`
- 建议索引：`(scene_id, slot_id, epoch, range_id)`
- 建议索引：`(consumer, collected_at)`

关键规则：

- 该表是观测与对账数据，不是发号正确性权威。
- `collected_at` 必须保留，不能与 DB 权威更新时间混淆。
- JVM 崩溃后的 `ABANDONED` 仅表示整批废弃，不表示剩余量可回收。

## 7. `id_strict_sequence`：严格连号独立序列表

该表只服务 `STRICT_CONTIGUOUS` 场景，不与通用号段表混用。
`current_seq` 表示“下一个待发编号”，`max_seq` 表示布局允许的最大序列值。
该表的更新必须与业务事务同生共死，不允许独立提交。

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `scene_id` | `VARCHAR(64)` | PK | 场景 |
| `current_seq` | `BIGINT UNSIGNED` | NOT NULL | 下一个待发的槽内序列值 |
| `max_seq` | `BIGINT UNSIGNED` | NOT NULL | 该场景允许的最大序列值 |
| `status` | `VARCHAR(32)` | NOT NULL | `ACTIVE` / `CLOSED` |
| `created_at` | `DATETIME(3)` | NOT NULL | 创建时间 |
| `updated_at` | `DATETIME(3)` | NOT NULL | 更新时间 |

关键规则：

- 严格连号场景创建时，本表必须与 `id_scene` 同事务插入一行。
- `current_seq` 只能在业务事务内推进；业务回滚时必须一并回滚。
- `max_seq` 不可回绕；达到上限后停止发号。
- 该表不参与 slot、range、Redis 或 JVM 双缓冲链路。

## 8. 对账执行记录表

对账执行记录分为“执行摘要”和“差异明细”两张表。摘要表支撑管理后台分页
列表；明细表只在查看单次报告时按 `report_id` 读取，避免列表查询拖出大字段。
这两张表是审计观测数据，不是发号权威状态，禁止参与授权、恢复或 epoch
提升决策。

### 8.1 `id_reconciliation_execution`

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `report_id` | `VARCHAR(36)` | PK | 对账报告 ID |
| `scene_id` | `VARCHAR(64)` | NOT NULL | 被对账场景 |
| `slot_id` | `SMALLINT` | NOT NULL | 被对账逻辑槽 |
| `started_at` | `DATETIME(3)` | NOT NULL | 执行开始时间 |
| `finished_at` | `DATETIME(3)` | NOT NULL | 执行结束时间 |
| `duration_millis` | `BIGINT` | NOT NULL | 执行耗时 |
| `execution_status` | `VARCHAR(16)` | NOT NULL | `SUCCESS` / `FAILED` |
| `healthy` | `BOOLEAN` | NOT NULL | 本次报告是否健康 |
| `critical` | `BOOLEAN` | NOT NULL | 是否包含 CRITICAL 差异 |
| `info_count` | `INT` | NOT NULL | INFO 差异数量 |
| `warn_count` | `INT` | NOT NULL | WARN 差异数量 |
| `critical_count` | `INT` | NOT NULL | CRITICAL 差异数量 |
| `issue_count` | `INT` | NOT NULL | 差异总数 |
| `error_message` | `VARCHAR(1000)` | NULL | 执行失败原因 |

索引：

- 主键：`report_id`
- 查询索引：`(scene_id, slot_id, started_at)`

### 8.2 `id_reconciliation_issue`

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `report_id` | `VARCHAR(36)` | PK + FK | 所属报告 |
| `issue_seq` | `SMALLINT` | PK | 报告内差异顺序，从 0 开始 |
| `code` | `VARCHAR(64)` | NOT NULL | 稳定差异码 |
| `severity` | `VARCHAR(16)` | NOT NULL | `INFO` / `WARN` / `CRITICAL` |
| `message` | `VARCHAR(1000)` | NOT NULL | 人类可读说明 |
| `expected` | `VARCHAR(512)` | NULL | DB / 协议推导的期望值 |
| `observed` | `VARCHAR(512)` | NULL | Redis / 观测数据的实际值 |

索引与约束：

- 主键：`(report_id, issue_seq)`
- 外键：`report_id -> id_reconciliation_execution(report_id)`，`ON DELETE CASCADE`

关键规则：

- 摘要与差异必须同事务写入；重复记录同一 `report_id` 时先整体覆盖，再插入
  最新结果。
- `issue_count` 是快照值，不能在读取时用明细行数重新推导替代审计结论。
- `healthy / critical` 只描述本次观测，不证明故障窗口内没有重复。

### 8.3 `id_business_reconciliation_report`

业务 ID 抽样对账报告摘要，用于保存业务落库样本与平台观测的解释结果。

| 字段 | 类型 | 约束 / 说明 |
| --- | --- | --- |
| `report_id` | `VARCHAR(36)` / `CHAR(36)` | PK，报告 ID |
| `scene_id` | `VARCHAR(64)` | 被对账场景 |
| `scene_mode` | `VARCHAR(32)` | `UNIQUE_TREND` / `STRICT_CONTIGUOUS` |
| `source_name` | `VARCHAR(128)` | 业务样本来源名称 |
| `sample_count` | `INT` | 实际校验样本数 |
| `checked_at` | `TIMESTAMP(3)` / `DATETIME(3)` | 报告生成时间 |
| `healthy` | `BOOLEAN` / `TINYINT(1)` | 无 WARN / CRITICAL |
| `critical` | `BOOLEAN` / `TINYINT(1)` | 是否存在 CRITICAL |
| `info_count` | `INT` | INFO 差异数 |
| `warn_count` | `INT` | WARN 差异数 |
| `critical_count` | `INT` | CRITICAL 差异数 |
| `issue_count` | `INT` | 差异总数快照 |
| `recorded_at` | `TIMESTAMP(3)` / `DATETIME(3)` | 报告落库时间 |

索引：

- `(scene_id, checked_at)`
- `(checked_at)`

### 8.4 `id_business_reconciliation_issue`

业务抽样对账差异明细。

| 字段 | 类型 | 约束 / 说明 |
| --- | --- | --- |
| `report_id` | `VARCHAR(36)` / `CHAR(36)` | 外键到业务报告摘要 |
| `issue_seq` | `SMALLINT` | 同一报告内顺序，从 0 开始 |
| `code` | `VARCHAR(64)` | 稳定错误码 |
| `severity` | `VARCHAR(16)` | `INFO / WARN / CRITICAL` |
| `message` | `VARCHAR(1000)` | 差异说明 |
| `expected` | `VARCHAR(512)` | 期望值，可空 |
| `observed` | `VARCHAR(512)` | 观测值，可空 |

约束：

- 主键：`(report_id, issue_seq)`
- 外键：`report_id -> id_business_reconciliation_report(report_id)`，
  `ON DELETE CASCADE`
- CHECK：`severity IN ('INFO', 'WARN', 'CRITICAL')`

关键规则：

- 摘要与差异明细必须同事务写入；同一 `report_id` 重放时整体覆盖。
- 该表是事后审计观测，不是发号权威状态，不能用于回收号码或推导边界。
- 业务报告不复用 `id_reconciliation_execution`，避免混淆平台状态对账与业务
  落库抽样两种语义。

### 8.5 `id_report_export_task`

报表异步导出任务表。它保存的是“谁在什么时候、为什么、导出了哪个范围的
报表”，以及成功后的 CSV 快照。该表是审计证据，不是发号权威状态，禁止参与
授权、恢复、epoch 提升或号码回收决策。

| 字段 | 类型 | 约束 / 说明 |
| --- | --- | --- |
| `task_id` | `VARCHAR(36)` / `CHAR(36)` | PK，导出任务 ID |
| `type` | `VARCHAR(32)` | `OBSERVATION` / `BUSINESS_SUMMARY` / `BUSINESS_DETAIL` |
| `scene_id` | `VARCHAR(64)` | 可选场景过滤；NULL 表示不过滤场景 |
| `target_report_id` | `VARCHAR(36)` / `CHAR(36)` | `BUSINESS_DETAIL` 的目标报告；其他类型必须为空 |
| `history_limit` | `INT` | 历史 / 聚合条数上限，1～1000 |
| `requester_id` | `VARCHAR(64)` | 服务端认证主体 ID，不来自请求体 |
| `requester_source` | `VARCHAR(64)` | 主体来源，例如 TOKEN / EXTERNAL |
| `reason` | `VARCHAR(512)` | 导出原因，必填，用于事后解释 |
| `status` | `VARCHAR(16)` | `PENDING / RUNNING / SUCCESS / FAILED` |
| `row_count` | `INT` | 成功导出的数据行数；失败时保留提交时的 0 |
| `error_message` | `VARCHAR(1000)` | 失败原因；成功任务为 NULL |
| `created_at_millis` | `BIGINT` | 任务创建时间 |
| `updated_at_millis` | `BIGINT` | 状态最后推进时间 |
| `recorded_at` | `TIMESTAMP(3)` / `DATETIME(3)` | DB 记录写入时间 |
| `content` | `CLOB` / `MEDIUMTEXT` | 成功任务的 UTF-8 CSV；失败或未完成任务为 NULL |

索引：

- 主键：`task_id`
- 查询索引：`(created_at_millis)`
- 留存清理索引：`(status, created_at_millis)`

关键规则：

- 任务先以 `PENDING` 持久化，再投递后台执行器；不能先执行再补记录。
- `PENDING -> RUNNING -> SUCCESS` 和 `PENDING / RUNNING -> FAILED` 必须用条件
  UPDATE（CAS）推进，防止旧线程覆盖新状态。
- 列表查询必须排除 `content` 大字段；只有查询成功任务详情或下载时才读取。
- 只有 `SUCCESS` 任务允许下载内容；`FAILED` 任务不能返回半成品 CSV。
- 留存清理只删除超过保留期的 `SUCCESS / FAILED` 终态任务，不清理
  `PENDING / RUNNING`，避免把状态不确定的任务删成不可解释。
- 无 MyBatis 基础设施时可退回内存实现；容量满时拒绝新任务，不允许淘汰历史
  证据。

### 8.6 `id_observation_snapshot`

生产观测报表快照表。观测调度器把一次 `ObservationReport` 的汇总结果转换为
不可变快照，用于趋势查询和异常窗口定位。该表是审计观测层，不是发号权威
状态，禁止参与授权、拆段、恢复、epoch 提升或号码回收决策。

| 字段 | 类型 | 约束 / 说明 |
| --- | --- | --- |
| `snapshot_id` | `CHAR(36)` / `VARCHAR(36)` | PK，服务端生成的快照 ID |
| `scene_id` | `VARCHAR(64)` | 场景；NULL 表示平台全量快照 |
| `captured_at_millis` | `BIGINT` | 报表生成时间，趋势窗口使用该字段 |
| `reconciliation_history_available` | `BOOLEAN` / `TINYINT(1)` | 对账历史是否可用 |
| `failover_history_available` | `BOOLEAN` / `TINYINT(1)` | 故障切换历史是否可用 |
| `recovery_history_available` | `BOOLEAN` / `TINYINT(1)` | 恢复会话历史是否可用 |
| `confirmed_duplicate_count` | `INT` | 已确认重复数量 |
| `duplicate_risk_count` | `INT` | 疑似重复风险数量 |
| `skip_session_count` | `INT` | 永久跳号会话数量 |
| `estimated_skipped_id_count` | `BIGINT` | 永久跳号数量估算，上界观测值 |
| `stalled_slot_count` | `INT` | 停滞槽数量 |
| `active_recovery_count` | `INT` | 执行中的 DB_ONLY 恢复数量 |
| `recovered_recovery_count` | `INT` | 已成功恢复数量 |
| `max_recovery_latency_millis` | `BIGINT` | 最大恢复耗时 |
| `capacity_warning_count` | `INT` | 容量 WARNING 槽数量 |
| `capacity_critical_count` | `INT` | 容量 CRITICAL 槽数量 |
| `recorded_at` | `DATETIME(3)` / `TIMESTAMP(3)` | 快照落库时间 |

索引：

- 主键：`snapshot_id`
- 查询索引：`(scene_id, captured_at_millis)`
- 查询索引：`(captured_at_millis)`

关键规则：

- 只保存汇总指标，不保存完整差异明细；复盘应读取完整报表或导出证据。
- 三个 `history_available` 字段必须保留。趋势聚合中任一快照证据缺失时，
  `dataComplete=false`，不能把空点或低风险值解释为健康。
- `snapshot_id` 幂等写入；重复写入同一 ID 必须返回已有结果或明确冲突，不能
  覆盖为第二份历史。
- 内存实现容量满时拒绝新快照，不淘汰历史；生产建议使用 MyBatis 持久化。
- 快照不作为安全前沿、跳号回收或告警自动恢复依据。

## 9. Redis 核心结构

Redis 不属于 DB 表，但与核心表强相关，单独列出。

### 9.1 槽状态 Hash

Key：

```text
id:seq:{scene-slot}:state
```

字段：

| 字段 | 说明 |
| --- | --- |
| `scene` | 场景 |
| `slot` | 逻辑槽 |
| `epoch` | 当前代次 |
| `route_version` | 当前路由版本 |
| `range_id` | 当前安装的大区间 |
| `authorized_start` | 当前授权起点 |
| `authorized_end` | 当前授权排他终点 |
| `cursor` | 下一个小批起点 |
| `status` | bucket 状态 |
| `updated_at` | 更新时间 |

### 9.2 小批领取结果 Hash

Key：

```text
id:seq:{scene-slot}:alloc:<alloc_id>
```

字段：

| 字段 | 说明 |
| --- | --- |
| `alloc_id` | 小批领取 ID |
| `request_fingerprint` | 请求指纹 |
| `epoch` | 所属代次 |
| `range_id` | 所属大区间 |
| `start` | 小批起点 |
| `end` | 小批排他终点 |
| `status` | 领取状态 |
| `created_at` | 创建时间 |

关键规则：

- 状态 Key 与 alloc Key 必须使用同一槽级 hash tag，保证 Lua 原子访问。
- 禁止使用整个 scene 共享 hash tag。
- Redis cursor 与 alloc 结果是有效代次内执行态，可能因异步复制回退，不能作为跨故障权威。

## 10. 最小核心表集合

最小实现必须包含：

1. `id_scene`
2. `id_slot_state`
3. `id_range_grant`
4. `id_route`
5. `id_control_operation`

`id_alloc_observation` 可在第一版以日志或旁路表实现，但对账和事故解释要求上线前具备。

严格连号模式使用第 7 节的独立表和事务绑定契约，不参与上述通用号段表。

对账执行记录表属于审计观测层，不进入最小正确性表集合；启用 DB 持久化报告时
必须随业务 DDL 一并创建。
