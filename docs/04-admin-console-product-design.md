# 发号平台管理后台产品设计方案

- 文档版本：v1.0
- 文档状态：冻结候选，评审通过后生效
- 产品定位：分布式号段发号平台的控制台与应急处置工作台
- 配套文档：
  - [技术方案](./00-technical-design.md)
  - [状态机与故障 Runbook](./02-state-machine-and-failure-runbook.md)
  - [核心表与字段清单](./03-core-tables.md)

## 1. 产品定位

管理后台不是普通的配置管理后台，而是发号平台的**状态面板、审计中心和高危操作控制台**。

一句话定义：

> 让平台运营、值班人员和业务方能安全地创建场景、观察发号状态、执行故障 Runbook，并解释每一个 ID 的授权、拆段、消费和异常处理过程。

产品的第一原则是：

> 冻结和停止必须比恢复更容易；所有高危操作必须有证据、审批和审计。

## 2. 用户与核心任务

### 2.1 用户角色

| 角色 | 典型用户 | 核心任务 |
|---|---|---|
| 业务研发 | 接入发号的应用负责人 | 申请场景、查看配额与指标、确认 SLA 和防重责任 |
| 平台运营 | 发号平台负责人 | 审批场景、管理路由、执行容量治理 |
| 值班工程师 | 平台/SRE on-call | 响应告警、冻结异常槽、执行 Runbook |
| 审计人员 | 安全、合规、架构评审 | 查看授权、切换、废弃和重复事件 |
| DBA/SRE | 基础设施负责人 | 观察 DB/Redis 状态，参与切换和恢复 |
| 系统服务账号 | 自动化任务、告警系统 | 自动创建事件、触发只读诊断或预定义安全动作 |

### 2.2 关键用户任务

1. 创建一个不可随意变更模式的发号场景。
2. 查看某个场景、槽位、代次和授权区间的当前状态。
3. 判断异常是单次超时、Redis 回退、路由不一致还是授权冲突。
4. 在故障中快速冻结补段或冻结整个槽。
5. 执行 epoch 提升、DB_ONLY、槽迁移等受控操作。
6. 查询某个 ID、range_id、alloc_id 的来源与影响范围。
7. 对比 DB 授权、Redis 拆段、JVM 消费和业务落库结果。
8. 完成操作审计、事故复盘和合规导出。

## 3. 产品目标与非目标

### 3.1 目标

- 让场景接入从口头约定变成可审批、可留痕的标准化流程。
- 让值班人员在 1 分钟内看清当前权威状态和风险。
- 让“冻结补段”“冻结槽”“进入 DB_ONLY”等动作有清晰入口和防护。
- 让每次操作都有 operator、operation_id、期望版本、实际版本和结果。
- 让重复、跳号、废弃和停滞可查询、可导出、可解释。
- 让高危操作默认不可用，只有满足前置条件才开放。

### 3.2 非目标

- 不提供直接修改 DB 字段或 Redis cursor 的功能。
- 不提供模式热切换或 ID 布局热切换。
- 不把自动恢复作为默认能力。
- 不承担业务系统的重复补偿工单。
- 不在管理后台内实现严格连号业务事务。
- 不替代统一登录、统一权限、监控和告警系统。

## 4. 设计原则

1. **状态优先于操作**
   - 每个操作入口前必须先展示权威状态、路由状态和风险提示。
2. **冻结优先于恢复**
   - 冻结操作路径最短；恢复必须经过校验、审批和确认。
3. **不可变契约显式化**
   - 模式、ID 布局、初始序列创建后不可修改，界面必须明确标记。
4. **高危操作证据化**
   - epoch、route_version、owner、操作原因、审批人必须留痕。
5. **禁止盲写**
   - 所有状态变更走后端条件更新，不允许后台直接编辑字段。
6. **失败要可解释**
   - 操作失败时展示具体冲突，例如 `STALE_EPOCH`、`IDEMPOTENCY_CONFLICT`。
7. **影响范围可见**
   - 操作前显示受影响的 scene、slot、实例和预估跳号量。

## 5. 信息架构

```text
管理后台
├─ 工作台
│  ├─ 总览看板
│  ├─ 告警与事件
│  └─ 值班视图
├─ 场景管理
│  ├─ 场景列表
│  ├─ 创建场景
│  └─ 场景详情
│     ├─ 概览
│     ├─ 槽位
│     ├─ 授权区间
│     ├─ 路由
│     ├─ 指标
│     └─ 审计
├─ 槽位与路由
│  ├─ 槽位列表
│  ├─ 槽位详情
│  ├─ 路由版本
│  └─ 槽迁移
├─ 事件与应急
│  ├─ 事件列表
│  ├─ 事件详情
│  ├─ Runbook 执行
│  └─ 重复与跳号事件
├─ 对账中心
│  ├─ DB vs Redis
│  ├─ Redis vs JVM
│  ├─ 平台 vs 业务落库
│  └─ 对账任务
├─ 审计中心
│  ├─ 操作审计
│  ├─ 授权记录
│  ├─ 领取记录
│  └─ 导出
└─ 系统管理
   ├─ 用户与角色
   ├─ 审批流
   ├─ 配额与容量
   └─ 系统配置
```

## 6. 全局页面框架

### 6.1 顶部栏

| 区域 | 内容 |
|---|---|
| 环境标识 | 测试 / 预发 / 生产，颜色明显区分 |
| 全局搜索 | scene、slot、ID、range_id、alloc_id、operation_id |
| 告警入口 | P0/P1 告警数量，点击进入事件中心 |
| 用户信息 | 当前用户、角色、审批待办 |

### 6.2 左侧导航

按信息架构固定展示，权限不足的菜单不显示。

### 6.3 全局状态提示

当存在以下情况时，顶部展示不可关闭的警告条：

- 任一生产场景存在 `FROZEN`
- 任一槽位处于 `SUSPECT` 超过阈值
- 检测到重复返回或重复落库
- DB_ONLY 持续时间超过配额
- sequence 使用率超过高危阈值

## 7. 核心页面设计

## 7.1 工作台

### 7.1.1 页面目标

让值班人员打开后台后立即回答：

