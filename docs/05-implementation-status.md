# Aegis ID 实现状态

本文用于区分“已实现并通过测试”的能力与“设计已冻结但尚未实现”的能力。当前版本是工程基线，不是生产完备版本。

## 已实现

### 生产运行基础

- 数据面提供默认 Java 8 Docker 镜像；Boot 3 / Boot 4 可通过 build arg
  切换到 Java 17 构建镜像。
- `aegis-id-server` 可作为独立进程装配 JDBC、MyBatis、Jedis 与 Actuator。
- 宿主已有 `SqlSessionFactory` / `SqlSessionTemplate` 时优先复用，不覆盖
  业务方 MyBatis 配置。
- 提供 K8s Namespace、ServiceAccount、ConfigMap、Deployment、Service、
  PodDisruptionBudget 与 Kustomize 清单。
- startup / liveness 只反映进程生命周期，避免 DB / Redis 抖动引发重启风暴。
- readiness 叠加 `aegisId` 只读探测，依赖异常时摘流量而不是杀进程。
- Spring graceful shutdown、`preStop` 摘流窗口和
  `terminationGracePeriodSeconds` 已固化。
- 生产配置通过 ConfigMap / Secret 外部化，镜像不包含真实密钥。
- 部署前检查、故障动作和已知边界见
  `docs/08-production-deployment.md`。

### 核心协议

- `V1_SLOT8_SEQ55` ID 布局：
  - 1 bit 符号位固定 0
  - 8 bit slotId，范围 0～255
  - 55 bit localSeq
  - `id = (slotId << 55) | localSeq`
- `UNIQUE_TREND` 场景、槽、授权、安装、小批领取和本地消费。
- `STRICT_CONTIGUOUS` 独立串行链路，模式在场景创建时冻结且不可修改。
- `range_id` 由调用方传入并在 DB 中唯一；同一授权重放返回原结果。
- `LayeredAegisIdService` 可接入 range 意图存储：请求 DB 前先保存 `REQUESTED`，
  成功后保存 `GRANTED`，响应异常时保存 `UNCERTAIN`。
- 同一 `range_id` 重试时，scene、slot、size、owner 和 request fingerprint
  必须完全一致；DB 幂等校验也会拒绝 size 变化。
- `alloc_id` 由 JVM 生成，请求 Redis 前写入本地意图文件。
- allocate 超时后复用同一个 `alloc_id`。
- 重启后扫描 `REQUESTED / UNCERTAIN` 意图，按原 `alloc_id` 查询或重试。
- 恢复出的旧批次只做观测和审计，不重新进入本地缓冲，按永久跳号处理。
- DB_ONLY 模式走独立 DB 直拆路径：
  - 不再经过 Redis install / allocate，也不会依赖 Redis 观测状态；
  - 授权、拆段和返回在 DB 权威事务内完成；
  - 旧 epoch 的 range / alloc 重试直接拒绝；
  - `recoverAllocation` 在 DB_ONLY 下不访问 Redis，避免故障恢复路径被
    已回退的 Redis 状态污染。

### DB 权威

- MyBatis 事务实现 `AegisIdAuthority`。
- 提供 MySQL / H2 DDL。
- 场景、槽状态、range 授权、路由历史、控制操作、alloc 观测表。
- `id_range_grant` 具备 `(scene_id, slot_id, epoch, start)` 防重叠唯一约束。
- `range_id` 主键幂等。
- 冻结 / 恢复槽状态，并写控制操作审计。
- `promoteEpochToDbOnly` 控制面原语：
  - 只允许从 `FROZEN / SUSPECT` 发起；
  - 以 `expectedEpoch` 做 CAS，拒绝旧请求；
  - 校验 `safeAuthorizedEnd` 不回退、不越过序列容量；
  - 同事务提升 `epoch` 与 `routeVersion`；
  - 关闭旧路由并写入 CLOSED 的 DB_ONLY 路由版本；
  - 批量废弃旧代次未终态授权，未消费尾部永久跳号；
  - 写入操作者、期望代次、实际代次和故障原因。
- epoch 提升后，旧代 `range_id` 重放会返回 stale epoch，不能重新进入可安装状态。
- `resumeSlotFromDbOnly` 受控恢复原语：
  - 只允许当前 runtime state 为 `DB_ONLY` 的槽发起；
  - `expectedEpoch` 与 `expectedRouteVersion` 必须精确匹配 DB 权威状态，
    陈旧请求会被 CAS 拒绝；
  - 恢复不提升 epoch，也不回退或扩张 `authorized_end`；
  - 同事务将 `routeVersion` 加一，槽状态回到 `NORMAL`；
  - 关闭旧 DB_ONLY 路由，并写入携带新 Redis bucket 的 `ACTIVE` 路由；
  - 当前 epoch 下仍处于活动状态的 range 授权全部标记 `ABANDONED`，
    未消费尾部按永久跳号处理；
  - 已拆到 JVM 本地的存量仍可继续消费，但不能再安装回 Redis；
  - 恢复后的新 NORMAL 授权从当前 `authorized_end` 之后继续；
  - 写入 `RESUME_SLOT_FROM_DB_ONLY` 控制操作审计。

### Redis 拆段

- `RedisScriptExecutor` SPI，隔离具体 Redis 客户端。
- 内置 `SocketRedisScriptExecutor`：
  - 基于 Java Socket + RESP2，无第三方 Redis 客户端依赖；
  - 支持 host、port、AUTH、SELECT、连接超时和读超时；
  - 每次执行建立短连接，避免多线程共享 Socket 的半包和乱序问题；
  - 已覆盖 EVAL 请求编码、RESP Array 解析和错误响应包装；
  - 不支持连接池、Redis Cluster 和 Sentinel，定位是最小集成适配器。
- Lua 原子实现：
  - install 首次安装与耗尽替换
  - allocate 幂等领取
  - get allocation 查询
