# 分布式号段发号平台技术方案

- 文档版本：v1.0
- 文档状态：冻结候选，评审通过后生效
- 方案名称：基于 Leaf-segment 号段思想的自研扩展方案
- 通用模式决策：A，接受异步 Redis 故障检测前的重复窗口
- 配套细则：
  - [模式与 ID 契约](./01-mode-and-id-contract.md)
  - [状态机与故障 Runbook](./02-state-machine-and-failure-runbook.md)

## 1. 背景与问题

现有常见做法是业务直接访问 Redis，使用 `INCR`、`INCRBY` 或简单 Lua 领号段。该方式实现简单、延迟低，但在平台化场景下存在以下问题：

- 单 Key 热点：同一个场景的所有请求集中到一个 Redis Key 和一个 Cluster slot。
- 故障语义不完整：Redis 主从异步复制切换时，新主可能回退到旧游标，检测前可能重复发放。
- DB 兜底不可控：Redis 异常后若各实例直接抢 DB，容易把 DB 打成新瓶颈。
- 扩容不安全：动态新增 Key 并从 DB 领任意全局区间，容易出现覆盖、重复安装和旧实例晚发现路由的问题。
- 缺少平台契约：没有明确唯一性、跳号、排序、重复补偿和应急边界。

本方案的目标不是证明“绝对不重复”，而是建立一个可解释、可审计、可冻结、可恢复的高吞吐发号平台。

## 2. 结论摘要

平台采用以下主线：

```text
固定逻辑槽
→ DB 低频幂等授权
→ Redis 在授权边界内原子拆段
→ JVM current/next 双缓冲本地发号
→ 控制面负责路由、epoch、fencing 和对账
```

核心决策：

- 通用模式采用 `UNIQUE_TREND`，接受永久跳号和异步 Redis 故障检测前的重复窗口。
- 严格连号采用独立的 `STRICT_CONTIGUOUS` 链路，不复用通用模式的预占和废弃逻辑。
- 模式和 ID 布局在场景创建时冻结，不做热切换。
- DB 是授权前沿、epoch 和路由的权威；Redis 是有效代次内的拆段执行态；JVM 是本地执行态。
- `range_id` 与 `alloc_id` 分层幂等，分别覆盖 DB 授权和 Redis 小批领取。
- 不用平均 QPS 计算安全偏移；无法确认的区间一律废弃或冻结。

## 3. 范围

### 3.1 平台内

- 场景与模式管理
- ID 编码与号段授权
- Redis 拆段与 JVM 本地消费
- 路由、epoch、fencing 和槽迁移
- DB_ONLY 受控降级
- 对账、审计、告警和应急操作

### 3.2 平台外

- 业务表唯一索引和重复补偿
- 严格连号业务的事务定义
- 业务侧 ID 展示、脱敏和跨系统传输改造
- 公司级账号、网络、DB 和 Redis 基础设施运维

## 4. 需求

### 4.1 功能需求

| 需求 | 说明 |
|---|---|
| 场景管理 | 创建、冻结、关闭场景；登记模式和 ID 布局 |
| 发号 | SDK 本地发号；必要时批量发号 |
| 服务形态 | 当前提供 LOCAL SDK 内嵌模式；REMOTE 独立服务模式仅做边界预留 |
| 槽路由 | 逻辑槽到 Redis bucket 的映射与版本发布 |
| 授权 | DB 低频发放大区间并持久化前沿 |
| 拆段 | Redis 在授权边界内原子拆小批 |
| 幂等恢复 | range_id / alloc_id 超时与重启恢复 |
| 故障处置 | SUSPECT、FROZEN、DB_ONLY、epoch 提升 |
| 对账 | DB、Redis、JVM 与业务落库的对账 |
| 审计 | 授权、安装、领取、切换、废弃和重复事件 |

### 4.2 非功能需求

- 正常逐号发号不访问 Redis 和 DB。
- DB 只承担低频授权和异常裁决。
- Redis 只承担小批领取，不承担全局权威。
- 所有控制面变更必须有条件更新和审计。
- 故障时最坏结果优先表现为跳号、冻结或拒绝，而不是静默重号。
- 关键操作可观测、可回放、可解释。