1. 现在有没有事故？
2. 影响哪个场景和槽？
3. 当前权威状态是什么？
4. 我应该先冻结、观察还是升级？

### 7.1.2 看板卡片

| 卡片 | 内容 | 异常规则 |
|---|---|---|
| 场景健康 | ACTIVE / FROZEN / CLOSED 数量 | 生产 FROZEN > 0 标红 |
| 槽状态 | NORMAL / SUSPECT / DB_ONLY / FROZEN 数量 | SUSPECT 或 DB_ONLY 超时标橙 |
| 授权水位 | 各槽 sequence 使用率、剩余量 | 超过 85% 告警，95% 严重 |
| 补段健康 | refill 成功率、延迟、单飞等待 | P99 超阈值标橙 |
| 幂等健康 | range/alloc 幂等命中率、冲突数 | 冲突 > 0 标红 |
| 重复事件 | 检测前重复、重复落库、补偿状态 | 新增 P0 事件标红 |
| 跳号与废弃 | 授权浪费量、崩溃废弃量、切换废弃量 | 突增标橙 |
| DB/Redis | 授权延迟、Redis 领取延迟、连接状态 | 超阈值标橙 |

### 7.1.3 值班视图

默认展示：

- 当前 P0/P1 事件
- 推荐执行的第一个安全动作
- 每个事件的影响范围
- 对应 Runbook 链接
- 最近一次操作结果

## 7.2 场景管理

### 7.2.1 场景列表

| 字段 | 说明 |
|---|---|
| scene_id | 场景标识 |
| mode | `UNIQUE_TREND` / `STRICT_CONTIGUOUS` |
| id_layout_version | ID 布局版本 |
| scene_status | ACTIVE / FROZEN / CLOSED |
| owner_app | 归属应用 |
| QPS | 最近发号速率 |
| 槽状态汇总 | 各 runtime_state 数量 |
| sequence 使用率 | 最高槽位使用率 |
| 重复事件 | 近 24 小时数量 |
| 更新时间 | 最近状态变更 |

筛选条件：

- scene_id / owner_app
- mode
- scene_status
- runtime_state
- sequence 使用率区间
- 是否存在重复事件

### 7.2.2 创建场景向导

#### 步骤一：基础信息

| 字段 | 规则 |
|---|---|
| scene_id | 全局唯一，创建后不可修改 |
| owner_app | 必须选择已登记应用 |
| 业务说明 | 必填 |
| 预期 TPS | 必填，用于容量评估 |
| 预期日发号量 | 必填 |
| 联系人 | 必填 |

#### 步骤二：模式选择

展示两种模式的能力与代价：

| 选项 | 承诺 | 代价 |
|---|---|---|
| `UNIQUE_TREND` | 有效代次内区间不重叠，槽内趋势递增 | 允许跳号；异步 Redis 检测前可能重复 |
| `STRICT_CONTIGUOUS` | 独立严格连续链路 | 低 TPS；权威不可用时拒绝 |

界面必须显示：

> 模式创建后不可修改。若未来需要更换语义，请创建新场景并迁移业务。

#### 步骤三：ID 布局

默认展示 `V1_SLOT8_SEQ55`：

```text
1 bit 符号位固定 0
8 bit slotId，0～255
55 bit localSeq，0～2^55-1
```

可配置项：

| 字段 | 规则 |
|---|---|
| initial_local_seq | 创建后不可修改 |
| 传输格式 | Java long / 字符串 |
| 是否允许 JS Number | 默认禁止，超过 2^53 必须字符串 |

#### 步骤四：防重责任

`UNIQUE_TREND` 必须二选一：

1. ID 最终落库，并登记完整 ID 唯一索引。
2. ID 不落库或立即对外暴露，登记业务幂等键和补偿方案。

未通过防重检查时，不允许提交。

#### 步骤五：确认与冻结

展示不可变契约摘要，并要求用户勾选：

- 我已理解允许永久跳号。
- 我已理解异步 Redis 故障检测前存在重复窗口。
- 我已确认业务具备唯一索引或补偿方案。
- 我确认模式和 ID 布局创建后不可修改。

提交后进入审批流。

### 7.2.3 场景详情

#### 概览 Tab

展示：

- 契约信息：mode、layout、initial_local_seq、创建人、审批人
- 当前健康：QPS、错误率、P99 延迟
- 槽状态分布
- sequence 使用率
- 最近事件
- 最近控制面操作

#### 槽位 Tab

列出该场景所有槽：

| 字段 | 说明 |
|---|---|
| slot_id | 逻辑槽 |
| epoch | 当前代次 |
| route_version | 当前路由版本 |
| runtime_state | NORMAL / SUSPECT / DB_ONLY / FROZEN |
| authorized_end | DB 权威授权前沿 |
| observed_cursor | Redis 观测游标 |
| jvm_buffer | 观测到的本地剩余量 |
| sequence 使用率 | localSeq / 2^55 |
| 最近异常 | 最近告警或事件 |

#### 授权区间 Tab

| 字段 | 说明 |
|---|---|
| range_id | 授权 ID |
| epoch | 所属代次 |
| start / end | 槽内序列区间 |
| status | GRANTED / INSTALLED / CONSUMING / CLOSED / ABANDONED / UNCERTAIN |
| owner | 授权发起方 |
| created_at | 创建时间 |

#### 路由 Tab

展示路由版本历史：

| 字段 | 说明 |
|---|---|
| route_version | 路由版本 |
| epoch | 所属代次 |
| redis_bucket | 物理 bucket |
| status | ACTIVE / DRAINING / CLOSED |
| published_at | 发布时间 |
| operator | 发布人 |

#### 指标 Tab

展示：

- 发号 QPS
- 本地缓冲剩余量
- refill 延迟与失败率
- DB 授权频率
- Redis 领取频率
- 跳号与废弃量
- 幂等命中率与冲突数

#### 审计 Tab

展示该场景全部控制面操作，可跳转操作详情。

## 7.3 槽位详情

### 7.3.1 状态区

必须优先展示：