- sequence、epoch、route_version 使用十进制字符串比较和加法，避免 Lua number 超过 `2^53` 丢精度。
- Redis Key 使用槽级 hash tag，保证 state 和 alloc Key 落在同一个 Cluster slot。
- `aegis-id-redis-jedis`：
  - 基于 `Pool<Jedis>` / `UnifiedJedis` 的脚本执行器；
  - 自动装配支持 SINGLE、CLUSTER、SENTINEL、AUTH、database、连接超时、
    读超时和连接池参数；
  - SINGLE 创建 `JedisPool`，SENTINEL 创建 `JedisSentinelPool`，
    CLUSTER 创建 `JedisCluster`；
  - 宿主提供连接资源或自定义 `RedisScriptExecutor` 时优先复用宿主 Bean；
  - 代理和公司统一 Redis SDK 仍需自定义执行器。
- `aegis-id-redis-lettuce`：
  - 基于 `RedisScriptingCommands` 的脚本执行器；
  - 自动装配支持 SINGLE、CLUSTER、SENTINEL、AUTH、database 和读超时；
  - 宿主提供 `RedisClient`、`StatefulRedisConnection`、`RedisCommands`
    或自定义 `RedisScriptExecutor` 时优先复用宿主 Bean；
  - SINGLE / SENTINEL 创建 `RedisClient`，CLUSTER 创建 `RedisClusterClient`；
  - 代理和公司统一 Redis SDK 仍需自定义执行器。
- `aegis-id-redis-redisson`：
  - 基于 `RScript` 的脚本执行器；
  - 自动装配支持 SINGLE、CLUSTER、SENTINEL、AUTH、database、连接超时、
    读超时和 `max-total` / `min-idle` 连接池参数；
  - 宿主提供 `RedissonClient`、`RScript` 或自定义 `RedisScriptExecutor`
    时优先复用宿主 Bean；
  - Cluster / Sentinel 强制 `ReadMode.MASTER`，避免脚本路由到只读副本；
  - 代理和公司统一 Redis SDK 仍需自定义执行器。

### 严格连号独立链路

- 新增 `StrictContiguousIdService` 独立接口，不复用通用号段热路径。
- 新增 `id_strict_sequence` 表，`current_seq` 只在业务事务内推进。
- `MyBatisStrictContiguousIdService` 执行流程：
  - 校验当前线程存在真实数据库事务；
  - 行锁读取 `id_scene`，确认 `STRICT_CONTIGUOUS` / `ACTIVE`；
  - 行锁读取 `id_strict_sequence`；
  - 条件推进 `current_seq` 并检查容量上限；
  - 使用场景布局编码固定 `slot=0` 的完整 ID。
- 业务事务回滚时，序列推进必须一起回滚，保证“成功提交的编号连续”。
- 严格场景显式禁止进入通用 slot / range / Redis / JVM 双缓冲路径。

### gRPC 数据面

- 新增 `aegis-id-grpc` 独立模块，不修改 HTTP 数据面和核心协议。
- 提供 `aegis_id_data.proto`，定义 `NextId` 请求与响应。
- 服务端自动装配：
  - 复用宿主应用中的 `AegisIdService`，不创建额外权威状态；
  - 默认关闭，显式开启后要求配置非空 Token；
  - 通过 `SmartLifecycle` 管理启动与优雅停机；
  - Token 拦截器使用常量时间比较，失败返回 `UNAUTHENTICATED`。
- 客户端自动装配：
  - 支持真实 `target` 与 `in-process-name` 两种模式；
  - 支持单次调用 Deadline、最大消息体和明文开关；
  - 显式开启 gRPC 时优先于 HTTP REMOTE 客户端装配；
  - 宿主自定义 `ManagedChannel` 或 `AegisIdClient` Bean 时优先复用宿主 Bean。
- 协议语义：
  - `sceneId` / `slotId` 非法返回 `INVALID_ARGUMENT`；
  - `AegisIdException` 映射为 `FAILED_PRECONDITION`；
  - 服务内部错误映射为 `INTERNAL`；
  - ID 以字符串返回，避免 64 位精度丢失；
  - gRPC `nextId` 不是幂等接口，客户端不自动重试。
- gRPC 依赖统一使用 1.58.0，并通过 `grpc-bom` 与显式传递依赖钉版，
  避免 Boot 4 将 `grpc-api` / `grpc-core` 提升到 1.84 导致二进制不匹配。

### JVM 本地服务

- `LayeredAegisIdService` 组合 DB authority、Redis allocator 和本地双缓冲。
- current / next 双缓冲。
- 当前段消耗过半时预取下一段。
- 同槽 pending allocation 只允许一个，重试复用原 `alloc_id`。

### 协议级故障演练

- 新增 `aegis-id-drill` 模块，提供确定性故障注入工具：
  - `FaultInjectionAuthority`：模拟 DB authorize 提交前失败 / 提交后响应丢失；
  - `FaultInjectionSegmentAllocator`：模拟 Redis allocate / install 请求未达
    或写入成功后响应丢失；
  - `ReplayingSegmentAllocator`：记录成功写入并回退最后一次 allocate，
    模拟 Redis 主从切换后新主缺失未复制写入。
- 已固化为可重复测试的关键场景：
  - DB authorize 响应丢失后复用 `range_id`，DB 幂等返回原授权；
  - Redis allocate 响应丢失后复用 `alloc_id`，cursor 不重复推进；
  - JVM 重启后恢复未确认 alloc，恢复批次只审计、不重新消费；
  - Redis 回退后对账输出 `REDIS_ALLOC_MISSING` CRITICAL，随后冻结并提升
    epoch，旧 range 重放被拒绝；
  - 多实例并发补段时 ID 不重叠，允许双缓冲预取产生尾部跳号；
  - sequence 接近容量上限时授权和拆段停止，禁止回绕。

### 对账与告警

- `SegmentState` 槽级 Redis 快照模型，包含身份、epoch、routeVersion、
  rangeId、授权边界和拆段 cursor。
- `AtomicSegmentStore` / `SegmentAllocator` 提供 `getState` 只读快照接口。
- Redis Lua 提供 `GET_STATE` 只读脚本，内存和 Redis 实现均可读取当前安装状态。
- `SegmentReconciler` 只读对账器：
  - 校验 DB 授权不越过 `authorized_end`；
  - 检查活动 range 是否重叠；
  - 比较 Redis 身份、epoch、routeVersion、range 边界和 cursor；
  - NORMAL / FROZEN / SUSPECT 下发现 Redis epoch 回退输出 CRITICAL；
  - DB_ONLY 下旧 Redis state 的 epoch / routeVersion 回退降级为 WARN；
  - 逐个核对 OBSERVED / UNCERTAIN 的 `alloc_id`；
  - OBSERVED 丢失输出 CRITICAL，UNCERTAIN 丢失输出 WARN；
  - 不修改任何 DB / Redis / JVM 状态，恢复动作必须由控制面显式执行。