## 5. 总体架构

![总体架构](./assets/id-platform-architecture.svg)

### 5.1 分层

| 层 | 组件 | 职责 |
|---|---|---|
| 业务应用层 | 业务服务 | 通过 SDK 或 API 获取 ID；负责业务防重和补偿 |
| 平台接入层 | ID SDK、API 网关、槽路由客户端 | 本地缓冲、鉴权、配额、模式校验、路由缓存 |
| 数据平面 | Redis 槽 Bucket、DB 授权权威、审计库 | 拆段、授权、状态与事件存储 |
| 控制平面 | 管理后台、路由与 fencing、对账处置 | 场景管理、代次切换、槽迁移、冻结与恢复 |
| 可观测层 | 指标、日志、Trace、审计、告警 | 监控、定位、对账和值班响应 |

### 5.2 服务形态与注册中心边界

Aegis ID 区分两种服务形态：

| 形态 | 状态 | 说明 |
|---|---|---|
| `LOCAL` | 已实现 | SDK 内嵌在业务应用中，本地双缓冲发号，多业务实例自然水平扩展 |
| `REMOTE` | 最小实现 | 已提供独立 HTTP / gRPC 数据面，适合多语言和统一治理 |

注册中心只属于 `REMOTE` 服务发现的外围能力，不参与 ID 唯一性协议：

```text
LOCAL：
业务应用 + 内嵌 SDK → Redis / DB

REMOTE：
业务应用 → 注册中心 → aegis-id-server → 内嵌 SDK → Redis / DB
```

因此：

- 注册中心不提供 epoch、route_version、owner 或授权边界；
- 注册中心不可用不能触发 DB_ONLY、epoch 提升或路由切换；
- `LOCAL` 模式下已进入 JVM 双缓冲的号段不因注册中心故障停止；
- 自研注册中心适配未来放在 `aegis-id-registry-api` 和独立 adapter 模块，不进入 core；
- `aegis-id-grpc` 是独立可选模块，不改变 DB / Redis / JVM 的唯一性协议；
- 具体边界见[服务形态与注册中心适配设计](./06-service-form-and-registry-adaptation.md)。

### 5.3 正常路径

```mermaid
sequenceDiagram
    autonumber
    participant B as 业务线程
    participant S as ID SDK
    participant R as Redis槽Bucket
    participant D as DB授权权威

    B->>S: nextId()
    S->>S: 本地 current/next 发号
    Note over S: 70%~80% 水位触发后台预领
    S->>R: allocate(alloc_id, epoch, range_id, batch)
    R-->>S: [start,end)
    S->>S: 安装 next buffer
    R-->>D: 授权耗尽时申请新大区间
    D-->>R: GRANTED range
    R->>R: 条件安装新 range
```

正常逐号路径只发生在 JVM 内。Redis 只在小批领取和授权耗尽时参与，DB 只在低频授权和控制面裁决时参与。

## 6. 模式与 SLA

### 6.1 模式

| 模式 | 适用场景 | 承诺 | 不承诺 |
|---|---|---|---|
| `UNIQUE_TREND` | 高吞吐主键、订单号、流水号 | 有效代次且分配状态未回退时区间不重叠；槽内趋势递增 | 全局严格递增；零跳号；异步切换检测前绝对不重复 |
| `STRICT_CONTIGUOUS` | 票据、凭证等低 TPS 连续编号 | 按独立事务契约提供连续性 | 不自动降级到 Redis 或普通号段 |

`UNIQUE_TREND` 的 A 方案口径：

> 在授权不重叠且分配状态未回退的有效代次内，平台保证区间不重叠。异步 Redis 主从切换导致的状态回退，可能在故障被发现和隔离前产生重复领取；平台通过冻结、fencing、新代次和业务唯一约束检测并控制影响，不承诺该窗口内绝对不重复。

业务接入必须具备以下之一：

- ID 最终落库：完整 ID 唯一索引，并定义冲突处理。
- ID 不落库或立即对外暴露：业务幂等键和重复补偿方案。

无力处理重复 ID 的资金、凭证、不可撤回外部编号不得接入 `UNIQUE_TREND`。