| 字段 | 来源 |
|---|---|
| scene_id / slot_id | 权威 |
| runtime_state | DB |
| epoch | DB |
| route_version | DB |
| owner | DB |
| authorized_end | DB |
| Redis epoch | Redis 观测 |
| Redis range_id | Redis 观测 |
| Redis cursor | Redis 观测 |
| JVM current/next | JVM 观测 |
| 采集时间 | 各观测来源 |

状态区必须区分：

```text
DB 权威值
Redis 观测值
JVM 观测值
```

不得把三者合并成一个“当前值”。

### 7.3.2 状态与操作矩阵

| 当前状态 | 可执行操作 |
|---|---|
| `NORMAL` | 查看详情、刷新观测、进入 SUSPECT、冻结补段、发起槽迁移、关闭场景审批 |
| `SUSPECT` | 查看证据、恢复原状态（需校验）、冻结槽、提升 epoch、进入 DB_ONLY |
| `DB_ONLY` | 查看限流和容量、冻结槽、准备 Redis 恢复、退出 DB_ONLY 审批 |
| `FROZEN` | 查看审计、导出证据、发起人工恢复审批 |

不可用操作必须展示不可用原因，例如：

```text
无法提升 epoch：旧 Redis allocate 入口尚未确认关闭。
无法退出 DB_ONLY：新 bucket 未完成安装验证。
无法恢复 NORMAL：存在未处理的重复事件。
```

## 7.4 事件与应急中心

### 7.4.1 事件列表

| 字段 | 说明 |
|---|---|
| incident_id | 事件 ID |
| severity | P0 / P1 / P2 |
| 类型 | Redis 回退、授权冲突、补段超时、DB 不可用、sequence 高水位等 |
| 影响范围 | scene / slot / 实例 / 调用方 |
| 状态 | OPEN / PROCESSING / MITIGATED / CLOSED |
| 检测时间 | 事件发现时间 |
| 响应人 | 当前处理人 |
| 推荐动作 | 冻结补段、冻结槽、进入 DB_ONLY、升级 |

### 7.4.2 事件详情

包含四块：

1. **影响摘要**
   - scene、slot、epoch、route_version
   - 涉及实例
   - 可能重复或跳号区间

2. **证据链**
   - DB 权威状态快照
   - Redis 观测快照
   - JVM 观测快照
   - 相关 range_id / alloc_id
   - 告警与日志链接

3. **时间线**
   - 检测
   - 冻结
   - fencing
   - epoch 提升
   - 恢复
   - 关闭

4. **Runbook 执行**
   - 展示当前建议步骤
   - 每一步展示前置条件
   - 已执行步骤自动关联 operation_id

### 7.4.3 重复与跳号事件

重复事件字段：

| 字段 | 说明 |
|---|---|
| duplicate_id | 重复事件 ID |
| id | 完整重复 ID |
| scene / slot / epoch | 来源身份 |
| range_id / alloc_id | 授权与领取链路 |
| first_returned_at | 首次返回时间 |
| duplicate_returned_at | 重复返回时间 |
| business_result | 唯一索引拒绝 / 已对外暴露 / 补偿中 |
| status | OPEN / COMPENSATED / IGNORED |

跳号事件字段：

| 字段 | 说明 |
|---|---|
| gap_id | 跳号事件 ID |
| scene / slot / epoch | 来源身份 |
| start / end | 废弃区间 |
| reason | 崩溃 / 切换 / 迁移 / 授权超时 |
| count | 废弃数量 |
| operator | 操作人或系统 |

### 7.4.4 当前已实现的事件 API

当前工程先落地“最小事件中心 API”，不是完整页面。已实现能力：

- 定时对账发现 CRITICAL 时自动创建 P0 事件；
- 使用来源指纹 `SHA-256(RECONCILIATION|sceneId|slotId|checkedAtMillis)`
  保证同一份报告重放幂等；
- 按稳定错误码推荐 `MANUAL_REVIEW`、`PROMOTE_DB_ONLY` 或
  `RESUME_SLOT` 审批类型；
- 事件存储支持内存实现与 MyBatis 持久化实现，可通过 `AdminIncidentStore`
  SPI 替换；
- 事件来源分为 `RECONCILIATION` 与 `OBSERVATION_ALERT`，列表支持
  `sourceType` 过滤，便于值班人员区分对账 P0 事件和观测阈值事件；
- 外部工单通过 `AdminIncidentTicketPublisher` SPI 尽力联动；
- 提供事件列表、详情、值班接手和关闭 API；
- 接手与关闭写操作审计，操作人来自服务端认证主体。

当前 API：

```text
GET  /api/incidents
GET  /api/incidents/{eventId}
POST /api/incidents/{eventId}/acknowledge
POST /api/incidents/{eventId}/close
```

事件状态当前只暴露：

```text
OPEN → PROCESSING → CLOSED
```

设计中的 `MITIGATED` 暂不暴露，避免把“槽已冻结”和“业务影响已消除”混为
一个状态。接手只表示值班开始处理，关闭只表示事件证据链归档；两者都不执行
槽恢复、epoch 提升或 DB_ONLY 切换。

推荐动作只展示，不自动创建、审批或执行恢复单。页面后续可以把推荐动作
跳转到已有审批表单，但必须要求值班人员重新读取实时权威状态并提交原因。

工单联动是 best-effort：事件创建先落库，工单发布失败时记录 `FAILED` 和错误
原因；同一事件重放可以补发，事件 `CLOSED` 后不再补发。该协议保证 P0 证据
不因外部工单系统抖动而丢失。

## 7.5 槽迁移

### 7.5.1 迁移向导

#### 步骤一：选择范围

- scene
- slot
- 目标 Redis bucket
- 预计切换时间

#### 步骤二：前置检查

系统自动检查：

| 检查项 | 通过标准 |
|---|---|
| 槽状态 | `NORMAL` 或 `SUSPECT`，不允许 `FROZEN` 直接迁移 |
| 旧 owner | 已确认 |
| 旧路由 | 无进行中的其他迁移 |
| DB 权威 | epoch / authorized_end 可读取 |
| 新 bucket | 空 bucket 或指定新 bucket |
| 容量 | 目标节点容量充足 |
| 告警 | 无未处理的 P0 冲突 |

#### 步骤三：选择存量策略

二选一：

