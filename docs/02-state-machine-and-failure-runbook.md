# 状态机与故障 Runbook

- 文档版本：v1.0
- 文档状态：冻结候选，评审通过后生效
- 适用范围：`UNIQUE_TREND` 的 A 方案；严格模式只规定禁止降级事项
- 配套文档：[模式与 ID 契约](./01-mode-and-id-contract.md)

本文把授权、安装、领取、代次切换和故障恢复定义成可验证的协议。运维动作均应通过平台控制面执行并留下审计，不允许值班人员直接修改 Redis cursor 后恢复发号。

## 1. 状态所有权

| 层级 | 保存内容 | 权威性与限制 |
| --- | --- | --- |
| DB | scene、slot、mode、布局、epoch、route_version、authorized_end、range_id、owner、授权状态、运行模式 | 授权与控制面权威；只有通过条件更新才能改变 |
| Redis | bucket 身份、当前 range、cursor、生效 epoch、alloc_id 与领取结果 | 有效代次内的拆段执行态；可能因异步复制回退，必须接受 fencing |
| JVM | current/next、内存消费位置、缓存 epoch、alloc 请求日志 | 本地执行态；内存位置和缓存不是控制面权威 |

DB 可以保存来自 Redis/JVM 的观测水位，但必须带来源和采集时间，且不得用于突破 `authorized_end`。DB 无需在每次小批领取时同步 cursor，否则会重新引入热路径耦合。

统一术语：

- 大区间、小批区间均为槽内 `localSeq` 的 `[start,end)`。
- `authorized_end` 是 DB 已持久化的排他授权前沿。
- `cursor` 是 Redis 下一个小批的起点。
- “冻结补段”仅禁止 authorize、install 和 Redis allocate；“冻结场景/槽”还禁止 JVM 返回新 ID，两者不得混称。

## 2. 槽运行状态

### 2.1 状态与允许操作

| 状态 | DB authorize | Redis install/allocate | JVM 已确认小批 | 含义 |
| --- | --- | --- | --- | --- |
| `NORMAL` | 当前 epoch、合法 owner 可执行 | 当前有效 bucket 和 epoch 可执行 | 可继续消费 | 正常服务 |
| `SUSPECT` | 禁止 | 禁止 | 默认只允许已确认批次；值班可改为全停 | 怀疑超时、回退或路由不一致，正在核查 |
| `DB_ONLY` | 只允许当前 epoch 的受控发号服务领段 | 旧 Redis 全部禁止 | 新模式小批可消费；旧小批是否保留由切换记录明确 | 受控数据库降级 |
| `FROZEN` | 禁止发号用途的 authorize | 禁止 | 禁止返回新 ID | 安全停机，等待人工处置 |

已确认 JVM 小批不突破旧的 `authorized_end`，新代次从该前沿之后开始，因此保留旧小批不会与新授权重叠。若需要缩短故障影响或业务要求立即停发，切换时必须选择“旧小批立即废弃”，不能一边宣称全停一边继续消费本地缓存。

### 2.2 合法切换

```text
NORMAL ──发现异常/人工冻结──> SUSPECT 或 FROZEN
SUSPECT ──确认原执行态未变且原请求可恢复──> NORMAL
SUSPECT ──完成 fencing + epoch 提升──> DB_ONLY 或 NORMAL（新 bucket）
SUSPECT ──无法证明旧入口停止/状态无法裁决──> FROZEN
DB_ONLY ──完成新代次 Redis 恢复──> NORMAL
FROZEN ──人工完成审计及新代次切换──> DB_ONLY 或 NORMAL
```

以下情况禁止自动从 `SUSPECT` 回到 `NORMAL`：

- 观察到 epoch、range、cursor 或路由回退；
- 无法确定旧主、旧 bucket 或旧连接是否还能补段；
- 同一幂等 ID 查到不同结果；
- Redis 与 DB 的授权身份不一致。

普通单次网络超时只有在相同幂等 ID 恢复原结果、且状态校验未发现回退时，才可自动恢复正常操作。

## 3. 大区间授权状态机

### 3.1 状态