### 6.2 模式冻结

场景创建时必须确定并持久化：

- `scene_id`
- `mode`
- `id_layout_version`
- `scene_status`
- `initial_local_seq`
- 业务防重和补偿方式

`mode` 与 `id_layout_version` 不提供热修改。确需变更时创建新场景或新号码空间，由业务迁移；旧场景只读、停发或关闭，不复用旧号码空间。

## 7. ID 设计

### 7.1 默认布局 V1

| 位段 | 内容 | 取值 |
|---|---|---|
| bit 63 | 符号位 | 固定为 0 |
| bit 55～62 | `slotId`，8 bit | 0～255 |
| bit 0～54 | `localSeq`，55 bit | 0～`2^55-1` |

```java
id = ((long) slotId << 55) | localSeq;
```

`slotId=0～255` 全部合法；`slotId=128` 只设置 bit 62，不影响符号位。生成前仍必须分别校验槽位和序列边界。

如果使用 128 槽和 56 位序列，必须登记为另一布局：

```java
// 7 bit slotId（0～127）+ 56 bit localSeq
id = ((long) slotId << 56) | localSeq;
```

两种布局不得解释同一场景的历史 ID，也不得在线切换。

### 7.2 区间语义

- 本文所有 `[start,end)` 均指槽内 `localSeq` 区间，`end` 为排他边界。
- `initial_local_seq` 在场景创建时显式确定并冻结；业务若把 0 当哨兵，应从 1 开始。
- DB 不分配跨槽共享的 `max_id`；槽间唯一性来自槽位编码。
- 每槽从同一起点推进本身不能保证槽间唯一，必须依赖 ID 编码或另一套已评审的子空间隔离协议。

### 7.3 epoch 与 ID 的关系

V1 中 `epoch` 只用于授权、路由和 fencing，不参与 ID 编码。提升 epoch 不会让旧 `localSeq` 重新可用。

`localSeq` 达到 `2^55-1` 后禁止回绕。耗尽前必须分级告警，并通过新布局、新号码空间、新槽位代次或新场景迁移。仅执行 `epoch++` 并重置 `localSeq` 属于非法操作。

### 7.4 传输

Java 服务内部可使用正 `long`。涉及 JavaScript、JSON 数字、报表或无法可靠处理 64 位整数的系统时，完整 ID 使用十进制字符串传输，不得先转 IEEE 754 双精度数。

## 8. 固定逻辑槽与路由

### 8.1 逻辑槽

- 默认固定 256 个逻辑槽。
- 逻辑槽是号码空间和授权边界，不等于 Redis Cluster slot。
- 物理扩容不改变 ID 编码。
- 某一代次内，一个逻辑槽只有一个可接受新拆段请求的有效 bucket。

### 8.2 Redis Key

禁止使用整个场景共同的 `{scene}` hash tag，否则所有逻辑槽仍落在同一 Redis Cluster slot。

推荐使用槽级命名：

```text
id:seq:{scene-slot}:state
id:seq:{scene-slot}:alloc:<alloc_id>
```

槽级 hash tag 只把该槽的状态和 alloc 结果放在同一 Cluster slot，保证 Lua 原子性；不同槽仍可散列到不同节点。

### 8.3 槽迁移

迁移只封新增，不抢存量：

1. 冻结旧 owner 的新授权和新安装。
2. 对旧 Redis allocate 入口实施 fencing，不依赖客户端及时刷新。
3. DB 原子提升 epoch 与 route_version。
4. 新 bucket 从 DB 已授权前沿之后安装新授权。
5. 验证旧 epoch、旧 owner、旧 route 和旧连接均被拒绝。
6. 任一步失败则保持 SUSPECT 或 FROZEN，不能半切换后双写。

旧 JVM 已合法取得的小批按切换记录决定继续 DRAIN 或立即废弃，只允许一种策略生效。

## 9. 核心协议

### 9.1 authorize：DB 大区间授权

发起方先生成并持久化 `range_id` 及请求指纹。DB 事务完成以下等价操作：