| 策略 | 含义 | 代价 |
|---|---|---|
| DRAIN | 旧 JVM 已确认小批继续消费 | 影响时间较长 |
| ABANDON | 旧小批立即废弃 | 跳号增加，但切换更快 |

#### 步骤四：确认 fencing

必须展示：

- 旧 Redis allocate 入口关闭方式
- 旧连接拒绝验证方式
- 新 route_version
- 新 epoch
- 回滚策略

#### 步骤五：执行与验证

展示每一步实时状态：

1. 冻结旧授权和安装
2. 关闭旧 allocate 入口
3. 验证旧连接拒绝
4. DB 提升 epoch 和 route_version
5. 新 bucket 安装授权
6. 发布新路由
7. 验证旧 epoch 请求返回 `STALE_EPOCH`
8. 验证新路径可领取

任一步失败，迁移停留在安全状态，不允许自动回退 cursor。

## 7.6 对账中心

### 7.6.1 对账任务列表

| 字段 | 说明 |
|---|---|
| task_id | 对账任务 ID |
| 类型 | DB vs Redis / Redis vs JVM / 平台 vs 业务 |
| 范围 | scene / slot / 时间窗口 |
| 状态 | RUNNING / SUCCESS / FAILED |
| 开始时间 / 结束时间 | 执行时间 |
| 差异数量 | 冲突条数 |

### 7.6.2 对账结果

差异类型：

| 类型 | 示例 |
|---|---|
| 授权差异 | DB 有 GRANTED，Redis 未安装 |
| 身份差异 | Redis epoch/range 与 DB 不一致 |
| 边界差异 | Redis cursor 超过 authorized_end |
| 领取差异 | alloc 结果与 cursor 不一致 |
| 消费差异 | JVM 状态无法解释 |
| 业务差异 | 重复落库、越界 ID、错误槽编码 |

每条差异展示：

- scene / slot / epoch
- range_id / alloc_id
- DB 值
* Redis 值
- JVM 值
- 业务值
- 差异说明
- 建议处置

### 7.6.3 平台 vs 业务抽样对账

平台不直接连接业务库，宿主应用需要提供 `BusinessIdSampleReader` SPI：
按稳定顺序从业务库或旁路只读数据源读取有限样本。管理端调用
`POST /api/business-reconciliations`，传入 scene、抽样数量和操作原因；
平台校验样本是否能被场景、槽、授权边界、range 授权和 alloc 观测解释。
报告生成后写入业务抽样报告历史，控制台提供触发、历史列表和详情查询。

当前实现边界：

- 手动对账和业务抽样对账保持只读，发现 CRITICAL 不自动提升 epoch；
- 实时报告直接返回给调用方，操作审计记录触发者与结果；
- 业务报告摘要与差异明细独立持久化，不复用单槽对账执行历史表；
- 历史报告仅用于复盘，不代表槽位当前实时状态。

### 7.6.4 定时对账 CRITICAL 自动冻结

定时对账链路与手动对账 API 分离。`SegmentReconciler` 本身仍只读；
`ReconciliationJob` 生成报告后，会把报告广播给所有监听器。应用启用管理模块
且 `aegis.id.admin.auto-freeze.enabled=true`（默认 true）时，自动冻结监听器
执行以下安全闭环：

```text
定时对账发现 CRITICAL
→ 读取 DB 权威槽状态
→ 已 FROZEN：跳过
→ 未 FROZEN：写 SUBMITTED 审计
→ freezeSlot 停止新的授权和补段
→ 写 SUCCESS / FAILED 审计
→ 通知 / 指标继续暴露结果
```

产品语义：

- CRITICAL 表示怀疑 Redis 回退、区间重叠或幂等协议被破坏；
- 冻结是止血动作，不要求人工审批，目标是缩短重复风险窗口；
- 恢复 NORMAL 和提升 DB_ONLY 仍必须人工审批，自动化不扩大到恢复动作；
- 对账执行失败不自动冻结，避免把基础设施抖动放大为停发；
- 手动 `POST /api/reconciliations` 和业务抽样对账不触发自动冻结；
- 槽已冻结时跳过，避免重复递增 version；
- `SUBMITTED` 审计失败不阻断冻结，但异常继续向外抛出，保证审计故障可见；
- 审计 operator 固定为 `aegis-id-reconciler`，principalSource 为 `SYSTEM_AUTO`，
  与人类管理员操作区分。

配置项：

```yaml
aegis:
  id:
    admin:
      enabled: true
      auto-freeze:
        enabled: true
```

### 7.6.5 观测趋势与告警工作台

观测调度器把生产报表的汇总结果固化为快照，控制台基于快照查询趋势，
而不是每次用当前历史重新计算过去。这样值班页面刷新成本稳定，复盘时也能
看到“当时看到的指标”。

执行流程：

```text
周期生成 ObservationReport
→ 转换为 ObservationSnapshot
→ 幂等持久化快照
→ 评估重复 / 停滞 / 容量 / 恢复耗时阈值
→ 创建或复用事件
→ 记录告警评估审计
```

趋势 API：

```text
GET /api/observation/trend
```

查询条件：

| 条件 | 说明 |
|---|---|
| `sceneId` | 可选；空表示平台全量 |
| `fromMillis` / `toMillis` | 左闭右开窗口；默认最近 24 小时 |
| `bucketMillis` | 聚合桶宽度，默认 5 分钟 |
| `limit` | 快照读取上限，范围 1～10000 |

每个桶输出桶内最后一条快照和风险峰值。`latest` 用于观察当前水平，峰值用于
发现瞬时异常，避免异常被后续恢复掩盖。

界面必须显式展示 `dataComplete`：

- `true`：窗口内所有快照的三类历史证据可用；
- `false`：至少一个快照证据源缺失，趋势只能做不完整判断；
- 空窗口返回空点，不伪造全零指标。

告警评估 API：

```text
POST /api/observation/alerts/evaluate
```

必填 `reason`，可选 `sceneId` 与 `limit`。该动作只读评估并创建或复用事件，
不冻结槽、不提升 epoch、不进入 DB_ONLY，也不创建恢复审批单。

告警分级：

