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

## 8. Redis 核心结构

Redis 不属于 DB 表，但与核心表强相关，单独列出。

### 8.1 槽状态 Hash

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

### 8.2 小批领取结果 Hash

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

## 9. 最小核心表集合

最小实现必须包含：

1. `id_scene`
2. `id_slot_state`
3. `id_range_grant`
4. `id_route`
5. `id_control_operation`

`id_alloc_observation` 可在第一版以日志或旁路表实现，但对账和事故解释要求上线前具备。

严格连号模式使用第 7 节的独立表和事务绑定契约，不参与上述通用号段表。