1. 按 `range_id` 查询现有授权。
2. 命中则校验请求指纹，返回原结果。
3. 未命中则条件锁定当前槽，校验运行状态、epoch、owner 和布局。
4. 令 `start=authorized_end`、`end=start+size`，检查位数和溢出。
5. 条件推进 `authorized_end=end`。
6. 插入 `GRANTED` 授权记录并提交。

约束：

- `range_id` 唯一。
- 同槽授权串行推进，授权区间不得重叠。
- 条件更新影响行数不是 1 时中止，不允许盲写。
- 超时后使用原 `range_id` 查询或重试，不得换 ID 再领一段。

### 9.2 install：Redis 安装授权

首次安装必须校验：

- scene、slot、号码空间、mode、epoch、route_version、owner；
- range_id 对应 DB 授权为 `GRANTED`；
- bucket 为空，或已有同 range 的完全一致安装结果；
- `start` 等于控制面指定的 `expected_install_start`；
- `end` 不超过当前授权前沿。

耗尽替换还必须校验：

- 当前 bucket 的 epoch/range_id 等于请求声明的旧值；
- `cursor == old_end`；
- 新授权 `start == old_end`；
- 新 range 尚未安装、关闭或废弃；
- 新旧授权属于同一 scene、slot 和号码空间。

禁止只判断 `remaining<=0` 后覆盖安装。

### 9.3 allocate：Redis 拆小批

请求携带 `alloc_id`、scene、slot、epoch、route_version、range_id、批次大小和请求指纹。

```text
若 alloc_id 已有结果：
    指纹一致 → 原样返回首次 [start,end)
    指纹不一致 → IDEMPOTENCY_CONFLICT

若 alloc_id 不存在：
    校验运行状态、bucket 身份、epoch、路由和 range
    available = authorized_end - cursor
    available == 0 → EXHAUSTED
    take = min(request_batch, available)
    start = cursor；end = start + take
    原子保存 alloc_id、指纹、[start,end) 并令 cursor=end
    返回 [start,end)
```

要求：

- `alloc_id` 由 JVM 在请求前生成并持久化，Redis 不生成调用方事后无法得知的新请求 ID。
- cursor 推进与 alloc 结果记录同成同败。
- Lua 不得用浮点数直接处理超过 `2^53` 的边界。
- 超时后使用原 `alloc_id` 查询或重试。
- JVM 崩溃后即使找回区间，只要消费位置不可证明，就整批废弃，不得从原 start 重发。

Redis 客户端执行层统一通过 `RedisScriptExecutor` SPI 接入：

- `aegis-id-redis` 内置短连接 Socket + RESP 执行器，适合最小集成和低频验证；
- `aegis-id-redis-jedis / aegis-id-redis-lettuce / aegis-id-redis-redisson`
  提供常见客户端适配器，支持 SINGLE / CLUSTER / SENTINEL 拓扑、连接池和
  宿主已有连接复用；
- 所有适配器必须原样执行 `RedisScripts` 常量，保持 keys 顺序，不将 64 位边界
  转换为 double；
- 适配器只负责连接与传输，不改变 DB 授权权威和 Redis Lua 原子语义；
- 代理、统一 Redis 网关和公司统一 Redis SDK 仍由宿主提供自定义执行器；
- Cluster 和 Sentinel 只是传输拓扑支持，不改变异步复制可能回退的故障边界。

### 9.4 consume：JVM 本地消费

- 每槽维护 current/next 双缓冲。
- current 使用到 70%～80% 时后台预领 next。
- 同槽同一时刻只允许一个 refill。
- 业务线程只做本地原子推进。
- 不从 DB 现领，不临时扩展授权边界。
- 所有槽不可用才返回失败；单个槽异常只影响该槽路由的策略由场景配置决定。

## 10. 数据模型

### 10.1 DB 表

#### `id_scene`

| 字段 | 说明 |
|---|---|
| `scene_id` | 场景唯一标识 |
| `mode` | `UNIQUE_TREND` / `STRICT_CONTIGUOUS` |
| `id_layout_version` | 默认 `V1_SLOT8_SEQ55` |
| `initial_local_seq` | 槽内初始序列 |
| `scene_status` | ACTIVE / FROZEN / CLOSED |
| `owner_app` | 授权应用 |
| `created_at` / `updated_at` | 时间 |