| 场景 | 级别 |
|---|---|
| 已确认重复 | P0 |
| 疑似重复风险 | P1 |
| 槽位停滞 | P1 |
| 容量 CRITICAL / 超容量 | P1 |
| 容量 WARNING | P2 |
| DB_ONLY 恢复超时 | P2 |
| 数据源缺失（可配置） | P2 |

产品要求：

- NORMAL 容量不产生事件，避免健康槽噪音；
- 同一规则在去重窗口内复用事件；
- 事件中心通过 `sourceType=OBSERVATION_ALERT` 过来源；
- 告警是影响控制手段，不能宣称消除异步 Redis 故障窗口；
- 值班处理入口仍使用事件中心，不另建告警状态机。

### 7.6.6 观测趋势图与告警外发

控制台的观测趋势页已经从表格升级为六张内联 SVG 趋势图，并保留明细表
作为辅助视图：

| 图表 | 用途 |
|---|---|
| 重复风险 | 观察已确认重复与疑似重复风险的变化 |
| 疑似重复风险 | 定位 Redis 回退或 alloc 不一致的异常窗口 |
| 槽位停滞 | 观察快照断流和告警数量 |
| 恢复延迟 | 观察 DB_ONLY 恢复耗时和失败数 |
| 容量风险 | 观察 WARNING / CRITICAL 槽位数量 |
| 快照吞吐 | 观察观测链路自身的采集是否稳定 |

页面继续显式展示 `dataComplete=false` 的证据缺失警告。该警告表示趋势证据
不完整，不能把空点或低风险值解释为健康。图表只使用内联 SVG 和原生
JavaScript，不引入外部前端资源。

告警外发 API：

```text
POST /api/observation/alerts/{eventId}/notify?reason=...
```

执行流程：

```text
管理员选择已落库事件
→ 提交 reason 并请求外发
→ 写 OBSERVATION_ALERT_NOTIFY 的 SUBMITTED 审计
→ 按通道级别阈值筛选通道
→ 逐个发送 Webhook
→ 记录每个通道 SUCCESS / FAILED、耗时和错误信息
→ 全部成功写 SUCCESS 审计；任一失败写 FAILED 审计
```

产品边界：

- 通知只针对事件中心里已经存在的事件，不能凭空创建告警；
- 通知不推进事件状态，也不触发冻结、epoch 提升或恢复；
- 单个通道失败不阻断其他通道，操作结果必须展示逐通道明细；
- 通知是手动值班动作，当前不随告警评估自动广播；
- 事件不存在返回 404；事件中心或通知配置不可用返回 503；
- VIEWER 和 AUDITOR 无权外发；ONCALL、OPERATOR 和 ADMIN 可执行。

通道配置：

```yaml
aegis:
  id:
    admin:
      alert-notification:
        enabled: true
        connect-timeout-millis: 3000
        read-timeout-millis: 5000
        channels:
          - id: im-p0
            url: https://im.example.com/webhook
            secret-header: X-Aegis-Webhook-Token
            secret-value: ${WEBHOOK_TOKEN}
            enabled: true
            minimum-severity: P0
          - id: oncall-all
            url: https://hook.example.com/aegis
            enabled: true
            minimum-severity: P2
```

`minimum-severity` 表示“至少要收到的事件级别”。P0 最严重，因此 P0 通道
只接收 P0；P2 通道接收 P0 / P1 / P2。默认 Webhook 客户端基于 JDK
`HttpURLConnection`，2xx 视为成功；宿主可以用自定义
`ObservationWebhookClient` Bean 对接企业 IM 网关或统一通知平台。

## 7.7 审计中心

### 7.7.1 操作审计列表

| 字段 | 说明 |
|---|---|
| operation_id | 操作 ID |
| operation_type | 操作类型 |
| scene / slot | 影响范围 |
| expected_epoch | 操作前期望 epoch |
| actual_epoch | 实际 epoch |
| operator | 操作人 |
| approver | 审批人 |
| result | SUCCESS / FAILED / ABORTED |
| reason | 操作原因 |
| created_at | 操作时间 |

### 7.7.2 操作详情

包含：

1. 操作请求快照
2. 权威状态快照
3. 前置检查结果
4. 条件更新结果
5. 影响范围
6. 后续验证结果
7. 关联事件与工单
8. 不可变审计日志

### 7.7.3 导出

当前有两条导出链路：

1. **审计导出**：同步 CSV 响应，用于规模可控的操作审计筛选；
2. **生产 / 业务报表导出**：异步任务，用于生产观测报表、业务报告摘要和
   业务报告差异明细。

审计导出支持按以下维度导出：

- scene
- slot
- operation_type
- operator
- status
- 时间窗口

单次审计导出默认最多 1000 条，上限 10000 条。当前实现为同步 CSV 响应，不
落盘、不创建后台任务；审计规模超过上限时应按时间窗口分批导出。

当前 API：

```text
POST /api/audits/exports
X-Aegis-Admin-Token: <token>
Content-Type: application/json
```

```json
{
  "sceneId": "order",
  "slotId": 3,
  "operationType": "FREEZE_SLOT",
  "operator": "operator-001",
  "status": "SUCCESS",
  "fromTimestampMillis": 1760000000000,
  "toTimestampMillis": 1760086400000,
  "limit": 1000,
  "reason": "incident review"
}
```

响应为 UTF-8 CSV，固定列顺序为：

```text
operationId,operationType,sceneId,slotId,operator,principalSource,status,timestampMillis,reason,message
```

执行流程：

1. 认证并校验 `AUDIT_EXPORT` 权限；
2. 校验 `reason`、`limit` 和时间窗口；
3. 写入 `AUDIT_EXPORT / SUBMITTED` 审计；
4. 读取最近审计并按条件过滤；
5. 生成 CSV；
6. 写入 `AUDIT_EXPORT / SUCCESS`，message 只记录导出行数；
7. 返回 CSV 和附件响应头。

权限说明：`AUDIT_EXPORT` 与 `AUDIT_READ` 分离。默认内置角色中，
`ADMIN` 和 `AUDITOR` 可以导出，`VIEWER` 不能导出；`ONCALL` / `OPERATOR`
当前也未默认授予导出权限，如需放开应由公司 RBAC 显式授权。