| 状态 | 含义 | 后续动作 |
| --- | --- | --- |
| `REQUESTED` | 发起方已持久化授权意图，未必已有 DB 记录 | 用原 range_id 请求或查询 DB |
| `GRANTED` | DB 已原子记录区间并推进 authorized_end | 可按当前 epoch 条件安装；未使用部分已预占 |
| `INSTALLED` | 已确认目标 bucket 安装了相同授权 | 可拆段；DB 中该状态是控制面确认记录 |
| `CONSUMING` | 已有小批从该区间领出 | 可由对账推导，不要求逐批同步写 DB |
| `CLOSED` | 已耗尽或按切换协议关闭，不能再安装或拆段 | 保留审计 |
| `ABANDONED` | 未使用部分永久废弃 | 终态，不得重新发放 |
| `UNCERTAIN` | 状态冲突或操作结果无法确认 | 隔离核查；只能恢复为已证明的原状态或转为 ABANDONED |

合法主路径：

```text
REQUESTED → GRANTED → INSTALLED → CONSUMING → CLOSED
                 │          │           │
                 └──────────┴───────────┴──> ABANDONED
任何无法证明的状态 → UNCERTAIN → 已证明的原状态或 ABANDONED
```

`ABANDONED` 永远不能回到 `GRANTED`、`INSTALLED` 或 `CONSUMING`。`CONSUMING` 和 `CLOSED` 可以由安全对账延迟更新，不得因此让 DB 进入逐号热路径。

### 3.2 authorize 协议

发起方先生成并持久化 `range_id` 及请求指纹。DB 事务必须完成以下等价操作：

1. 按 `range_id` 查询现有授权。
2. 命中时核验 scene、slot、epoch、owner、区间大小等请求指纹，返回原结果；指纹不一致返回 `IDEMPOTENCY_CONFLICT`。
3. 未命中时条件读取并锁定当前槽，核验运行状态、epoch、owner 和布局。
4. 令 `start=authorized_end`、`end=start+size`；检查大小、位数和上界溢出。
5. 将 `authorized_end` 条件推进至 `end`，同时插入绑定 scene、slot、epoch、range_id、owner、`[start,end)` 的 `GRANTED` 记录。
6. 提交；提交后未知响应按原 `range_id` 恢复，不得重新生成标识。

`range_id` 必须有唯一约束。同槽授权必须串行推进，授权区间不得重叠。条件更新影响行数不是 1 时，中止本次操作并重新读取，不允许盲写覆盖他人切换。

## 4. Redis 安装协议

### 4.1 首次安装

适用于空 bucket、新物理 bucket 或已合法初始化的新代次。必须校验：

- scene、slot、号码空间、mode、epoch、route_version 和 owner；
- range_id 对应的 DB 授权为 `GRANTED` 且未废弃；
- bucket 为空，或已存在的同 range 安装结果与本次请求完全一致；
- start 等于控制面为该安装指定的 `expected_install_start`；
- end 不超过当前 epoch 的 `authorized_end`，且区间合法。

同一 range 重复安装必须幂等。不同 range 对同一空 bucket 的竞争只能有一个成功，失败方不得再次无条件 DB 领段。

### 4.2 耗尽替换

除首次安装条件外，还必须校验：

- 当前 bucket 的 `epoch/range_id` 等于请求声明的旧代次和旧 range；
- `cursor == old_end`，而不是仅判断 remaining 小于等于 0；
- 新授权的 `start == old_end`；
- 新 range 尚未安装、未被关闭或废弃；
- 新授权的 scene、slot、空间与旧授权一致。

不满足任何条件时返回明确错误并停止补段。禁止直接 HSET 覆盖一个新授权。

### 4.3 安装响应丢失

1. 使用相同 range_id 检查目标 bucket 是否已安装完全相同的授权。
2. 已安装则恢复 DB 的 INSTALLED 确认，不再次领段。
3. 未安装且当前代次仍有效，可按首次安装或耗尽替换的相同条件重试。
4. 出现其他 range、旧 epoch、游标变化或结果不明时进入 SUSPECT，不通过新 range 绕过冲突。

## 5. JVM 小批领取状态机

### 5.1 状态

```text
REQUESTED（alloc_id 已持久化）
    → ALLOCATED（Redis 原子保存区间）
    → CONSUMING（JVM 已确认结果并加入本地缓冲）
    → CLOSED（消费完毕或按协议关闭）

REQUESTED/ALLOCATED/CONSUMING → ABANDONED（永久废弃）
任何无法解释的结果 → UNCERTAIN → SUSPECT
```

`ALLOCATED` 及其区间结果由 Redis 原子记录；JVM 内存中的 CONSUMING 位置不是持久化事实。

### 5.2 allocate 原子操作

请求必须携带 `alloc_id`、scene、slot、epoch、route_version、range_id、批次大小和请求指纹。单槽原子逻辑必须满足：