- `ReconciliationReport` 输出结构化 code / severity / expected / observed，
  `INFO` 不影响健康判定。
- `ReconciliationAlertListener` 告警 SPI，内置日志实现，可桥接内部告警系统。
- `ReconciliationJob` 支持多个 scene + slot 目标，并捕获 DB / Redis 读取异常，
  避免 ScheduledExecutorService 周期任务被静默取消。
- `ReconciliationExecutionRecord` 保存一次执行的状态、耗时、健康结果、差异数量
  和结构化差异，用于管理后台查询和事后审计。
- `ReconciliationReportStore` 提供执行记录写入和查询 SPI：
  - `MEMORY` / 测试场景使用容量受限的内存环形缓冲；
  - `MYBATIS_REDIS` 且提供 MyBatis 会话和事务管理器时，自动装配
    `MyBatisReconciliationReportStore`，摘要与差异同事务写入 DB；
  - 同一 `report_id` 重复写入保持覆盖语义；查询支持场景、槽和状态过滤；
  - 应用自定义存储 Bean 仍然优先。
- `ReconciliationMetrics` 提供执行结果、差异级别和耗时指标 SPI。
- `ScheduledReconciliationService` 提供幂等 start / stop 和固定延迟调度，
  不拥有线程池生命周期。
- `BusinessIdSampleReader` 业务样本 SPI：
  - 由宿主应用实现，负责从业务库或旁路只读数据源读取样本；
  - 返回数据必须有限、有序且非 null，`sourceName` 用于标识采样来源；
  - 平台不感知业务表结构，也不修改业务数据。
- `BusinessIdSampleReconciler` 业务落库抽样对账器：
  - 校验样本 scene、businessKey、重复 ID 和重复业务键；
  - `UNIQUE_TREND` 场景解码 slot / sequence，校验槽、场景起点、
    `authorized_end`、range 授权、range 状态和 alloc 观测；
  - `STRICT_CONTIGUOUS` 场景校验 slot=0、场景起点和严格序列 currentSeq；
  - `sampleLimit` 固定为 1～10000，reader 返回超过请求上限时直接失败；
  - 手动业务抽样全流程只读，不自动冻结槽或提升 epoch；
  - 当前实时报告通过管理 API 返回并写入操作审计，尚未写入
    `ReconciliationReportStore` 历史。

### Spring / Boot

- 纯 Spring 装配支持 `MEMORY` / `MYBATIS_REDIS`。
- Boot starter 支持 `MEMORY` / `MYBATIS_REDIS`。
- 同时提供 Boot 2 的 `spring.factories` 和 Boot 3 / 4 的 `AutoConfiguration.imports`。
- 父 POM 内置 `boot-3` / `boot-4` Maven profile，分别固化：
  - Boot 3.5.16 + Spring Framework 6.2.19 + mybatis-spring 3.0.6
  - Boot 4.2.1 + Spring Framework 7.1.1 + mybatis-spring 4.1.0
- `MYBATIS_REDIS` 自动创建：
  - `MyBatisAegisIdAuthority`
  - `DefaultSegmentAllocator(new RedisSegmentStore(...))`
  - `FileAllocationIntentStore`
  - `FileRangeAuthorizationIntentStore`
  - 未提供自定义 `RedisScriptExecutor` 时，按 `aegis.id.redis.client`
    和 `aegis.id.redis.topology` 创建内置 Socket、Jedis、Lettuce 或
    Redisson 执行器
  - `LayeredAegisIdService`
- 用户自定义 Bean 可覆盖默认实现。
- Boot 自动装配测试会真实绑定 `aegis.id.backend=MYBATIS_REDIS`，并验证默认 Socket
  执行器与自定义执行器的覆盖关系。
- 三个 Redis 客户端适配器模块均提供自动装配测试，验证：
  - `aegis.id.redis.client` 的选择；
  - 宿主已有连接资源的优先复用；
  - 自定义 `RedisScriptExecutor` 的优先级；
  - 默认执行器和默认连接资源不会被重复创建。
- 开启定时对账时，`MYBATIS_REDIS` 自动优先使用 DB 持久化报告存储；
  `MEMORY` 后端继续使用内存报告存储。

### 微服务运行观测

当前 starter 已实现：

- Actuator `aegisId` 健康指示器：
  - Boot 2 / Boot 3 引入 `spring-boot-actuator`，Boot 4 引入
    `spring-boot-health` 时自动生效；
  - starter 按 classpath 自动选择旧 Actuator 或 Boot 4 健康适配器；
  - 只读探测，绝不调用 `nextId` 消耗号码；
  - 可配置 scene + slot，读取 DB 槽状态和 Redis 安装状态；
  - `FROZEN` / `CLOSED` 返回 `OUT_OF_SERVICE`，读取异常返回 `DOWN`；
  - 未配置目标时仅报告 backend / mode / layout / consumer。
- Micrometer 热路径指标：
  - 宿主提供 `MeterRegistry` 时自动装饰 `AegisIdService`；
  - `aegis.id.next.result{result=success|error}` 统计成功和失败；
  - `aegis.id.next.duration` 统计本地 `nextId` 耗时；
  - 未接入 Micrometer 的应用不受影响。
- Boot 定时对账自动装配：
  - 默认关闭，必须显式配置 scene + slot 目标；
  - 支持首次延迟和固定延迟周期；
  - 由 `SmartLifecycle` 启停，容器关闭时先取消任务再关闭线程池；
  - 对账器保持只读；`SegmentReconciler` 不直接修改状态；
  - Spring 容器中的全部 `ReconciliationAlertListener` 会组成
    `CompositeReconciliationAlertListener`，单个监听器异常不阻断其他监听器；
  - 手动对账 API 与业务抽样对账不经过自动冻结监听器。