审计持久化说明：宿主提供 MyBatis `SqlSessionTemplate` 和事务管理器时，
控制面自动使用 `MyBatisAdminAuditRecorder`。同一 `operationId` 的
`SUBMITTED / SUCCESS / FAILED` 快照全部追加到 `id_admin_audit_record`，
主键为 `(operation_id, record_seq)`；审计列表与详情只返回每个操作的最新
快照。没有 MyBatis 基础设施时退回内存实现，仅用于本地开发。

生产 / 业务报表异步导出已实现。请求必须携带类型、导出范围、历史条数和
`reason`：

| 类型 | 语义 | 必填范围 |
| --- | --- | --- |
| `OBSERVATION` | 生产观测报表 | `sceneId` 可选，`historyLimit` |
| `BUSINESS_SUMMARY` | 业务抽样报告摘要列表 | `sceneId` 可选，`historyLimit` |
| `BUSINESS_DETAIL` | 单个业务报告差异明细 | `targetReportId` |

任务状态机：

```text
PENDING → RUNNING → SUCCESS
PENDING / RUNNING → FAILED
```

执行流程：

1. 认证并校验 `REPORT_EXPORT_SUBMIT` 权限；
2. 校验类型、范围和 `historyLimit`（1～1000）；
3. 写入 `REPORT_EXPORT_SUBMIT / SUBMITTED` 审计；
4. 先持久化 `PENDING` 任务，再投递单线程导出执行器；
5. 执行器以 CAS 推进 `RUNNING`，读取报表数据并生成 UTF-8 CSV；
6. 成功后写入 `SUCCESS / row_count / content`，失败则写入 `FAILED` 与
   `errorMessage`，不返回半成品；
7. 值班或审计人员通过任务列表和详情跟踪状态，只有 `SUCCESS` 任务可下载。

报表导出 API：

```text
POST /api/report-exports
GET  /api/report-exports
GET  /api/report-exports/{taskId}
GET  /api/report-exports/{taskId}/content
```

权限为 `REPORT_EXPORT_SUBMIT / REPORT_EXPORT_READ`。默认 `OPERATOR` 和
`AUDITOR` 可以提交与查询，`VIEWER / ONCALL` 不具备导出权限；`ADMIN` 自动具备。

留存语义：`SUCCESS / FAILED` 终态任务默认保留 90 天，由
`aegis.id.admin.report-export.retention-millis` 控制；清理周期由
`aegis.id.admin.report-export.cleanup-interval-millis` 控制。超过保留期的任务
连同 CSV 内容一起删除，`PENDING / RUNNING` 永远不参与自动清理。

## 8. 高危操作流程

## 8.1 通用流程

```text
选择影响范围
→ 系统展示权威状态与前置检查
→ 填写操作原因与工单号
→ 选择期望状态
→ 权限校验
→ 提交内置审批（如需要）
→ 另一个主体审批通过
→ 发起人携带 approvalId 执行
→ 二次确认
→ 后端条件更新
→ 展示 expected vs actual
→ 自动执行后续验证
→ 写入审计
```

### 8.1.1 操作原因

高危操作必须包含：

| 字段 | 要求 |
|---|---|
| reason | 必填，不少于 20 字 |
| approval_id | 已实现高危动作必填，必须是未消费的 APPROVED 审批单 |
| incident_id | P0/P1 必填 |
| ticket_id | 可选 |
| expected_epoch | 系统读取，不可编辑 |
| expected_route_version | 路由操作必填 |

### 8.1.2 二次确认

根据风险等级使用不同确认方式：

| 风险 | 确认方式 |
|---|---|
| 冻结补段 | 输入 scene_id |
| 冻结槽 | 输入 scene_id + slot_id |
| 创建场景 | 内置审批 + confirmed=true |
| 恢复槽 | 内置审批 + approved=true + 精确 RESUME_SLOT |
| 关闭场景 | 内置审批 + approved=true + 精确 CLOSE_SCENE |
| DB_ONLY | 内置审批 + approved=true + 输入 scene_id + slot_id + entry_isolated + expected_epoch |
| epoch 提升 / 废弃区间 / 槽迁移 | 当前未实现端到端动作，设计口径保留双人审批 |

## 8.2 冻结补段

目的：停止 authorize、install、allocate，但已确认 JVM 小批可继续。

前置条件：

- 当前状态为 `NORMAL` 或 `SUSPECT`
- 能读取 DB 权威状态

执行后：

- runtime_state 变为 `SUSPECT`
- 禁止新授权、安装、Redis 领取
- 已确认小批按配置继续
- 产生 P1 事件

## 8.3 冻结槽

目的：完全停止该槽返回新 ID。

前置条件：

- 存在异常或人工决策
- 已记录操作原因

执行后：

- runtime_state 变为 `FROZEN`
- 禁止 authorize、install、allocate 和 JVM 新发号
- 已发 ID 不受影响
- 产生 P0/P1 事件

## 8.4 提升 epoch

目的：作废旧代次，开启新发号权威。

前置条件：

1. 槽处于 `SUSPECT` 或 `FROZEN`
2. 旧 Redis allocate 入口已关闭并验证
3. 旧 owner 已 fencing
4. DB 权威状态可读
5. 新授权起点确定为 `authorized_end`
6. 相关重复事件已登记

执行：

```text
DB 条件更新 epoch = epoch + 1
→ 更新 owner
→ 更新 route_version（如切 bucket）
→ 写入控制面操作
→ 安装新授权或进入 DB_ONLY
```

失败处理：

- 条件更新影响行数不是 1，则操作中止
- 展示最新 DB 状态
- 不允许重试时覆盖他人结果

## 8.5 进入 DB_ONLY

前置条件：

- Redis 持续不可用或明确决策降级
- 旧 Redis 入口已 fencing
- DB 容量和限流配置可用
- 已预估最大可承受 TPS

执行后展示：

- 当前限流
- DB 延迟
- 锁等待
- 连接池使用率
- 预计可持续时间
- 建议退出条件

## 8.6 废弃区间

适用：

- 授权结果不确定
- 领取结果无法恢复
- 切换后旧尾部不再使用

界面必须显示：