```text
若 alloc_id 已有结果：
    指纹一致 → 原样返回首次 [start,end)
    指纹不一致 → IDEMPOTENCY_CONFLICT，不推进 cursor

若 alloc_id 不存在：
    校验运行状态、bucket 身份、epoch、路由和 range
    available = authorized_end - cursor
    available == 0 → EXHAUSTED，不推进 cursor
    take = min(request_batch, available)
    start = cursor；end = start + take
    原子保存 alloc_id、请求指纹、[start,end) 并令 cursor=end
    返回 [start,end)
```

`alloc_id` 由 JVM 在请求前生成，Redis 不负责返回一个调用方事后无法得知的新请求 ID。cursor 和 alloc 结果必须同成同败；需要两个 Key 时，两者必须用槽级 hash tag 位于同一 Cluster slot。不得为了多 Key 原子性把整个 scene 固定在同一个槽。

实现必须用精确的 64 位整数或十进制字符串算法处理边界。若使用 Redis Lua，不得将超过 `2^53` 的边界先转 `number` 再比较、加减。必须覆盖大整数、批次不足一整批、尾部正好用尽和溢出测试。

### 5.3 超时、重启和废弃

- 同一进程处理中响应丢失：以原 alloc_id 查询或重试，返回相同区间后才能安装到本地缓冲。
- 查不到 alloc 结果且状态完全匹配：可使用同一 alloc_id 重试；Redis 只会执行一次有效分配。
- 状态冲突、无法访问原 bucket 或无法证明游标未回退：进入 SUSPECT，不换 ID 新领。
- JVM 崩溃：内存 current/next 和已发位置全部失效。崩溃后即使通过 alloc_id 找回原区间，只要无法证明已消费位置，就整批 ABANDONED。
- 已实际返回一部分 ID 后崩溃，重启时禁止从该批 start 重发；接受永久跳号。
- 优雅关闭也不承诺回收尾部；可将观测位置上报用于对账，不影响“预占即消耗”。

JVM current/next 双缓冲在同一槽后台预领时只允许一个 refill。预领请求同样必须有独立、已持久化的 alloc_id。

## 6. fencing 与代次切换

### 6.1 有效 fencing 的证据

一次切换只有同时具备以下证据，才允许开放新代次：

- DB 已停止旧 owner 和旧 epoch 的新授权、安装与受控 DB 领取；
- 统一代理、路由开关、网络隔离或等效机制已拒绝旧 bucket 的 allocate；
- 旧入口的长连接、重试队列和定时任务已关闭、切走或明确失效；
- 旧主、旧 owner 或旧连接复活后仍会被当前代次拒绝；
- 控制面记录了操作 ID、期望 epoch/route_version、实际影响和确认结果。

仅执行 DB `epoch++`、仅刷新本地配置或仅等待旧主“应该死亡”，均不构成有效 fencing。

### 6.2 从 DB 计算安全前沿

在授权不变量成立时，任何已安装或已领取号码都不可能超过 DB 的 `authorized_end`。因此切换的新授权起点直接取该槽最新权威 `authorized_end`；其之前尚未使用的尾部全部永久跳过。

不需要、也不允许用平均 QPS 估算前沿。JVM/Redis 观测水位仅用于影响分析与对账，不能替代 DB 条件更新，也不能把高于授权边界的“修正值”写入新区间。

### 6.3 故障切换步骤

1. 以操作 ID 进入 SUSPECT，条件更新并检查影响行数；停止新授权、安装和 Redis allocate。
2. 记录 DB 权威状态、旧路由、可见 Redis 状态和 JVM 观测水位，标明采集时刻。
3. 关闭旧补段入口并验证旧连接也被拒绝；无法验证则转 FROZEN，不继续开放新代次。
4. 等待在途控制面操作结束；超时或结果不明的部分按已预占处理，不撤销 DB 授权。
5. 在 DB 事务中再次读取当前 epoch 和 `authorized_end`，条件执行 `epoch=epoch+1`、更新 owner、选择 DB_ONLY 或准备新 bucket，并推进 route_version。
6. 新路径需要的首个 range 从切换时确认的 `authorized_end` 起授权，使用全新 range_id，仍由 DB 幂等事务生成。
7. Redis 恢复模式先在新 bucket 安装新 epoch，再发布新 route_version；DB_ONLY 则开启限流和容量保护后只允许受控服务领段。
8. 明确旧 JVM 小批是继续 DRAIN 还是立即废弃，只允许一种策略生效。
9. 记录切换前是否已发现重复；已发现重复时创建事件，不能因切换完成而标记为“从未重复”。