#### `id_slot_state`

| 字段 | 说明 |
|---|---|
| `scene_id` | 场景 |
| `slot_id` | 逻辑槽 |
| `epoch` | 当前发号代次 |
| `route_version` | 当前有效路由版本 |
| `authorized_end` | DB 已授权排他前沿 |
| `runtime_state` | NORMAL / SUSPECT / DB_ONLY / FROZEN |
| `owner` | 当前合法 owner |
| `version` | 乐观锁版本 |
| `updated_at` | 更新时间 |

主键：`(scene_id, slot_id)`。

#### `id_range_grant`

| 字段 | 说明 |
|---|---|
| `range_id` | 授权唯一 ID |
| `scene_id` / `slot_id` | 归属 |
| `epoch` | 代次 |
| `start` / `end` | 槽内序列区间 |
| `owner` | 发起方 |
| `status` | GRANTED / INSTALLED / CONSUMING / CLOSED / ABANDONED / UNCERTAIN |
| `request_fingerprint` | 幂等指纹 |
| `created_at` / `updated_at` | 时间 |

唯一约束：`range_id`。防重叠由同槽事务串行化和条件更新保证，不依赖事后修复。

#### `id_route`

| 字段 | 说明 |
|---|---|
| `scene_id` / `slot_id` | 槽 |
| `route_version` | 路由版本 |
| `epoch` | 代次 |
| `redis_bucket` | 物理 bucket |
| `status` | ACTIVE / DRAINING / CLOSED |
| `published_at` | 发布时间 |

#### `id_control_operation`

| 字段 | 说明 |
|---|---|
| `operation_id` | 操作 ID |
| `scene_id` / `slot_id` | 影响范围 |
| `expected_epoch` / `actual_epoch` | 条件校验 |
| `operation_type` | SUSPECT / FENCE / EPOCH_UP / DB_ONLY / FREEZE 等 |
| `operator` | 人或系统 |
| `result` / `detail` | 结果与审计 |
| `created_at` | 时间 |

#### `id_alloc_observation`

观测表，不作为正确性权威：

| 字段 | 说明 |
|---|---|
| `alloc_id` | 小批领取 ID |
| `scene_id` / `slot_id` / `epoch` / `range_id` | 身份 |
| `start` / `end` | 区间 |
| `consumer` | JVM 实例 |
| `observed_status` | REQUESTED / ALLOCATED / CONSUMING / CLOSED / ABANDONED / UNCERTAIN |
| `collected_at` | 采集时间 |

#### `id_reconciliation_execution` / `id_reconciliation_issue`

对账执行摘要与结构化差异明细。摘要表保存报告状态、耗时、健康结果和各级别
数量；明细表保存 code、severity、期望值和观测值。两者必须同事务写入，服务
重启后供管理后台查询与审计。它们是观测数据，不能参与恢复决策。

### 10.2 Redis 结构

以槽为单位：

```text
id:seq:{scene-slot}:state
```

字段：

```text
scene
slot
epoch
route_version
range_id
authorized_start
authorized_end
cursor
status
updated_at
```

领取结果：

```text
id:seq:{scene-slot}:alloc:<alloc_id>
```

字段：

```text
alloc_id
request_fingerprint
epoch
range_id
start
end
status
created_at
```

状态 Key 与 alloc Key 使用同一槽级 hash tag，保证 Lua 可原子访问。

## 11. 状态机

### 11.1 槽运行状态

| 状态 | authorize | install/allocate | JVM 已确认小批 |
|---|---|---|---|
| `NORMAL` | 当前 epoch 可执行 | 可执行 | 可消费 |
| `SUSPECT` | 禁止 | 禁止 | 默认可继续，可配置全停 |
| `DB_ONLY` | 仅受控服务 | 旧 Redis 禁止 | 新小批可消费 |
| `FROZEN` | 禁止 | 禁止 | 禁止返回新 ID |