```text
废弃后该区间永久不可发放，业务表现为跳号。
``+

废弃操作不可撤销。

## 9. 权限与审批

## 9.1 权限矩阵

| 能力 | 业务研发 | 平台运营 | 值班工程师 | DBA/SRE | 审计人员 |
|---|---:|---:|---:|---:|---:|
| 创建场景申请 | ✅ | ❌ | ❌ | ❌ | ❌ |
| 审批场景 | ❌ | ✅ | ❌ | ❌ | ❌ |
| 查看自有场景 | ✅ | ✅ | ✅ | ✅ | ✅ |
| 查看全部场景 | ❌ | ✅ | ✅ | ✅ | ✅ |
| 冻结补段 | ❌ | ✅ | ✅ | ❌ | ❌ |
| 冻结槽 | ❌ | ✅ | ✅ | ❌ | ❌ |
| 提升 epoch | ❌ | ✅ | 审批后 | ❌ | ❌ |
| 进入 DB_ONLY | ❌ | ✅ | 审批后 | 建议 | ❌ |
| 槽迁移 | ❌ | ✅ | 审批后 | 建议 | ❌ |
| 废弃区间 | ❌ | ✅ | 审批后 | ❌ | ❌ |
| 导出审计 | ❌ | ✅ | ✅ | ✅ | ✅ |
| 导出生产 / 业务报表 | ❌ | ✅ | ❌ | ❌ | ✅ |
| 查看观测趋势 | ❌ | ✅ | ✅ | ✅ | ✅ |
| 手动评估观测告警 | ❌ | ✅ | ✅ | ❌ | ❌ |
| 手动外发观测告警 | ❌ | ✅ | ✅ | ✅ | ❌ |
| 修改系统配置 | ❌ | ✅ | ❌ | ❌ | ❌ |

## 9.2 审批规则

| 操作 | 是否需要审批 |
|---|---|
| 创建场景 | 需要 |
| 冻结补段 | 不需要，值班可执行 |
| 冻结槽 | 不需要，值班可执行，但需事后登记 |
| CRITICAL 定时对账自动冻结 | 不需要，系统账号自动执行并写审计 |
| 提升 epoch | 需要 |
| 进入 DB_ONLY | 需要 |
| 退出 DB_ONLY | 需要 |
| 槽迁移 | 需要 |
| 废弃 range / alloc | 需要 |
| 关闭场景 | 需要 |
| 修改系统配置 | 需要 |

审批要求：

- 当前工程已内置审批单，状态为 `PENDING / APPROVED / REJECTED / CANCELED / CONSUMED`
- 发起人与审批人必须分离，发起人不能审批自己的申请
- `APPROVED -> CONSUMED` 在底层动作前执行，且只能成功一次
- 消费时操作类型、场景、槽和发起人必须完全匹配
- 底层动作失败后审批单保持 CONSUMED，如需重试必须重新申请
- P0 场景可先执行冻结，再补审批
- 审批记录包含权威状态快照
- 审批通过后状态变化仍以后端条件更新为准

当前内置审批覆盖 `CREATE_SCENE / RESUME_SLOT / CLOSE_SCENE / PROMOTE_DB_ONLY`
四个已实现高危动作。审批 API 为：

```text
POST /api/approvals
POST /api/approvals/{approvalId}/approve
POST /api/approvals/{approvalId}/reject
POST /api/approvals/{approvalId}/cancel
GET  /api/approvals/{approvalId}
GET  /api/approvals
```

审批权限拆分为 `APPROVAL_READ`、`APPROVAL_REQUEST`、`APPROVAL_DECIDE`。
发起人和审批人分离由权限与协议共同保证；不要把“发起审批”与“审批决策”
授予同一单人账号。

### 9.3 当前工程实现边界

控制面 API 已提供 `AdminSecurityManager`、`AdminPrincipal`、`AdminRole` 和
`AdminPermission` 安全底座：

- 默认 TOKEN 模式把静态 Token 映射为一个本地可信主体；
- EXTERNAL 模式要求宿主提供公司 SSO / RBAC 适配，缺失时启动失败；
- 所有端点按能力权限授权，写权限不足返回 403；
- 审计 operator / principalSource 来自服务端认证主体，请求体 operator 已废弃。
- 已内置审批状态机、审批权限、审批 API、审批持久化和一次性消费协议；
  有 MyBatis 基础设施时自动写入 `id_admin_approval_record`，无 DB 时退回
  容量受控的内存实现。内存容量由 `aegis.id.admin.approval-capacity`
  控制，默认 1000；到达上限后拒绝新审批单，不静默丢弃历史证据。

该底座不等于完整产品权限系统。资源级隔离（例如“业务研发只能查看自有场景”）、
公司统一审批平台适配、强制下线、账号生命周期仍需公司 SSO / RBAC 完成。
当前工程已内置 `AUDITOR` 角色、审计持久化、同步审计 CSV 导出和生产 /
业务报表异步导出；仍需补齐的是公司身份系统对接、资源级隔离、审批页面、
强制下线和异步审计导出任务。

## 10. API 契约原则

管理后台不直接修改表字段，所有高危操作统一提交控制面操作。

### 10.1 核心资源

```text
GET    /api/scenes
POST   /api/scenes
GET    /api/scenes/{sceneId}
POST   /api/scenes/{sceneId}/close

GET    /api/scenes/{sceneId}/slots
GET    /api/scenes/{sceneId}/strict-sequence
GET    /api/slots/{sceneId}/{slotId}
POST   /api/slots/{sceneId}/{slotId}/operations

GET    /api/incidents
GET    /api/incidents/{eventId}
POST   /api/incidents/{eventId}/acknowledge
POST   /api/incidents/{eventId}/close

GET    /api/routes
POST   /api/routes/migrations

GET    /api/incidents
GET    /api/incidents/{incidentId}

GET    /api/reconciliations
POST   /api/reconciliations
GET    /api/reconciliations/{reportId}
POST   /api/business-reconciliations
GET    /api/business-reconciliations
GET    /api/business-reconciliations/{reportId}

GET    /api/observation/report
GET    /api/observation/trend
POST   /api/observation/alerts/evaluate
POST   /api/observation/alerts/{eventId}/notify