- 定时对账 CRITICAL 自动冻结：
  - 依赖 `aegis-id-admin`、`aegis.id.admin.enabled=true` 和定时对账开启；
  - `aegis.id.admin.auto-freeze.enabled` 默认 true，可显式关闭；
  - 只响应“对账执行成功且存在 CRITICAL”的报告；
  - 先读取 DB 权威槽状态，已 `FROZEN` 的槽跳过动作；
  - 写 `AUTO_FREEZE_SLOT` 的 `SUBMITTED / SUCCESS / FAILED` 审计，
    operator 固定为 `aegis-id-reconciler`，principalSource 为 `SYSTEM_AUTO`；
  - 执行 `freezeSlot` 停止新的授权和补段；
  - `SUBMITTED` 审计失败不阻断冻结，但异常会重新抛出，由指标和告警承接；
  - 对账执行失败不自动冻结，避免把 DB / Redis 基础设施故障放大为停发；
  - 自动冻结不需要审批；恢复 NORMAL 和提升 DB_ONLY 仍必须走审批。
- 对账运行观测：
  - 每次执行写入 `ReconciliationExecutionRecord`；
  - 支持配置内存报告容量 `aegis.id.reconciliation.report-capacity`；
  - Micrometer 自动输出 `aegis.id.reconciliation.result`、
    `aegis.id.reconciliation.issues` 和 `aegis.id.reconciliation.duration`；
  - `critical` 表示对账成功但发现 CRITICAL，`error` 表示执行异常，二者分开统计。

### 管理控制面 API

`aegis-id-admin` 已实现最小控制面 HTTP API：

- Boot 2 的 `spring.factories` 与 Boot 3 / 4 的 `AutoConfiguration.imports` 双注册。
- 默认关闭；启用后 TOKEN 模式要求非空 token，EXTERNAL 模式要求自定义
  `AdminSecurityManager`。
- 使用常量时间比较校验 `X-Aegis-Admin-Token`。
- 内置单页 Web UI：
  - 管理控制面开启后访问 `/console`；
  - 覆盖场景 / 槽位查询、手动对账、事件处置、审批流、DB_ONLY 切换 /
    恢复会话、生产观测报表、SVG 观测趋势图、观测告警评估、Webhook
    告警外发、报表异步导出、审计查询和 API 调试；
  - 页面本身不保存权威状态，所有请求仍由服务端 API 认证和授权；
  - 管理凭据仅保存在浏览器 `sessionStorage`，关闭标签页后失效；
  - `aegis.id.admin.ui.enabled=false` 可只保留 API 形态。
- 提供 `AdminSecurityManager` 安全 SPI：
  - `authenticate` 把请求凭据解析为服务端可信主体；
  - `requirePermission` 按能力权限授权；
  - TOKEN 模式内置静态 Token 管理器；
  - EXTERNAL 模式要求宿主提供自定义 SSO / RBAC 适配，缺失时启动失败。
- 内置 `VIEWER / ONCALL / OPERATOR / ADMIN / AUDITOR` 角色和
  `AdminPermission` 能力权限，覆盖场景、槽、range、alloc、审批、对账、
  生产报表、报表导出和审计。
- 查询场景、槽、range 授权、alloc 观测和操作审计。
- 场景分页查询，支持 `mode / status / ownerApp` 过滤。
- 查询场景下全部槽，按 `slotId` 升序返回。
- 查询严格连号场景的独立序列状态；未装配严格连号服务时返回 503。
- 创建场景、创建槽、关闭场景。
- 冻结槽、恢复槽和提升 DB_ONLY。
- 定时对账 CRITICAL 自动冻结监听器，并把审计 operator 记录为系统账号。
- CRITICAL 事件中心：
  - 定时对账发现 CRITICAL 时自动创建 P0 事件；
  - 使用 `RECONCILIATION|sceneId|slotId|checkedAtMillis` 的 SHA-256 来源指纹幂等；
  - 事件状态机为 `OPEN / PROCESSING / CLOSED`；
  - 推荐审批类型为 `MANUAL_REVIEW / PROMOTE_DB_ONLY / RESUME_SLOT`，只展示不执行；
  - 提供事件列表、详情、接手和关闭 API，列表支持 `limit / sceneId / slotId /
    status / severity / sourceType` 过滤，可区分
    `RECONCILIATION` 与 `OBSERVATION_ALERT` 来源；
  - 接手与关闭分别要求 `INCIDENT_ACK / INCIDENT_RESOLVE` 权限并写审计；
  - 支持 `AdminIncidentStore` SPI；有 MyBatis 基础设施时写入
    `id_admin_incident_record`，无 DB 时退回容量受控内存实现；
  - 外部工单通过 `AdminIncidentTicketPublisher` SPI best-effort 联动，失败可重放补发，
    `CLOSED` 后不再补发。
- 单槽只读对账；未装配 `SegmentReconciler` 时返回 503，不伪造健康报告。
- 业务落库 ID 抽样对账；宿主提供 `BusinessIdSampleReader` 时自动装配，
  未提供 reconciler 时返回 503。
- 查询最近对账执行记录，支持 `limit / sceneId / slotId / status` 过滤。
- 按 `reportId` 查询单次执行记录和差异明细。
- 生产观测报表 `GET /api/observation/report`：
  - 支持 `sceneId` 过滤与 `limit` 历史条数，默认 100、范围 1～1000；
  - 输出重复、跳号、停滞、恢复延迟和容量五类 finding；
  - 重复视图区分“已确认重复”与 Redis 回退 / alloc 不一致造成的“疑似风险”，
    不把风险观测自动升级为已确认事实；
  - 跳号视图只从 `PROMOTED` 故障切换会话估算
    `safeAuthorizedEnd - dbAuthorizedEnd`，代表永久废弃尾部；
  - 停滞视图区分对账历史缺失、最近执行失败和超过
    `aegis.id.admin.observation.stall-warning-after-millis` 的过期记录，
    CLOSED 场景不做 freshness 检查；
  - 恢复延迟视图统计 DB_ONLY 恢复会话的执行中、成功、取消、失败与耗时；
  - 容量视图按“预占即消耗”计算
    `max(initialLocalSeq, currentSeq, authorizedEnd) / (maxSequence + 1)`，
    达到配置阈值输出 WARNING / CRITICAL，超容量强制 CRITICAL；
  - 对账、故障切换和恢复会话存储均为可选证据源，缺失时响应顶部标记
    `historyAvailable=false`，不伪造空历史；
  - 只读 API 不写审计，权限为 `OBSERVATION_REPORT_READ`。