任何 DB 条件更新失败都说明状态已被其他操作改变，应中止并从最新权威状态重新裁决。

## 7. 常见故障 Runbook

### 7.1 DB 已提交但授权响应丢失

- 用原 range_id 查询授权；命中则按原区间继续安装。
- 未命中且事务确实未提交，可用相同 range_id 重试。
- 发现并发代次、同名不同指纹或无法访问权威 DB 时进入 SUSPECT。
- 禁止换 range_id 新领，授权成功但未使用的区间允许永久废弃。

### 7.2 Redis 领取成功但响应丢失

- 用原 alloc_id 查询，命中则使用原区间。
- 未命中且 bucket、epoch、range 和 cursor 状态一致，用同一 alloc_id 重试。
- 原 bucket 不可访问、alloc 结果与游标矛盾或查询无法完成，进入 SUSPECT；不得直接重新领取另一小批。

### 7.3 Redis 主从切换、cursor 或 epoch 回退

- 立即 SUSPECT 并冻结补段，保留旧主/新主身份、路由、观测 cursor、复制与告警信息。
- 检测前已产生的重复属于 A 方案已接受的风险窗口，应立即去重落库并登记事件。
- 按第 6 章关闭旧入口、提升 epoch、从 DB `authorized_end` 之后继续。
- 不能证明旧主、旧路由或旧连接已隔离时转 FROZEN，不重新开放发号。
- 禁止解释为“从库 max 较小”，然后直接加偏移或刷新本地 epoch。

### 7.4 旧主或旧 JVM 复活

- 旧 epoch 的 authorize、install、DB 领取和控制面切换必须返回 `STALE_EPOCH`。
- 旧 route 的 allocate 必须在代理或有效 bucket 入口返回 `STALE_ROUTE`；不能只依赖 JDK 内存发现。
- 已合法拆到 JVM 的旧小批按切换记录决定 DRAIN 或废弃，不允许自行补段。
- 发现旧实例仍能推进边界则视为 fencing 失败，立即 FROZEN。

### 7.5 Redis 持续不可用

- 先由 current/next 双缓冲承接，同槽补段单飞，避免线程惊群。
- 达到切换条件时按第 6 章统一进入 DB_ONLY，业务实例不得直接抢 DB。
- DB_ONLY 需要限流、连接池配额、最大授权频率和容量退出条件；DB 无法承载时选择 FROZEN，不绕过事务直接缓存估值。
- Redis 恢复不得从旧 cursor 自动复用，必须经过新代次安装与路由发布。

### 7.6 DB 不可用

- 已授权且路由健康的 Redis 可继续在当前 epoch 拆段，JVM 可继续消费。
- 禁止新的大区间授权、DB_ONLY 切换和 epoch 裁决。
- 现有授权耗尽而 DB 仍不可用时进入受控失败或 FROZEN，不允许 Redis 自行 INCRBY 越过边界。

### 7.7 JVM 崩溃或容器强杀

- 未使用本地批直接作废；按 alloc_id 找回仅用于审计，除非另有持久化消费位置协议。
- 不重取同一个本地 start，不上报“实际已消费”作为可回收依据。
- 恢复后创建新的本地缓冲和 alloc_id；旧 range 剩余量仍归 Redis 当前代次继续拆分。

### 7.8 槽迁移

1. 冻结该槽旧 owner 的新授权和新安装，旧小批按 DRAIN 或废弃策略处理。
2. 对旧 Redis allocate 入口实施 fencing，不依赖客户端及时刷新。
3. DB 原子提升 epoch 与 route_version，新 owner 接管，授权前沿不重置。
4. 新 bucket 安装起点不小于 DB 已授权前沿；旧 bucket 遗留区域不再补号。
5. 验证旧 epoch、旧 owner、旧 route 和旧连接均被拒绝后再发布新路由。
6. 迁移中任一步无法完成则保持 SUSPECT 或 FROZEN，不能半切换后双写。

物理扩容使用固定槽到新节点的路由映射或一致性哈希只做节点选择，不能替代上述迁移 fencing。普通 hash tag 也不能替代逻辑槽。

### 7.9 sequence 接近上限

- 按使用率达到告警、限制新授权、停止发号的分级预案执行，不等最后一位耗尽才处理。
- 新授权跨越 `2^55-1` 时事务直接拒绝。
- 进入新布局、新号码空间、新槽位代次或新场景；V1 中仅提升 epoch 不得重置 localSeq。
- 禁止无符号回绕、截断或把负数 ID 作为兼容方案。