GET    /api/audits/operations
GET    /api/audits/operations/{operationId}
POST   /api/audits/exports

POST   /api/report-exports
GET    /api/report-exports
GET    /api/report-exports/{taskId}
GET    /api/report-exports/{taskId}/content

POST   /api/approvals
POST   /api/approvals/{approvalId}/approve
POST   /api/approvals/{approvalId}/reject
POST   /api/approvals/{approvalId}/cancel
GET    /api/approvals/{approvalId}
GET    /api/approvals
```

当前实现说明：`POST /api/reconciliations` 是只读对账动作；执行成功后会把
`reportId`、执行状态、耗时、差异数量和结构化差异写入执行记录。`GET` 两个
接口用于查询最近执行历史和单次详情。`MYBATIS_REDIS` 后端默认写入 DB
持久化存储；`MEMORY` 后端使用进程内环形缓冲，仅用于最小演示和测试。
该手动入口不触发自动冻结；只有定时对账链路会把 CRITICAL 报告交给自动冻结
监听器。

`POST /api/business-reconciliations` 是平台 vs 业务落库的只读抽样对账接口。
它要求宿主提供 `BusinessIdSampleReader`，请求必须包含 `sceneId`、
`sampleLimit` 和 `reason`。执行成功后返回实时报告，并把摘要与差异明细写入
业务报告历史表；`GET` 两个接口用于查询最近历史和单次详情。业务报告不复用
单槽对账执行历史表，也不自动触发任何恢复动作。

场景、槽和严格连号查询的当前实现说明：

- `GET /api/scenes` 支持 `limit / offset / mode / status / ownerApp`，用于
  管理后台首页的场景分页列表；
- `GET /api/scenes/{sceneId}/slots` 按 `slotId` 升序返回场景下的全部槽；
- `GET /api/scenes/{sceneId}/strict-sequence` 返回严格连号序列状态；
  未装配 `StrictContiguousIdService` 时返回 503，不伪造状态数据。

### 10.2 操作请求示例

```json
{
  "operation_type": "EPOCH_UP",
  "operation_id": "uuid",
  "scene_id": "order-id",
  "slot_id": 3,
  "expected_epoch": 18,
  "expected_route_version": 7,
  "reason": "Redis 主从切换后观测 cursor 回退，已关闭旧补段入口。",
  "incident_id": "INC-20261223-001",
  "ticket_id": "TICKET-1001",
  "target": {
    "mode": "REDIS_NEW_BUCKET",
    "redis_bucket": "bucket-12",
    "drain_old_batch": false
  }
}
```

### 10.3 操作响应示例

```json
{
  "operation_id": "uuid",
  "result": "SUCCESS",
  "expected_epoch": 18,
  "actual_epoch": 19,
  "precheck": [
    {"name": "OLD_ALLOCATE_CLOSED", "result": "PASS"},
    {"name": "OLD_CONNECTION_REJECTED", "result": "PASS"}
  ],
  "next_steps": [
    "INSTALL_NEW_BUCKET",
    "PUBLISH_ROUTE",
    "VERIFY_STALE_EPOCH"
  ]
}
```

## 11. 可用性与安全要求

| 要求 | 标准 |
|---|---|
| 冻结补段路径 | 不超过 2 次点击 + 1 次确认 |
| 冻结槽路径 | 不超过 3 次点击 + 1 次确认 |
| 高危操作默认状态 | 禁用，并展示不可用原因 |
| 权威状态刷新 | 操作前强制刷新 |
| 操作幂等 | 所有 POST 使用 operation_id |
| 审计完整性 | 每个状态变更必须有 operation_id |
| 敏感操作 | 不允许通过 URL 直接跳过确认页 |
| 环境隔离 | 生产后台单独域名和权限 |
| 会话安全 | 接入统一 SSO，支持强制下线 |

## 12. 产品指标

| 指标 | 目标 |
|---|---|
| 场景创建审批时长 | P90 < 1 个工作日 |
| 值班定位影响范围时长 | < 1 分钟 |
| 冻结补段执行时长 | < 30 秒 |
| 高危操作审计覆盖率 | 100% |
| 操作失败原因可解释率 | 100% |
| 重复事件闭环率 | 100% |
| 对账差异自动分类率 | > 90% |
| 误操作率 | 0 |

## 13. MVP 范围

### 13.1 必须上线

1. 场景列表与详情
2. 创建场景向导与模式冻结提示
3. 槽位状态查看
4. 冻结补段
5. 冻结槽
6. 控制面操作审计
7. 基础告警入口
8. range_id / alloc_id 查询
9. 权限矩阵
10. 已实现高危动作的内置审批流

### 13.2 第二阶段

1. 槽迁移向导
2. epoch 提升向导
3. DB_ONLY 控制台
4. 对账中心
5. 重复与跳号事件闭环
6. 审批待办页面
7. 审计导出

### 13.3 第三阶段

1. 自助接入
2. 容量预测
3. 多机房视图
4. 严格连号独立控制台
5. 自动化 Runbook 推荐

## 14. 验收标准

- 无法在界面上直接编辑 `epoch`、`authorized_end`、`cursor`。
- 模式和 ID 布局创建后界面无修改入口。
- 所有高危操作都有 reason、operator、operation_id、expected/actual 状态。
- 高危操作执行前必须消费匹配目标的 APPROVED 审批单；同一审批单不能执行两次。
- 冻结补段和冻结槽在演练中满足路径时长要求。
- 权限不足时操作不可见或禁用，并说明原因。
- 条件更新失败时展示冲突，不允许覆盖。
- 每次操作可跳转对应审计详情。
- 事件详情能关联 DB、Redis、JVM 和业务侧证据。
- 对账差异能分类并给出建议处置。
- 管理后台自身操作进入独立审计。

## 15. 待确认事项

1. 已实现的四个高危动作保持平台内置审批；公司统一审批平台何时接入。
2. 是否需要业务方自助创建测试场景。
3. DB_ONLY 的自动触发阈值是否允许平台配置。
4. 重复事件是否自动创建业务补偿工单。
5. 审计数据保留周期由安全合规确定。
6. 多机房管理后台是否采用中心化部署。