- 观测趋势 `GET /api/observation/trend`：
  - 基于持久化快照按 `floor(capturedAtMillis / bucketMillis)` 聚合；
  - 每个桶保留最后一条快照和各类风险峰值；
  - 任一快照证据源缺失时 `dataComplete=false`；
  - 空窗口返回空点，不伪造全零数据；
  - 支持 `sceneId / fromMillis / toMillis / bucketMillis / limit`；
  - 权限为 `OBSERVATION_TREND_READ`。
- 观测快照：
  - `ObservationMonitorJob` 周期生成报表并转换为不可变快照；
  - 支持 `ObservationSnapshotStore` SPI、容量受限内存实现和 MyBatis 持久化实现；
  - 内存容量满时拒绝写入，不淘汰历史；
  - 有 MyBatis 基础设施时写入 `id_observation_snapshot`；
  - 快照只保存汇总指标，不是发号权威状态。
- 观测告警 `POST /api/observation/alerts/evaluate`：
  - 已确认重复输出 P0，疑似重复、槽位停滞和容量 CRITICAL 输出 P1；
  - 容量 WARNING、恢复耗时和数据源缺失输出 P2；
  - NORMAL 容量不创建事件，避免健康槽噪音；
  - 同一规则在 `alert-dedup-window-millis` 内复用事件；
  - 只做评估和事件登记，不冻结槽、不提升 epoch、不执行恢复；
  - 写 `OBSERVATION_ALERT_EVALUATE` 的
    `SUBMITTED → SUCCESS / FAILED` 审计；
  - 权限为 `OBSERVATION_ALERT_EVALUATE`。
- 观测告警手动外发 `POST /api/observation/alerts/{eventId}/notify`：
  - 只允许外发事件中心已经落库的事件，事件不存在返回 404；
  - 事件中心或通知配置不可用时返回 503
    `OBSERVATION_NOTIFICATION_UNAVAILABLE`；
  - `aegis.id.admin.alert-notification.enabled` 默认 false，启用时至少
    需要一个启用通道；
  - 通道支持 `id / url / secret-header / secret-value / enabled /
    minimum-severity`，URL 仅允许 HTTP / HTTPS，通道 ID 必须唯一；
  - `minimum-severity=P0` 只接收 P0，`P1` 接收 P0/P1，`P2` 接收全部；
  - 默认 Webhook 客户端基于 JDK `HttpURLConnection`，支持连接 / 读取
    超时和自定义安全头；宿主可用 `ObservationWebhookClient` Bean 覆盖；
  - 单通道失败不阻断其他通道，结果返回逐通道状态和耗时；
  - 通知不创建事件、不推进事件状态、不冻结槽、不提升 epoch；
  - 写 `OBSERVATION_ALERT_NOTIFY` 的
    `SUBMITTED → SUCCESS / FAILED` 审计，任一通道失败则终态为 FAILED；
  - 权限为 `OBSERVATION_ALERT_NOTIFY`。
- 审计导出 `POST /api/audits/exports`：
  - 支持 scene、slot、operationType、operator、status 和时间窗口过滤；
  - `limit` 默认 1000、上限 10000；
  - 返回 UTF-8 CSV，不落盘、不创建后台任务；
  - 需要独立的 `AUDIT_EXPORT` 权限；
  - 导出动作自身记录 `SUBMITTED → SUCCESS / FAILED` 审计；
  - 成功审计 message 只记录导出行数，不记录 CSV 内容。
- 报表异步导出：
  - 支持生产观测报表、业务抽样报告摘要和单条业务报告差异明细三类 CSV；
  - API 为 `POST /api/report-exports`、`GET /api/report-exports`、
    `GET /api/report-exports/{taskId}` 和
    `GET /api/report-exports/{taskId}/content`；
  - 任务状态机为 `PENDING → RUNNING → SUCCESS`，
    `PENDING / RUNNING → FAILED`；
  - 提交接口的 `SUCCESS` 表示任务受理成功，不表示 CSV 已生成；
  - 先持久化 PENDING 再投递单线程执行器，状态推进使用条件 UPDATE；
  - `historyLimit` 默认 100、范围 1～1000，`BUSINESS_DETAIL` 必须携带
    `targetReportId`；
  - 请求人来自服务端认证主体，`reason` 必填，提交动作写操作审计；
  - 只有 `SUCCESS` 任务允许下载，失败任务保留原因且不返回半成品；
  - 有 MyBatis 基础设施时自动写入 `id_report_export_task`，无 DB 时退回
    容量受控内存实现；
  - 留存清理只删除超过保留期的 `SUCCESS / FAILED` 终态任务，默认 90 天；
  - 权限拆分为 `REPORT_EXPORT_SUBMIT / REPORT_EXPORT_READ`。
- 内置审批流：
  - 审批状态机为 `PENDING / APPROVED / REJECTED / CANCELED / CONSUMED`；
  - 支持提交、通过、拒绝、撤销、单条查询和列表查询；
  - 发起人与审批人必须分离，发起人不能审批自己的申请；
  - 发起人只能撤销 `PENDING` 审批单；
  - `APPROVED -> CONSUMED` 在底层高危动作前执行，且只能成功一次；
  - 消费时操作类型、场景、槽和发起人必须完全匹配；
  - 底层动作失败后审批单保持 `CONSUMED`，重试必须重新申请；
  - 审批权限拆分为 `APPROVAL_READ / APPROVAL_REQUEST / APPROVAL_DECIDE`；
  - 有 MyBatis 基础设施时自动持久化到 `id_admin_approval_record`；
  - 无 DB 会话时退回容量受控的内存实现，只用于本地演示；
  - 可通过 `AdminApprovalStore` SPI 替换为公司统一审批平台。