### 7.10 严格连号链路不可用

直接返回失败并告警，不进入通用 Redis、DB 偏移、预占大段或尾部废弃流程。具体连号恢复必须走该业务的独立事务 Runbook，本文不授权其他恢复手段。

## 8. DB_ONLY 边界

DB_ONLY 是受控的有损吞吐降级，不是所有 JVM 直接执行同一行 UPDATE。平台至少配置：

- 单 scene、slot 的领取并发、每秒事务和连接池上限；
- 每个 DB 小批独有的 alloc_id、唯一约束和事务内推进；
- 超时仍按相同 alloc_id 查询原结果，不另领；
- 达到 DB 延迟、锁等待或容量阈值时限流或停发；
- Redis 恢复时重新 fencing 并提升代次，避免 DB 与 Redis 双路径并存。

如果 DB_ONLY 的成本不可接受，应保留有限存量后停发，而不是降级为不一致的本地随机发号。

## 9. 对账和告警

### 9.1 必需对账

| 对账 | 检查项 |
| --- | --- |
| DB 授权 vs Redis 安装 | scene、slot、epoch、range、边界、owner、路由；不得跨授权或重复安装 |
| Redis 拆段 vs alloc 结果 | cursor 与 alloc 区间身份一致；正常状态下区间不重叠且不超范围 |
| Redis/JVM vs 实际返回 | 已领取、已消费、明确废弃、无法确认的位置分别统计，不强行归零 |
| 实际返回 vs 业务落库 | 完整 ID 重复、越界、错误槽编码和重复落库拒绝记录 |

发现回退前产生的重复时，不能用对账删除历史或修改原 alloc 记录后宣称未发生。

### 9.2 必需监控

- 各槽 epoch、route_version、运行状态、DB authorized_end 与观测 cursor；
- 可用本地号量、 refill 次数、单飞等待、幂等命中和恢复延迟；
- STALE_EPOCH、STALE_ROUTE、IDEMPOTENCY_CONFLICT 和安装拒绝；
- JVM 崩溃废弃量、授权浪费量、超出预期水位及序列剩余量；
- 重复落库、实际重复返回、冻结时长和影响调用方；
- DB_ONLY 的 TPS、锁等待、连接池、事务延迟和降级持续时间。

## 10. 故障注入验收

| 场景 | A 方案的通过标准 |
| --- | --- |
| DB 提交后丢响应 | 相同 range_id 返回原授权，不第二次推进 |
| Redis 写成功后丢响应 | 相同 alloc_id 返回原区间，不第二次拆段 |
| JVM 领段后强杀 | 不从头重发已找回区间，允许永久跳号并完成审计 |
| Redis 主从回退 | 允许检测前重复；检测后冻结、隔离、登记事件，新代次从授权前沿后继续 |
| 无法隔离旧主/旧连接 | 保持 FROZEN，不开放新路径 |
| 旧主或旧 JVM 复活 | 新授权、安装和补段均被 fencing 拒绝 |
| 全量实例同时补段 | 同槽单飞与幂等控制生效，无授权重叠或 DB 惊群 |
| 槽迁移中途宕机 | 不双写、不从旧 cursor 自动恢复，可从权威代次继续处置 |
| DB 不可用 | 只用已授权存量，不越界授权 |
| Redis→DB_ONLY→Redis | 每阶段单一代次、单一路径，恢复时重新 fencing |
| 大整数与序列到顶 | 超过 2^53 运算无精度错误，拒绝越界和回绕 |
| 严格连号不可用 | 直接失败，未自动进入通用模式 |

测试报告应保留检测前重复数量、检测延迟和恢复点，不能把“A 允许检测前重复”误判为测试失败，也不能把它写成“严格唯一测试通过”。

## 11. 上线前操作权限

平台至少提供并验证以下受审计能力：

- 场景或槽只读、SUSPECT、FROZEN；
- 关闭旧补段入口并验证旧连接拒绝；
- 条件提升 epoch、发布 route_version；
- 将不可恢复的小批或大区间标为 ABANDONED/UNCERTAIN；
- 进入和退出受控 DB_ONLY；
- 导出 range、alloc、路由、owner、操作 ID 和重复事件；
- 严格模式独立停发。

“冻结”必须比“自动恢复”更容易执行。生产 Runbook 不得包含直接重置 authorized_end、cursor 或 epoch，也不得包含未带版本条件的盲写语句。
