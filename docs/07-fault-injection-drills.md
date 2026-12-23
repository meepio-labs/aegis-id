# Aegis ID 协议级故障演练

本文描述 `aegis-id-drill` 模块的边界、场景和预期结果。它不是完整的生产
混沌测试平台，而是把分布式协议中最容易误判的窗口固化成可重复测试。

## 定位

已覆盖：

- DB `authorize` 提交成功但响应丢失；
- Redis `allocate` 写入成功但响应丢失；
- JVM 崩溃后重启，恢复未确认 `alloc_id`；
- Redis 主从切换导致最后一次 allocate 未复制到新主；
- 多实例共享 DB / Redis 并发补段；
- `localSeq` 接近 V1 布局容量上限。

未覆盖：

- 真实 MySQL / Redis 的网络超时、主从切换和旧主复活；
- 容器强杀、磁盘损坏、网络分区；
- 槽迁移中途宕机；
- 严格连号链路故障；
- 管理后台审批流和真实 SSO / RBAC 故障。

因此，本模块通过只能证明协议实现没有破坏冻结的安全边界，不能替代
集成环境的故障演练。

## 工具

| 类 | 作用 |
| --- | --- |
| `FaultInjectionAuthority` | 包装 DB authority，在 authorize 提交前或提交后注入一次异常 |
| `FaultInjectionSegmentAllocator` | 包装 Redis allocator，在 install / allocate 写入前或写入后注入一次异常 |
| `ReplayingSegmentAllocator` | 记录成功写入，并回退最后一次 allocate，模拟新主缺失未复制写入 |

这些工具只注入异常，不自动执行恢复。恢复必须由 `LayeredAegisIdService`
和显式控制面动作完成，保证测试验证的是产品协议，而不是测试代码自己
“修好”了状态。

## 演练场景

### 1. DB authorize 响应丢失

执行流程：

1. JVM 先保存 `range_id=REQUESTED`；
2. DB 已经提交 range grant 并推进 `authorized_end`；
3. 响应丢失，调用方只看到异常；
4. 本地意图改为 `UNCERTAIN`；
5. 重试继续使用同一个 `range_id`；
6. DB 幂等返回原授权，不再推进第二次边界。

安全断言：

- 只存在一条 range grant；
- `authorized_end` 只推进一次；
- 本地意图最终从 `UNCERTAIN` 变为 `GRANTED`。

### 2. Redis allocate 响应丢失

执行流程：

1. JVM 先保存 `alloc_id=REQUESTED`；
2. Redis 已经保存 alloc 区间并推进 cursor；
3. 响应丢失，JVM 标记 `UNCERTAIN`；
4. 后续补段只允许重试原 `alloc_id`；
5. Redis 命中原区间并返回，不重复推进 cursor。

安全断言：

- cursor 只推进一次；
- 同一 `alloc_id` 对应同一 `[start,end)`；
- 本地意图最终变为 `ALLOCATED`。

### 3. JVM 崩溃后重启

执行流程：

1. 第一次进程在 Redis 写入后、确认结果前崩溃；
2. 新进程共享 DB、Redis 和本地意图文件；
3. 启动时调用 `recoverPendingAllocations`；
4. 恢复出的旧批次只写入观测和审计；
5. 新进程继续从 Redis cursor 之后领取。

安全断言：

- 恢复出的旧批次不重新进入本地 buffer；
- 新进程首个 sequence 等于旧批次末端；
- 未确认批次按永久跳号处理。

### 4. Redis 状态回退

执行流程：

1. 旧主把 cursor 从 0 推进到 4，并保存 `allocId=A`；
2. 从库提升为新主，但没有复制这次写入；
3. 新主 cursor 回到 0，`getAllocation(A)` 返回 null；
4. 对账器发现 DB 中 OBSERVED alloc 缺失，输出 CRITICAL；
5. 控制面冻结槽，并以已授权前沿提升 epoch；
6. 旧 range 被置为 ABANDONED，旧 `range_id` 重放被拒绝；
7. JVM 已合法取得的本地存量可以继续消费，耗尽后停止。

安全断言：

- 不允许“发现 epoch / cursor 变小后刷新重新领取”；
- 必须先冻结并提升 epoch；
- 旧代授权不能重新解释为可用；
- 未确认尾部永久跳过。

### 5. 多实例并发补段

执行流程：

1. 多个 JVM 服务共享同一个 DB authority 和 Redis allocator；
2. 每个服务独立维护本地双缓冲；
3. 并发调用 `nextId`；
4. Redis 原子拆段保证每个 `alloc_id` 对应不重叠区间。

安全断言：

- 返回 ID 全局不重复；
- slot 解码结果正确；
- sequence 不越过授权边界；
- 双缓冲预取允许产生尾部跳号。

### 6. sequence 容量上限

执行流程：

1. 场景初始 sequence 设置在 V1 容量末端；
2. 授权一个刚好到 `maxSequence` 的 range；
3. JVM 消费最后几个 sequence；
4. 后续补段请求超过授权末端，失败；
5. 后续 DB 授权请求超过布局容量，失败。

安全断言：

- 不回绕到 0；
- Redis cursor 停在授权末端；
- DB `authorized_end` 不超过 `maxSequence`；
- 到顶是可检测、可停止的容量事件。

## 运行

```bash
mvn -pl aegis-id-drill test
```

CI 的 Boot 2 / 3 / 4 矩阵会随全量构建执行该模块。若只修改核心协议，
建议先运行本模块，再运行全量测试。

## 结果解释

这些测试允许跳号，不允许重复或越界。遇到失败时优先区分：

| 现象 | 首先检查 |
| --- | --- |
| ID 重复 | alloc_id 幂等、Redis 原子性、epoch fencing |
| cursor 重复推进 | 响应丢失后的重试是否换 ID |
| 恢复批次被重新消费 | recover 逻辑是否把 Segment 放回 LocalBuffer |
| Redis 回退后继续领号 | 是否缺少冻结和 epoch 提升 |
| sequence 回绕 | 容量校验或 ID 布局被改动 |

协议级测试失败应视为发布阻断；真实基础设施演练失败则需要按 Runbook
判断是环境问题、适配器问题还是核心协议问题。