```mermaid
stateDiagram-v2
    [*] --> NORMAL
    NORMAL --> SUSPECT: 异常或人工冻结补段
    NORMAL --> FROZEN: 人工全停
    SUSPECT --> NORMAL: 原状态可证明且幂等恢复
    SUSPECT --> DB_ONLY: fencing 后切换
    SUSPECT --> NORMAL: fencing 后新 bucket
    SUSPECT --> FROZEN: 无法隔离旧入口
    DB_ONLY --> NORMAL: Redis 恢复并新代次
    FROZEN --> DB_ONLY: 人工审计后恢复
    FROZEN --> NORMAL: 人工审计后恢复
```

### 11.2 大区间状态

```text
REQUESTED → GRANTED → INSTALLED → CONSUMING → CLOSED
                 │          │           │
                 └──────────┴───────────┴──> ABANDONED
任何无法证明的状态 → UNCERTAIN → 已证明原状态或 ABANDONED
```

`ABANDONED` 为终态，不能重新发放。

### 11.3 小批状态

```text
REQUESTED → ALLOCATED → CONSUMING → CLOSED
    │           │           │
    └───────────┴───────────┴──> ABANDONED
任何无法解释的结果 → UNCERTAIN → SUSPECT
```

## 12. 故障处理

### 12.1 原则

- 先幂等恢复，再考虑切换。
- 无法证明状态则冻结，不猜偏移。
- DB 权威前沿之前的尾部可永久废弃。
- 旧入口必须真实关闭，DB epoch 更新本身不等于 fencing。
- 检测前重复属于 A 方案已接受窗口，必须登记和补偿。
- 严格模式不可用时直接拒绝，不降级。

### 12.2 处置矩阵

| 故障 | 处置 |
|---|---|
| DB 提交但响应丢失 | 用原 range_id 查询；未命中可同 ID 重试 |
| Redis 写成功但响应丢失 | 用原 alloc_id 查询；未命中且状态一致可同 ID 重试 |
| Redis 主从回退 | SUSPECT、冻结补段、隔离旧入口、提升 epoch、登记重复 |
| 无法隔离旧主或旧连接 | FROZEN，不开放新代次 |
| 旧主或旧 JVM 复活 | STALE_EPOCH / STALE_ROUTE 拒绝 |
| Redis 持续不可用 | 统一进入受控 DB_ONLY，业务实例不直接抢 DB |
| DB 不可用 | 只消费已授权存量；禁止新授权和 DB_ONLY |
| JVM 崩溃 | 未使用本地批废弃；不回收、不重发 |
| 槽迁移中途宕机 | 保持 SUSPECT/FROZEN，不允许双写 |
| sequence 接近上限 | 分级告警、限制授权、停发并迁移 |
| 严格连号链路不可用 | 直接失败并告警 |

### 12.3 DB_ONLY

DB_ONLY 是受控降级，不是所有 JVM 直接抢同一行。要求：

- 受控发号服务统一领段；
- 每个 DB 小批有独立 alloc_id、唯一约束和事务内推进；
- 限流、连接池和锁等待阈值明确；
- 达到容量阈值限流或停发；
- Redis 恢复时重新 fencing 并提升代次。

## 13. 容量与性能

### 13.1 参数

| 参数 | 含义 | 建议 |
|---|---|---|
| `dbRangeSize` | DB 一次授权大小 | 覆盖较长时间消耗，例如百万级，按场景压测确定 |
| `localBatchSize` | Redis 拆给 JVM 的小批大小 | 几百到几千，按延迟与浪费预算调优 |
| `refillThreshold` | 触发后台预领水位 | 70%～80% |
| `refillTimeout` | 单次补段超时 | 明确小于业务可容忍等待 |
| `dbOnlyRate` | DB_ONLY 每槽限流 | 按 DB 容量压测确定 |
| `sequenceWarnThreshold` | 序列耗尽告警阈值 | 提前多级设置 |

### 13.2 压力模型

```text
DB 授权频率 ≈ 目标 TPS × 授权周期 / dbRangeSize
Redis 领段频率 ≈ 目标 TPS / localBatchSize
JVM 逐号成本 = 本地原子操作 + 少量路由与监控开销
```

容量验收必须覆盖：

- 单场景、多场景、多槽分布；
- 热点槽集中流量；
- 全量实例同时补段；
- DB 授权延迟抖动；
- Redis 主从切换；
- DB_ONLY 限流；
- sequence 接近上限。