- 入口隔离与 DB_ONLY 提升编排：
  - 会话状态机为 `FROZEN → ISOLATED → FRONTIER_COLLECTED → PROMOTING →
    PROMOTED`，失败进入 `FAILED`，提升前可进入 `CANCELED`；
  - `start` 校验 ACTIVE 的 `UNIQUE_TREND` 场景、槽范围和 expectedEpoch，
    先冻结槽再创建会话；
  - `isolate` 通过 `SlotEntryIsolationManager` SPI 执行旧入口隔离，
    并要求独立 verify 通过；未验证时停留在 FROZEN；
  - `collectFrontier` 只取
    `max(DB authorizedEnd, isolatedFrontier, operatorSafeEnd)`，
    不使用平均 QPS 经验偏移，也不允许安全前沿回退；
  - `promote` 先推进到 PROMOTING 标记审批已消费，再调用 DB 原语提升
    epoch；底层失败时保留 FAILED 错误证据，不能静默重试；
  - `PROMOTING / PROMOTED` 不可取消，避免掩盖已消费审批或已提交提升；
  - 槽 epoch 发生变化后，旧会话拒绝继续执行，必须重新发起故障切换；
  - 提供 start / isolate / frontier / promote / cancel / get / list HTTP API，
    promote 仍要求 `PROMOTE_DB_ONLY` 审批单一次性消费；
  - 会话支持内存实现和 MyBatis 实现，生产使用
    `id_slot_failover_session` 持久化证据；
  - `ManualSlotEntryIsolationManager` 仅作为显式开启的人工演示适配器，
    生产必须接入统一代理、路由开关或公司基础设施控制适配器。
- DB_ONLY 恢复 NORMAL 编排：
  - 会话状态机为 `CREATED → REDIS_READY → OLD_ENTRY_ISOLATED →
    RECOVERING → RECOVERED`；恢复前可 `CANCELED`，编排失败进入 `FAILED`；
  - `start` 校验 ACTIVE 的 `UNIQUE_TREND` 场景、槽范围、当前 epoch、
    routeVersion 和 DB_ONLY 状态，但不提前冻结槽，避免破坏
    `resumeSlotFromDbOnly` 要求的 DB_ONLY 身份；
  - `verifyRedis` 通过 `RedisRecoveryReadinessManager` SPI 独立探测新
    bucket；verified、证据和 bucket 必须三者同时匹配，请求体声明不算证明；
  - `isolateOldEntry` 复用 `SlotEntryIsolationManager` SPI，要求 isolate
    和 verify 双重确认后才能进入恢复执行阶段；
  - `recover` 在会话达到 `OLD_ENTRY_ISOLATED` 后先一次性消费
    `RECOVER_DB_ONLY` 审批，再推进 `RECOVERING` 并调用 DB 权威恢复原语；
  - `RECOVERING` 是崩溃窗口，进程宕机后禁止自动重试，必须结合 DB 槽状态、
    Redis 路由和审批单人工对账；
  - 同一槽只允许一个非终态恢复会话；`id_slot_recovery_session.active_scope`
    唯一键保证跨管理实例并发安全，终态写入 null 释放占位；
  - 支持 start / verify-redis / isolate-old-entry / recover / cancel /
    get / list HTTP API，写操作记录 `SUBMITTED → SUCCESS / FAILED` 审计；
  - 会话支持内存实现和 MyBatis 实现，生产使用
    `id_slot_recovery_session` 持久化证据；
  - 恢复编排默认关闭，通过 `aegis.id.admin.slot-recovery.enabled=true`
    显式开启；缺少 Redis 就绪适配器或旧入口隔离适配器时不创建 API。
  - `ManualRedisRecoveryReadinessManager` 仅适合本地演练或显式人工流程，
    生产必须提供真实 Redis 探测适配器。
- 查询接口把底层 null 结果映射为 404。
- 所有写操作记录 `SUBMITTED → SUCCESS / FAILED` 审计。
- 宿主提供 MyBatis 会话与事务管理器时，自动使用
  `MyBatisAdminAuditRecorder`，把审计快照追加到 `id_admin_audit_record`；
  缺少 MyBatis 基础设施时退回内存实现。
- 同一 `operationId` 的历史快照全部落库，主键为
  `(operation_id, record_seq)`；查询接口只返回最新快照。
- 审计的 operator 与 principalSource 来自服务端认证主体；请求体 operator
  已废弃，不能伪造审计操作人。
- 写操作权限不足返回 403，并记录 `ACCESS_DENIED:<PERMISSION>` 审计。
- 创建场景要求 `confirmed=true`，并携带已通过的 `approvalId`。
- 恢复槽要求 `approved=true`、`RESUME_SLOT` 和已通过的 `approvalId`。
- 关闭场景要求 `approved=true`、`CLOSE_SCENE` 和已通过的 `approvalId`。
- DB_ONLY 提升要求 `entryIsolated=true`、`approved=true`、
  `PROMOTE_DB_ONLY`、`expectedEpoch`、`safeAuthorizedEnd` 和已通过的
  `approvalId`。
- DB_ONLY 恢复要求 `redisReady=true`、`oldEntryStopped=true`、
  `approved=true`、确认文本 `RECOVER_DB_ONLY`、`expectedEpoch`、
  `expectedRouteVersion`、`newRedisBucket` 和已通过的
  `RECOVER_DB_ONLY` 审批单一次性消费。
- `POST /api/slots/{sceneId}/{slotId}/recover-db-only` 会调用
  `resumeSlotFromDbOnly`，并要求独立 `SLOT_RECOVER_DB_ONLY` 权限。
- 管理后台测试覆盖认证、403 授权拒绝、可信审计、审批双人复核、审批复用
  冲突、确认协议、404、409、对账行为、持久化审计快照、审批持久化和
  CSV 导出、生产观测报表的重复 / 跳号 / 停滞 / 容量语义、报表异步导出 /
  留存清理和自动装配。

### 服务形态

当前已实现 `LOCAL` 和最小 `REMOTE` 两种形态：

`LOCAL` SDK 内嵌模式：

- 业务应用引入 starter 后在本地双缓冲发号；
- 多个业务应用实例可以并发使用同一 scene / slot；
- SDK 不感知业务应用所接入的注册中心；
- 注册中心可用性不影响本地已缓冲号段继续发号。

`REMOTE` 最小数据面：

- `aegis-id-server` 复用宿主应用已有 `AegisIdService`，不创建额外权威状态；
- Boot 2 的 `spring.factories` 与 Boot 3 / 4 的 `AutoConfiguration.imports` 双注册；
- 默认关闭；`aegis.id.server.enabled=true` 时要求配置非空 token；
- 提供 `GET /api/v1/scenes/{sceneId}/slots/{slotId}/next-id`；
- Token 使用常量时间比较，失败返回 401；
- ID 以字符串返回，避免跨语言 64 位精度丢失；
- `AegisIdException` 映射为 409，不伪装成通用 500；
- 注册生命周期由 `SmartLifecycle` 管理，启动注册、停止反注册；
- 注册失败会向外抛出，避免服务已可发现但注册元数据不可信。

`REMOTE` 业务客户端 SDK（`aegis-id-client`）：

- 纯 Java 8 实现，支持 Boot 2 的 `spring.factories` 和 Boot 3 / 4 的
  `AutoConfiguration.imports` 双注册。
- `AegisIdClient` 与平台内部 `AegisIdService` 分离，业务方只能取号，不能触发
  授权、安装、冻结或 epoch 提升等控制面动作。
- `nextIdWithMetadata` 返回 ID、sceneId、slotId 和服务端生成时间；
  `getIdText()` 提供 64 位 ID 的字符串形态，避免 JavaScript / Lua 精度丢失。
- 通过 `ServiceEndpointSelector` 选点，支持业务方自定义选择器，或基于
  `ServiceRegistryClient` 默认创建带失败冷却的轮询选择器。
- 默认使用 JDK `HttpURLConnection` 传输，不引入第三方 HTTP 客户端；连接和读取
  超时分离，并限制单次响应最大字节数。
- 请求 Token 通过 `X-Aegis-Server-Token` 传递。
- 服务端响应中的 ID 必须是 JSON 字符串，且 sceneId / slotId 必须与请求一致。
- 安全重试边界：`next-id` 不是幂等接口；只有请求确定未送达的连接阶段失败才
  允许换端点重试，读超时、HTTP 错误和响应校验失败均不自动重试。
- 5xx 会标记实例失败并进入冷却；4xx 通常代表配置或鉴权错误，不临时摘除实例。

`aegis-id-registry-api`：

- 纯 Java 8，无 Spring 和具体注册中心依赖；
- `ServiceInstanceInfo` 不可变实例模型，覆盖服务名、实例 ID、地址、协议、版本、
  region / zone、权重和健康状态；
- `ServiceRegistryClient` 提供 register / deregister / getInstances SPI；
- `ServiceEndpointSelector` 提供实例选择和失败标记 SPI；
- `getInstances` 不返回 null，无实例时抛出统一异常；
- 内置线程安全内存注册客户端；
- 内置带失败冷却的轮询选择器；
- 冷却 Key 使用 `serviceName + "/" + instanceId`，避免跨服务实例冲突。

详细边界见 [服务形态与注册中心适配设计](./06-service-form-and-registry-adaptation.md)。

## 已验证

最近一次全量测试：

| 模块 | 结果 |
| --- | --- |
| core | 49 个测试通过（含业务 ID 抽样对账、执行记录、场景 / 槽查询、多监听器异常隔离与任务异常隔离，以及业务报告内存存储的幂等恢复、容量淘汰和查询） |
| mybatis | 22 个 H2 集成测试通过（含严格连号事务语义、场景 / 槽查询和报告持久化） |
| redis | 6 个测试通过（含 Socket + RESP 协议测试） |
| redis-jedis | 7 个自动装配与执行器测试通过 |
| redis-lettuce | 6 个自动装配与执行器测试通过 |
| redis-redisson | 5 个自动装配与执行器测试通过 |
| spring | 编译通过 |
| spring-boot-starter | 10 个自动装配与属性绑定测试通过（含 Redis 拓扑校验、DB 对账存储、自定义存储覆盖和全量对账监听器组合） |
| drill | 6 个协议故障演练通过 |
| registry-api | 8 个测试通过 |
| server | 17 个测试通过（含 REMOTE 数据面、注册生命周期、数据源装配、MyBatis 装配和 K8s 探针） |
| client | 19 个测试通过 |
| grpc | 7 个测试通过 |
| admin | 221 个测试通过（含审批流、审批容量保护、持久化审批、持久化审计、CSV 导出、CRITICAL 自动冻结、事件中心、DB_ONLY 恢复编排、生产观测报表、观测趋势图、报表异步导出与留存清理、业务对账报告持久化 / 历史查询、Webhook 告警外发和 Web UI） |
| example | 编译通过 |

Boot 依赖矩阵验证结果：

| Matrix | 结果 |
| --- | --- |
| Spring Boot 2.7.18 + Spring Framework 5.3.31 + mybatis-spring 2.1.2 | 通过 |
| Spring Boot 3.5.16 + Spring Framework 6.2.19 + mybatis-spring 3.0.6 | 通过 |
| Spring Boot 4.2.1 + Spring Framework 7.1.1 + mybatis-spring 4.1.0 | 通过 |

矩阵命令：

```bash
mvn test
mvn -Pboot-3 test
mvn -Pboot-4 test
```

测试环境限制：

- 本机无法访问 Maven Central；Boot 3 / Boot 4 依赖通过 Aliyun 公共仓库验证。
- Lua 拆段测试通过 `InMemoryRedisScriptExecutor` 模拟；Socket 适配器通过本地
  TCP 模拟 Redis 验证 RESP 编码和解析，尚未连接真实 Redis。
- SDK class 文件仍为 Java 8；Boot 3 / Boot 4 应用进程需满足对应 Boot 版本的
  Java 运行时要求。

## 未实现

### Redis 客户端适配

内置 Socket 适配器和 Jedis / Lettuce / Redisson 的
SINGLE / CLUSTER / SENTINEL 适配器已实现。尚未提供以下场景的自动装配，
生产使用时业务方需自行实现：

```java
public interface RedisScriptExecutor {
    List<?> eval(String script, List<String> keys, List<String> args);
}
```