### 13.3 不承诺

- 不承诺固定 TPS 上限，需按实际硬件和业务模型压测。
- 不承诺零跳号。
- 不承诺跨槽全局递增。
- 不承诺异步 Redis 检测前零重复。

## 14. 安全与权限

- 场景级授权：应用只能访问登记的 scene。
- Owner 凭证：授权、安装、切换必须携带 owner 和代次。
- 管理权限：创建、冻结、epoch 提升、DB_ONLY、废弃区间分离授权。
- 操作审计：所有控制面操作记录 operator、operation_id、期望版本、实际版本和结果。
- SDK 权限：业务实例不直接执行 DB 授权或控制面 SQL。
- Redis 权限：业务实例通过平台 SDK 或代理访问，不暴露管理命令。

## 15. 可观测性

### 15.1 指标

- 每槽 epoch、route_version、runtime_state；
- DB `authorized_end`、观测 cursor、剩余授权量；
- JVM current/next 剩余量、refill 次数、单飞等待；
- range/alloc 幂等命中、冲突、恢复延迟；
- STALE_EPOCH、STALE_ROUTE、安装拒绝、领取失败；
- 跳号量、废弃量、重复落库、重复返回；
- DB_ONLY TPS、锁等待、连接池、持续时间。

### 15.2 日志

每条关键操作必须包含：

```text
scene_id
slot_id
epoch
route_version
range_id
alloc_id
owner
operation_id
result
timestamp
trace_id
```

### 15.3 对账

| 对账 | 内容 |
|---|---|
| DB vs Redis | 授权、安装、身份、边界、路由 |
| Redis vs JVM | cursor、alloc 结果、本地消费与废弃 |
| 平台 vs 业务 | 重复落库、越界 ID、错误槽编码 |
| 事件 vs 状态 | 切换、冻结、恢复、操作审计 |

## 16. 测试与验收

### 16.1 单元测试

- ID 位宽与边界；
- 区间计算与溢出；
- 幂等指纹；
- 状态机非法迁移；
- Lua 大整数边界；
- route/epoch 校验。

### 16.2 集成测试

- DB 授权事务；
- Redis 首次安装与耗尽替换；
- alloc_id 原子性；
- JVM 双缓冲与单飞；
- 路由发布与槽迁移；
- DB_ONLY 进入与退出。

### 16.3 故障注入

| 场景 | 通过标准 |
|---|---|
| DB 提交后丢响应 | 同 range_id 不二次推进 |
| Redis 写成功后丢响应 | 同 alloc_id 不二次拆段 |
| JVM 强杀 | 不从头重发，允许永久跳号 |
| Redis 主从回退 | 允许检测前重复；检测后冻结并新代次 |
| 无法隔离旧入口 | 保持 FROZEN |
| 旧实例复活 | 旧代次操作被拒绝 |
| 全量实例补段 | 无惊群、无授权重叠 |
| DB 不可用 | 不越界授权 |
| Redis→DB_ONLY→Redis | 单一代次、单一路径 |
| 大整数 | 超过 `2^53` 无精度错误 |
| 严格模式故障 | 直接失败，不降级 |

### 16.4 性能验收

- 目标 TPS 下 P99/P999 延迟；
- DB 授权频率与延迟；
- Redis 领段频率与延迟；
- JVM 缓冲耗尽次数；
- DB_ONLY 容量上限；
- 故障恢复时间；
- 对账任务资源消耗。

## 17. 部署与灰度

### 17.1 环境

- 独立发号服务与控制面服务。
- 独立 DB schema 和 Redis 命名空间。
- SDK 随业务应用发布。
- 管理后台独立部署并接入统一权限。

### 17.2 灰度顺序

1. 测试环境完成功能与故障注入。
2. 选择一个低风险、可接受跳号的场景试点。
3. 小流量接入 SDK，观察授权、拆段和幂等指标。
4. 逐步增加实例和流量。
5. 演练 Redis 抖动、DB 抖动和槽迁移。
6. 开放平台自助接入。
7. 严格连号链路单独评审和上线。

### 17.3 回滚

- 业务可通过 SDK 配置切回原发号方式，但新旧 ID 空间不得混写。
- 平台侧优先使用 FROZEN / DB_ONLY / 新 epoch，不回退 cursor。
- 场景下线后保留审计数据，不复用号码空间。

## 18. 风险与应对

| 风险 | 影响 | 应对 |
|---|---|---|
| Redis 异步切换回退 | 检测前可能重复 | A 方案显式纳入 SLA；业务唯一索引；检测、冻结、新代次 |
| 旧入口未隔离 | 新旧路径并存 | fencing 证据、代理/路由拒绝、操作审计 |
| DB 不可用 | 无法扩大授权 | 本地缓冲和已授权 Redis 存量；受控失败 |
| DB_ONLY 过载 | DB 热点 | 限流、容量压测、必要时停发 |
| sequence 耗尽 | 槽停止 | 分级告警、提前迁移、禁止回绕 |
| 模式误用 | 业务重复无法处理 | 接入审核、防重检查、强唯一业务禁止接入 |
| 对账缺失 | 事故难解释 | 全链路事件和三类对账强制上线 |
| 严格连号混用 | 语义破坏 | 独立链路，不共享降级路径 |

## 19. 实施路线

### 阶段一：核心通用模式

- 冻结文档评审。
- DB schema 与授权事务。
- Redis 安装 CAS 与 Lua 拆段。
- SDK current/next 双缓冲。
- range_id / alloc_id 幂等。
- 基础监控与审计。

### 阶段二：控制面与故障能力

- 路由版本与槽迁移。
- epoch/fencing 操作。
- SUSPECT / FROZEN / DB_ONLY。
- 对账与重复事件报表。
- 故障注入平台化。

### 阶段三：严格模式与平台化

- `STRICT_CONTIGUOUS` 独立事务契约。
- 自助接入审核。
- 容量治理与配额。
- 多机房与高可用演练。
- SDK 多语言支持。
- `REMOTE` 独立服务形态中的 gRPC TLS / mTLS 生产加固与自研注册中心适配。

## 20. 决策记录

| 决策 | 结论 | 原因 |
|---|---|---|
| 唯一性 SLA | 选择 A | 保留高吞吐和 Redis 削峰；显式接受检测前窗口 |
| ID 布局 | 8 bit slot + 55 bit seq | 支持固定槽且保持正 long |
| epoch 是否入 ID | V1 不入 | 避免位宽膨胀；服务端 fencing 已足够 |
| 逻辑槽数量 | 默认 256 | 平衡路由容量与位宽 |
| Redis hash tag | 槽级，不用 scene 级 | 避免 Cluster 单 slot 热点 |
| 幂等层级 | range_id + alloc_id | 分别覆盖授权与领取 |
| 偏移策略 | 不使用平均 QPS 偏移 | 无法证明安全上界 |
| 不确定区间 | 废弃或冻结 | 最坏结果是跳号，不是重号 |
| 严格连号 | 独立模式 | 不与高吞吐预占语义混用 |
| 注册中心定位 | 仅服务发现 | 不参与唯一性、epoch、route_version 或授权权威 |
| 服务形态 | 当前 LOCAL，REMOTE 提供 HTTP / gRPC 最小数据面 | 避免 SDK 被中心化服务形态和注册中心耦合 |

## 21. 未决事项

- `STRICT_CONTIGUOUS` 的事务语义和具体实现需单独评审。
- `dbRangeSize`、`localBatchSize`、DB_ONLY 限流需按真实压测确定。
- 多机房部署、跨机房 Redis/DB 拓扑和故障切换策略需单独设计。
- SDK 多语言范围和本地持久化实现需评审性能影响。
- 重复事件与业务补偿的工单流程需与值班体系打通。
- REMOTE 服务 API、自研注册中心协议和实例健康语义需在注册中心框架冻结后单独评审。

## 22. 附录

- [模式与 ID 契约](./01-mode-and-id-contract.md)
- [状态机与故障 Runbook](./02-state-machine-and-failure-runbook.md)
- [服务形态与注册中心适配设计](./06-service-form-and-registry-adaptation.md)
- 架构图源文件：[id-platform-architecture.svg](./assets/id-platform-architecture.svg)