自定义适配器必须：

- 原样执行 `RedisScripts` 常量；
- 保持 keys 顺序；
- 不将 64 位边界转换为 double；
- 对脚本执行异常统一包装为 `AegisIdException` 或等价错误。

### Redis 客户端适配的边界

三个适配器均已覆盖普通客户端直连的 SINGLE / CLUSTER / SENTINEL 拓扑；
以下场景尚未实现：

- 代理 / 统一 Redis 网关；
- 公司统一 Redis SDK；
- 动态拓扑变更与多机房路由。

适配器只负责连接和命令传输，不改变以下边界：

- `RedisScripts` 常量必须原样执行；
- keys 顺序不得调整；
- 64 位边界不得转换为 double；
- 控制面仍以 DB 为权威，Redis 仍是可回退执行态。

### 生产部署的边界

容器与 K8s 基础能力已提供，但以下生产化增强仍未实现：

- 真实 Redis Cluster / Sentinel 的主从切换、复制延迟和旧主隔离演练；
- 自研注册中心真实适配器与注册中心断连演练；
- TLS / mTLS、公司 SSO / RBAC 和统一密钥管理；
- PVC 或本地持久卷方案的 intent 存储模板；
- 真实容器强杀、滚动发布中断和节点故障演练；
- 按公司安全基线替换 MySQL 驱动与基础镜像。

### epoch 与 DB_ONLY 编排边界

冻结 → 隔离旧入口 → 收集前沿 → 提升代次的控制面状态机已实现，并已
持久化到 `id_slot_failover_session`。DB_ONLY → NORMAL 的独立恢复编排
会话也已实现，并持久化到 `id_slot_recovery_session`。但以下能力仍未实现：

- 统一代理 / 路由开关层面的真实旧连接隔离适配器；
- 旧 owner 在网络层的批量拒绝与下线确认；
- 生产级 Redis 健康探测适配器（当前提供人工演练实现与 SPI）；
- DB_ONLY 恢复前对新 Redis bucket 的自动健康探测与路由发布校验。

注意：`promoteEpochToDbOnly` 只推进 DB 权威状态和路由审计记录。编排层
必须通过 `SlotEntryIsolationManager` 取得并验证可审计的物理隔离证据，
不能把请求体声明或人工确认默认当作旧入口已经关闭。

同理，`resumeSlotFromDbOnly` 只保证 DB 权威状态和路由记录的正确转换。
`redisReady` 与 `oldEntryStopped` 是操作前置条件，不等于平台已经物理验证
新 Redis 可用、旧 DB_ONLY 入口已关闭。生产操作必须通过统一代理、路由开关
或基础设施控制适配器取得可审计证据后再执行恢复。

### 对账与观测

核心只读对账器、结构化报告、告警监听器、可调度 Job 和 Boot 定时对账自动装配
已实现，并补充了执行记录、结果 / 差异 / 耗时指标、管理 API 查询、业务抽样
报告持久化与独立检索、生产观测报表、观测快照、趋势查询、告警评估、
报表异步导出、终态留存清理、Web UI 趋势图和手动告警外发。尚未实现：

- 告警评估后的自动通知编排（当前为手动外发）；
- Runbook 时间线页面和业务补偿工单的自动编排。

### 管理后台 UI 与生产级权限

最小管理控制面 HTTP API 和内置单页 Web UI 已实现。产品级管理后台仍需补齐：

- 公司 SSO / RBAC 的具体适配（安全 SPI 已提供）；
- 公司统一审批平台的接入适配（内置审批 API 与存储 SPI 已提供）；
- 异步审计导出任务（生产 / 业务报表异步导出已实现）；
- 批量巡检和告警工作台；
- 更细粒度的分步向导、时间线展示和更多高危动作的审批编排。

### 严格连号

`STRICT_CONTIGUOUS` 独立串行链路已实现，包含独立序列表、事务绑定发号和通用号段路径隔离。
尚未实现的是业务事务模板封装、严格连号专属接入向导和控制台页面。

### 服务形态与注册中心适配

`LOCAL` SDK 内嵌模式、最小 `REMOTE` HTTP 数据面和注册中心中性 SPI 已实现；
以下能力仍未实现：

- REMOTE 客户端 SDK；
- gRPC TLS / mTLS 生产加固；
- 自研注册中心适配模块；
- Nacos / Eureka / Consul 等第三方注册中心适配；
- 注册中心断连、实例摘除和服务优雅下线的完整演练。

实现原则：

- 注册中心只影响服务发现，不影响 ID 唯一性；
- `epoch`、`route_version`、owner 和授权边界仍以 DB 为权威；
- 适配代码不得进入 `aegis-id-core`、`aegis-id-mybatis`、`aegis-id-redis`；
- `LOCAL` 模式不得因注册中心故障停止消费 JVM 已缓冲号段。

### 故障注入

协议级确定性演练已进入 CI，覆盖 DB / Redis 响应丢失、Redis 状态回退、
重启恢复、并发补段和 sequence 容量上限。尚未完成真实基础设施演练：

- 真实 DB 提交但响应丢失、主从切换和连接池异常；
- 真实 Redis 写成功但响应丢失、主从切换、复制延迟与旧主复活；
- 容器强杀、网络分区和全量实例同时补段；
- 槽迁移中途宕机；
- 严格连号链路不可用。

## 上线前必须完成

1. 为 Jedis / Lettuce / Redisson 适配器补充真实 Redis 压测和代理拓扑支持。
2. 用真实 Redis Cluster / Sentinel 验证 Lua 脚本、hash tag、拓扑重定向和主从切换。
3. 接入真实入口隔离适配器，并完成 DB_ONLY 恢复 NORMAL 的完整编排与演练。
4. 为生产观测报表补齐趋势分析。
5. 在真实 DB / Redis / 容器环境完成上述故障注入演练。
6. 明确业务表唯一索引兜底和重复 ID 补偿流程。
7. 将 Boot 2 / 3 / 4 矩阵纳入 CI，持续覆盖新补丁版本。
8. 管理后台完成 SSO / RBAC、公司审批平台适配、资源级隔离和异步审计导出能力。

在这些项完成前，当前版本的定位是协议验证和集成开发基线。
