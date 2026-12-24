# Aegis ID

Aegis ID 是基于 Leaf-segment 号段思想的自研分布式发号器工程基线。当前版本目标是先落地可测试的协议骨架，而不是宣称生产完备。

## 仓库信息

- GitHub 组织：[meepio-labs](https://github.com/meepio-labs)
- 仓库地址：[meepio-labs/aegis-id](https://github.com/meepio-labs/aegis-id)
- 默认分支：`main`
- 合并策略：`main` 受分支保护，禁止直接推送、强推和删除；所有变更必须通过
  Pull Request，至少获得 1 个批准并解决全部会话后才能合并
- 贡献流程：见 [CONTRIBUTING.md](CONTRIBUTING.md)
- 安全问题：见 [SECURITY.md](SECURITY.md)
- 使用支持：见 [SUPPORT.md](SUPPORT.md)

## 方案定位

当前实现的通用模式为 `UNIQUE_TREND`：

- DB 保存场景、槽、授权边界、代次、路由和控制审计，是权威状态。
- Redis 只在 DB 已授权范围内原子拆小批，可回退，必须受 epoch / route_version 约束。
- JVM 使用 current/next 双缓冲本地发号。
- `range_id` 和 `alloc_id` 均由发起方生成；两者都会在请求目标存储前先落本地文件。
- DB 授权超时后复用原 `range_id`；Redis 领取超时后复用原 `alloc_id`。
- 重启后恢复未确认意图，但恢复出的旧批次不重新消费。
- 不确定区间按永久跳号处理；异步 Redis 主从切换检测前存在显式重复窗口，由业务唯一索引兜底。

`STRICT_CONTIGUOUS` 是冻结的产品模式，已提供独立串行链路：严格连号编号必须
在业务数据库事务内分配，事务回滚时序列推进同步回滚；权威不可用时直接失败，
不降级到 Redis 或普通号段路径。

## 模块

| 模块 | 说明 |
| --- | --- |
| `aegis-id-core` | 纯 Java 8 核心域、ID 编码、内存实现、分层服务和本地 range / alloc 意图文件 |
| `aegis-id-drill` | 协议级确定性故障演练：DB / Redis 响应丢失、Redis 回退、重启恢复、并发补段和序列耗尽 |
| `aegis-id-mybatis` | MyBatis DB 权威实现，附 H2 / MySQL DDL |
| `aegis-id-redis` | Redis Lua 原子 install / allocate / get，内置 Socket + RESP 最小执行器，并支持自定义客户端适配 |
| `aegis-id-redis-jedis` | Jedis 适配器，支持单机 / Cluster / Sentinel，自动复用宿主连接资源 |
| `aegis-id-redis-lettuce` | Lettuce 适配器，支持单机 / Cluster / Sentinel，自动复用宿主连接资源 |
| `aegis-id-redis-redisson` | Redisson 适配器，支持单机 / Cluster / Sentinel，自动复用宿主连接资源 |
| `aegis-id-spring` | 纯 Spring 装配 |
| `aegis-id-spring-boot-starter` | Spring Boot 2 / 3 / 4 自动装配 |
| `aegis-id-registry-api` | 注册中心中性 SPI：实例模型、注册客户端、端点选择器和内存 / 轮询实现 |
| `aegis-id-server` | 可独立部署的 REMOTE HTTP 数据面服务，内置 JDBC / MyBatis / Jedis 装配与 K8s 探针端点，并支持注册到自定义注册中心 |
| `aegis-id-client` | REMOTE 业务客户端 SDK：服务发现选点、HTTP 传输、严格响应解析和安全重试 |
| `aegis-id-grpc` | 可选 gRPC 数据面：独立 proto、服务端自动装配、客户端自动装配与协议测试 |
| `aegis-id-admin` | 管理控制面 HTTP API 与内置单页 Web UI：场景 / 槽查询、严格连号状态查询、冻结 / 恢复、DB_ONLY 提升 / 受控切换 / 受控恢复、只读对账、业务 ID 抽样对账与历史报告检索、CRITICAL 定时对账自动冻结、P0 事件中心、内置审批流、持久化操作审计、审计导出、生产 / 业务报表异步导出、观测趋势图和 Webhook 告警外发 |
| `aegis-id-example` | 内存模式示例应用 |

## 兼容性

| 环境 | 状态 |
| --- | --- |
| Java 8 | 编译目标为 `release=8` |
| Spring Framework 5 / 6 / 7 | 已通过当前测试矩阵 |
| Spring Boot 2.7.18 | 已通过全量测试矩阵 |
| Spring Boot 3.5.16 | 已通过全量测试矩阵 |
| Spring Boot 4.2.1 | 已通过全量测试矩阵 |

Spring / Boot 相关依赖均为 `provided` 或 `optional`，业务方可以选择自己的 Boot 主版本和 Redis 客户端。

验证 Boot 3 / Boot 4 时可以切换 Maven profile：

```bash
mvn -Pboot-3 test
mvn -Pboot-4 test
```

注意：SDK 自身始终按 Java 8 class 文件输出；Boot 3 / Boot 4 应用进程仍需满足
对应 Spring Boot 版本的最低 Java 运行时要求。

## 生产部署

数据面提供默认 Java 8 Docker 镜像、K8s Deployment / Service / ConfigMap /
PDB、内置 startup / liveness / readiness 探针端点、graceful shutdown 与排水
配置：

```bash
docker build -t ghcr.io/meepio-labs/aegis-id:0.1.0 .
kubectl apply -k deploy/kubernetes
```

生产必须将 `AEGIS_ID_BACKEND` 覆盖为 `MYBATIS_REDIS`，并通过 Secret 注入
MySQL、Redis 和数据面 Token。liveness 只反映进程状态，readiness 才叠加
Aegis ID 依赖只读探测，避免 DB / Redis 抖动触发重启风暴。完整边界见
[生产部署指南](docs/08-production-deployment.md)。

## 协议级故障演练

`aegis-id-drill` 提供确定性故障注入工具和可重复测试，不依赖真实 DB / Redis：

| 演练 | 验证目标 |
| --- | --- |
| DB authorize 已提交但响应丢失 | `range_id` 标记 UNCERTAIN，重试幂等返回原授权，不二次推进边界 |
| Redis allocate 已写入但响应丢失 | `alloc_id` 标记 UNCERTAIN，重试命中原区间，cursor 不重复推进 |
| JVM 崩溃后重启 | 恢复未确认 alloc，只做审计；旧批次不重新进入本地 buffer |
| Redis 主从回退 | 对账发现 OBSERVED alloc 缺失；冻结并提升 epoch，不刷新旧状态重新领号 |
| 多实例并发补段 | 原子拆段保证 ID 不重叠；允许双缓冲预取产生尾部跳号 |
| sequence 接近容量上限 | 授权与拆层停止，不回绕到 0 |

运行演练：

```bash
mvn -pl aegis-id-drill test
```

该模块验证的是协议与状态机边界；真实 DB 超时、Redis 主从切换、容器强杀、
网络分区和槽迁移中断仍需要在集成环境执行专项演练。

## 快速开始：MEMORY

```yaml
aegis:
  id:
    backend: MEMORY
    mode: UNIQUE_TREND
    layout: V1_SLOT8_SEQ55
    initial-local-seq: 0
    owner-app: demo
```

注入 `AegisIdService` 后：

```java
AegisIdService service = ...;
service.createScene("order", IdMode.UNIQUE_TREND,
        IdLayout.V1_SLOT8_SEQ55, 0L, "demo-app");
service.createSlot("order", 3, 1L, 1L, "demo-owner");
service.authorize("order", 3, "range-001", 100000L,
        "demo-owner", "range-001:demo-owner");

long id = service.nextId("order", 3);
```

## 快速开始：MYBATIS_REDIS

配置：

```yaml
aegis:
  id:
    backend: MYBATIS_REDIS
    mode: UNIQUE_TREND
    layout: V1_SLOT8_SEQ55
    consumer: demo-app-instance-1
    alloc-batch-size: 1000
    intent-directory: /var/lib/demo/aegis-id-intents
    redis:
      client: socket
      host: 127.0.0.1
      port: 6379
      password: secret
      database: 0
      connect-timeout-millis: 2000
      read-timeout-millis: 2000
      pool:
        max-total: 64
        max-idle: 16
        min-idle: 1
```

该模式需要业务应用提供：

1. `DataSource`、`SqlSessionTemplate`、`PlatformTransactionManager`
2. `aegis-id-mybatis`、`aegis-id-redis`、`mybatis`、`mybatis-spring`、`spring-jdbc`、`spring-tx`

如果 classpath 上存在 `aegis-id-redis` 且业务没有定义 `RedisScriptExecutor` Bean，
starter 会按 `aegis.id.redis.*` 创建内置 `SocketRedisScriptExecutor`。它支持单机
Redis、AUTH、SELECT 和超时配置，但每次执行使用短连接，不支持连接池、Cluster 和
Sentinel，只适合最小集成和低频验证。

生产环境建议优先复用宿主已有的 Jedis / Lettuce / Redisson 连接；接入代理、
统一 Redis 网关或公司统一 SDK 时，仍应提供自定义 `RedisScriptExecutor` Bean。

### Redis 客户端选择

`aegis.id.redis.client` 决定自动创建的执行器：

| 取值 | 自动创建内容 | 适用场景 |
| --- | --- | --- |
| `socket` | 内置短连接 `SocketRedisScriptExecutor` | 最小集成、低频验证、无第三方 Redis 客户端依赖 |
| `jedis` | `JedisPool` / `JedisSentinelPool` / `JedisCluster` + `JedisRedisScriptExecutor` | 已使用或接受 Jedis 的单机、Cluster、Sentinel |
| `lettuce` | `RedisClient` / `RedisClusterClient` / 连接 + `LettuceRedisScriptExecutor` | 已使用或接受 Lettuce / Netty 的单机、Cluster、Sentinel |
| `redisson` | `RedissonClient` + `RedissonRedisScriptExecutor` | 已使用或接受 Redisson 连接管理的单机、Cluster、Sentinel |

连接池参数：

```yaml
aegis:
  id:
    redis:
      client: jedis
      host: 127.0.0.1
      port: 6379
      pool:
        max-total: 64
        max-idle: 16
        min-idle: 1
```

连接池字段对不同客户端的生效范围不同：Jedis 使用全部字段；Redisson 使用
`max-total` 和 `min-idle`；Lettuce 默认使用共享单连接，不消费连接池配置。

使用示例：

```xml
<dependency>
    <groupId>com.meepio.middleware</groupId>
    <artifactId>aegis-id-redis-jedis</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

```xml
<dependency>
    <groupId>com.meepio.middleware</groupId>
    <artifactId>aegis-id-redis-lettuce</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

```xml
<dependency>
    <groupId>com.meepio.middleware</groupId>
    <artifactId>aegis-id-redis-redisson</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

选择 `jedis / lettuce / redisson` 时必须引入对应适配器模块。自定义
`RedisScriptExecutor` Bean 仍然优先，宿主已有的 `JedisPool`、
`RedisCommands` 或 `RScript` 也会被优先复用，避免重复建连。

### Redis 拓扑配置

单机模式保持原有 `host + port` 配置，默认 `topology=single`。

Redis Cluster：

```yaml
aegis:
  id:
    redis:
      client: jedis
      topology: cluster
      nodes:
        - redis-cluster-1.middleware.svc.cluster.local:6379
        - redis-cluster-2.middleware.svc.cluster.local:6379
      database: 0
      cluster-max-attempts: 5
```

Redis Sentinel：

```yaml
aegis:
  id:
    redis:
      client: lettuce
      topology: sentinel
      nodes:
        - redis-sentinel-1.middleware.svc.cluster.local:26379
        - redis-sentinel-2.middleware.svc.cluster.local:26379
      sentinel-master: aegis-id-master
      sentinel-password: sentinel-secret
      password: redis-secret
      database: 0
```

配置规则：

- `socket` 客户端只支持 `single`；
- Cluster 的 `database` 必须为 `0`；
- Cluster 的 `nodes` 是种子节点，客户端会继续发现完整拓扑；
- Sentinel 的 `nodes` 是哨兵地址，master 由 `sentinel-master` 指定；
- `password` 用于 Redis 数据节点，`sentinel-password` 用于启用 ACL 的哨兵进程；
- state 与 alloc key 使用同一个槽级 hash tag，Cluster 下会落在同一个 slot，
  Lua 仍保持原子执行。

适配器只负责连接与传输，不改写 `RedisScripts` 常量，也不改变 DB / Redis
的正确性边界。代理、统一 Redis 网关和公司统一 SDK 仍建议提供自定义
`RedisScriptExecutor`。真实 Redis Cluster / Sentinel 的主从切换、复制延迟和
旧主隔离演练尚未完成，不能仅凭客户端拓扑支持宣称绝对不重复。

## 运行观测与优雅调度

starter 预留了三类微服务基础能力，均按可选依赖装配，不会强制业务引入
Actuator 或 Micrometer。

### 健康检查

宿主应用引入健康端点依赖后，starter 会注册 `aegisId` `HealthIndicator`。
Boot 2 / Boot 3 使用 `spring-boot-actuator`；Boot 4 使用新的
`spring-boot-health` 模块。starter 会按 classpath 自动选择适配器。
健康检查只读，不会调用 `nextId` 消耗号码。

```yaml
aegis:
  id:
    health:
      enabled: true
      scene-id: order
      slot-id: 3
```

配置目标后会读取 DB 场景、槽状态和 Redis 安装状态；`FROZEN` / `CLOSED`
返回 `OUT_OF_SERVICE`，读取异常返回 `DOWN`。未配置目标时返回进程装配信息，
适合本地开发；生产 readiness 建议配置真实目标。

### Micrometer 指标

宿主应用提供 `MeterRegistry` 后，`AegisIdService` 会自动被装饰为带指标代理：

| 指标 | 语义 |
| --- | --- |
| `aegis.id.next.result`，`result=success/error` | 本地 `nextId` 成功 / 失败次数 |
| `aegis.id.next.duration` | 本地 `nextId` 耗时分布 |
| `aegis.id.reconciliation.result`，`result=healthy/warn/critical/error` | 对账执行成功且健康 / 有 WARN / 有 CRITICAL / 执行失败的次数 |
| `aegis.id.reconciliation.issues`，`severity=INFO/WARN/CRITICAL` | 结构化对账差异数量 |
| `aegis.id.reconciliation.duration` | 单次 scene + slot 对账耗时 |

`nextId` 指标只包裹热路径，管理面低频接口不额外埋点，避免稀释发号链路数据。
对账指标区分「执行成功但发现 CRITICAL」和「DB / Redis 读取失败」：前者记为
`critical`，后者记为 `error`，不能都归为失败。

### 定时对账

定时对账默认关闭，只在少量控制面实例显式开启，避免所有业务实例重复扫描同一
scene + slot：

```yaml
aegis:
  id:
    reconciliation:
      enabled: true
      initial-delay-millis: 30000
      period-millis: 60000
      report-capacity: 1000
      targets:
        - scene-id: order
          slot-id: 3
```

调度由 `SmartLifecycle` 管理：容器刷新完成后启动，关闭时先取消后续任务，再
关闭线程池。对账器本身保持只读；当应用同时启用 `aegis-id-admin` 和定时对账，
且 `aegis.id.admin.auto-freeze.enabled=true`（默认 true）时，`ReconciliationJob`
会把 CRITICAL 报告广播给自动冻结监听器：

1. 读取 DB 权威槽状态；
2. 槽已是 `FROZEN` 则跳过，避免重复递增 version；
3. 尝试写入 `AUTO_FREEZE_SLOT` 的 `SUBMITTED` 审计；
4. 执行 `freezeSlot` 止血；
5. 写入 `SUCCESS / FAILED` 终态审计。

自动冻结是安全止血动作，不需要审批；恢复 `NORMAL` 和提升 `DB_ONLY` 仍必须
人工审批。`SUBMITTED` 审计失败不会阻断冻结，但异常会继续向外抛出，保证审计
故障可见。对账执行失败、手动 `POST /api/reconciliations` 和业务抽样对账都不
自动冻结。

每次执行会生成带 `reportId` 的执行记录，包含开始 / 结束时间、状态、差异数量
和结构化差异；默认保存在容量为 1000 的内存环形缓冲中。该记录是观测值，不是
DB 权威状态，重启后会丢失，生产长期留存需要替换为持久化存储。

## 管理控制面 API

`aegis-id-admin` 提供最小控制面，默认关闭。业务应用引入该模块并已有
`AegisIdService` Bean 后，可以显式开启：

```yaml
aegis:
  id:
    admin:
      enabled: true
      token: change-me
      security:
        mode: TOKEN
        operator-id: local-admin
        operator-name: Local Admin
        role: ADMIN
        source-type: LOCAL_TOKEN
      audit-capacity: 500
      approval-capacity: 1000
      reconciliation-capacity: 1000
      ui:
        enabled: true
      incident:
        enabled: true
        capacity: 1000
      auto-freeze:
        enabled: true
      observation:
        monitor-enabled: true
        monitor-interval-millis: 60000
        history-limit: 1000
        snapshot-capacity: 10000
        alert-dedup-window-millis: 300000
        recovery-slow-after-millis: 900000
        alert-on-data-source-missing: false
        stall-warning-after-millis: 300000
        capacity-warn-percent: 70
        capacity-critical-percent: 90
      alert-notification:
        enabled: true
        connect-timeout-millis: 3000
        read-timeout-millis: 5000
        channels:
          - id: oncall-webhook
            url: https://im.example.com/webhook
            secret-header: X-Aegis-Webhook-Token
            secret-value: ${WEBHOOK_TOKEN}
            enabled: true
            minimum-severity: P2
```

所有请求必须携带：

```text
X-Aegis-Admin-Token: change-me
```

默认 `TOKEN` 模式会把静态 Token 映射为 `local-admin`，并按 `ADMIN` 角色授权。
该模式保持旧版本“正确 Token 可执行全部已实现动作”的兼容行为。生产或公司
统一登录环境应切换 `aegis.id.admin.security.mode=EXTERNAL`，并提供自定义
`AdminSecurityManager` Bean：

```java
@Bean
public AdminSecurityManager adminSecurityManager() {
    return new AdminSecurityManager() {
        @Override
        public AdminPrincipal authenticate(String credential) {
            // 解析公司 SSO ticket / 会话 ID，校验账号状态和强制下线。
            return companySsoAdapter.authenticate(credential);
        }

        @Override
        public void requirePermission(AdminPrincipal principal,
                AdminPermission permission) {
            companyRbacAdapter.requirePermission(principal, permission);
        }
    };
}
```

`EXTERNAL` 模式不要求静态 Token，但如果没有安全管理器 Bean，应用启动会失败；
不会静默退回无鉴权。内置能力权限包括场景读写、槽读写、冻结、恢复、
DB_ONLY 提升、审批查询 / 发起 / 决策、range / alloc / 对账 / 审计查询 /
审计导出、生产报表、观测趋势、告警评估、事件查询 / 接手 / 关闭。内置
`VIEWER / ONCALL / OPERATOR / ADMIN / AUDITOR` 角色只是权限打包，公司 RBAC
可以在自定义安全管理器中
直接判断权限点。

### 生产观测报表

`GET /api/observation/report` 提供只读值班视图，支持 `sceneId` 精确过滤和
`limit` 历史条数（默认 100，范围 1～1000）。报表不修改任何状态，也不写
审计；权限为 `OBSERVATION_REPORT_READ`。

报表聚合五类信息：

- **重复**：把业务样本重复、业务键重复、DB 活动区间重叠等稳定错误码归为
  已确认重复；Redis epoch / route 回退和 alloc 不一致只列为疑似风险，不能
  在报表里自动升级为已确认。
- **跳号**：读取 `PROMOTED` 故障切换会话，按
  `safeAuthorizedEnd - dbAuthorizedEnd` 估算永久废弃尾部；这是上界观测值，
  不是可以回收的区间。
- **停滞**：按最新对账记录判断缺证据、失败、过期；CLOSED 场景不参与
  freshness 检查。默认 5 分钟无成功对账输出 STALE。
- **恢复延迟**：统计 DB_ONLY 恢复会话的执行中、成功、取消、失败与耗时。
- **容量**：`maxSequence + 1` 为容量，`max(initialLocalSeq, currentSeq,
  authorizedEnd)` 为已消耗，符合“预占即消耗”原则；达到阈值输出
  WARNING / CRITICAL，超容量强制 CRITICAL。

对账报告、故障切换会话和恢复会话存储都是可选证据源。任一存储未装配时，
报表会在响应顶部标记对应 `historyAvailable=false`，不会静默假设没有事件。

### 观测趋势与告警评估

观测调度器按固定周期执行：

```text
生成 ObservationReport
→ 转换为 ObservationSnapshot
→ 持久化快照（幂等 ID，容量满拒绝写入）
→ 评估告警阈值
→ 创建或复用事件
```

快照表为 `id_observation_snapshot`。它只保存汇总指标，不保存完整差异明细；
趋势页用于定位异常窗口，复盘仍应读取完整报表或导出证据。内存实现容量满时
拒绝新快照，不淘汰历史；有 MyBatis 基础设施时自动持久化到 DB。

`GET /api/observation/trend` 查询快照趋势，支持 `sceneId`、`fromMillis`、
`toMillis`、`bucketMillis` 和 `limit`。时间窗口为左闭右开，默认最近 24 小时、
5 分钟一个桶。每个桶同时输出 latest 快照和各类风险峰值，避免瞬时异常被
后续恢复掩盖。权限为 `OBSERVATION_TREND_READ`。

`dataComplete=false` 表示窗口内至少一个快照缺少对账、故障切换或恢复历史。
这只能说明趋势证据不完整，不能把空点或低风险值解释为健康。空窗口会返回
空 `points`，不会伪造全零数据。

`POST /api/observation/alerts/evaluate` 手动评估告警，必须携带 `reason`。
权限为 `OBSERVATION_ALERT_EVALUATE`。该接口只生成或复用事件并写
`SUBMITTED → SUCCESS / FAILED` 审计，不会冻结槽、提升 epoch 或执行恢复。

`POST /api/observation/alerts/{eventId}/notify?reason=...` 手动外发已落库的
观测告警。权限为 `OBSERVATION_ALERT_NOTIFY`。该接口要求事件中心和
`aegis.id.admin.alert-notification` 同时可用；未启用或配置不完整时返回
503，事件不存在时返回 404。通知是事件落库后的旁路动作，不会修改事件状态，
也不会冻结槽、提升 epoch 或执行恢复。

通知通道配置项如下：

| 配置 | 说明 |
| --- | --- |
| `enabled` | 是否启用通知服务；默认 false，避免误向外部系统发送生产信息 |
| `connect-timeout-millis` | Webhook 连接超时；默认 3000，必须为正数 |
| `read-timeout-millis` | Webhook 读取超时；默认 5000，必须为正数 |
| `channels[].id` | 通道唯一标识，用于审计和排障 |
| `channels[].url` | 仅允许 HTTP / HTTPS 的 Webhook 地址 |
| `channels[].secret-header` | 可选自定义安全头名称，必须与 `secret-value` 成对出现 |
| `channels[].secret-value` | 可选安全头值；生产建议由密钥系统注入 |
| `channels[].enabled` | 是否启用该通道；可用于临时停用但保留配置 |
| `channels[].minimum-severity` | 通道级别阈值；P0 只收 P0，P2 收 P0/P1/P2 |

默认 Webhook 客户端基于 JDK `HttpURLConnection`，不引入运行期 JSON 依赖。
宿主可以提供自定义 `ObservationWebhookClient` Bean 覆盖默认实现。单个
通道失败会返回该通道的 FAILED 结果，不会阻断其他通道；但只要有一个通道
失败，通知操作审计会记录 FAILED。当前版本仅提供手动外发，监控评估后
自动广播通知尚未实现。

告警规则包括：

| 规则 | 级别 |
| --- | --- |
| 已确认重复 | P0 |
| 疑似重复风险 | P1 |
| 槽位停滞 | P1 |
| 容量 CRITICAL / 超容量 | P1 |
| 容量 WARNING | P2 |
| DB_ONLY 恢复超时 | P2 |
| 观测数据源缺失（可选） | P2 |

同一规则的重复评估在 `alert-dedup-window-millis` 内复用事件；NORMAL 容量
不会创建告警。告警影响控制属于 SLA 配套能力，不会消除异步 Redis 故障窗口。

### 报表异步导出

生产报表和业务对账报告支持异步 CSV 导出，避免在同步 HTTP 请求里生成大报告。
提交任务必须填写 `reason`，请求人由服务端认证主体写入，不能从请求体伪造。

导出类型：

- `OBSERVATION`：导出生产观测报表，支持 `sceneId` 与 `historyLimit`；
- `BUSINESS_SUMMARY`：导出业务抽样对账报告摘要列表，支持 `sceneId` 与
  `historyLimit`；
- `BUSINESS_DETAIL`：导出单个业务报告的差异明细，必须携带 `targetReportId`。

`historyLimit` 默认 100，范围 1～1000。任务状态机为：

```text
PENDING → RUNNING → SUCCESS
PENDING / RUNNING → FAILED
```

提交接口的 `SUCCESS` 只表示任务已受理并持久化，CSV 是否生成必须继续查询任务
状态。执行线程使用单线程顺序处理，避免多个导出任务同时扫描历史存储；任务
失败会保留 `errorMessage`，不会返回半成品 CSV。

API：

```text
POST /api/report-exports
GET  /api/report-exports
GET  /api/report-exports/{taskId}
GET  /api/report-exports/{taskId}/content
```

权限为 `REPORT_EXPORT_SUBMIT` / `REPORT_EXPORT_READ`。默认 `OPERATOR` 和
`AUDITOR` 可提交并查询导出，`VIEWER` 和 `ONCALL` 不能导出；`ADMIN` 自动具备
全部权限。只有 `SUCCESS` 任务能下载内容，下载响应为 UTF-8 CSV。

导出任务是审计证据，不是长期报表仓库。默认终态任务保留 90 天，可通过
`aegis.id.admin.report-export.retention-millis` 调整；留存清理只删除超过保留
期的 `SUCCESS / FAILED` 任务，不清理 `PENDING / RUNNING`。有 MyBatis 基础设施
时任务写入 `id_report_export_task`，无 DB 会话时退回容量受控的内存实现，容量
满时拒绝新任务而不是淘汰历史证据。

当前提供的能力：

| 类型 | API |
| --- | --- |
| 查询 | 场景、槽、range 授权、alloc 观测、审计列表和单条审计 |
| 观测 | 重复 / 跳号 / 停滞 / 恢复延迟 / 容量生产报表 |
| 场景操作 | 创建场景、创建槽、关闭场景 |
| 槽操作 | 冻结、恢复、提升 DB_ONLY |
| 对账 | 单槽只读对账、业务 ID 抽样对账、最近执行记录列表、单条执行记录详情、业务抽样报告历史列表与详情 |
| 审计 | 审计列表、单条审计详情、CSV 导出 |
| 报表导出 | 生产观测报表、业务报告摘要 / 明细异步导出与留存查询 |
| 审批 | 审批提交、通过、拒绝、撤销、单条查询、列表查询 |
| 事件 | 事件列表、事件详情、值班接手、事件关闭 |

### 内置 Web UI

启用管理控制面后，浏览器访问 `/console` 即可使用内置单页控制台。页面覆盖：

- 场景 / 槽位查询；
- 手动对账与对账报告详情；
- CRITICAL 事件接手 / 关闭；
- 审批创建、通过、拒绝和撤销；
- DB_ONLY 受控切换和受控恢复会话；
- 重复 / 跳号 / 停滞 / 恢复延迟 / 容量生产报表；
- 生产观测报表与业务报告的异步导出任务查询、CSV 下载；
- 审计列表与 CSV 导出；
- 原生 API 调试入口。

Web UI 默认开启，可通过 `aegis.id.admin.ui.enabled=false` 只保留 API。页面
本身不保存服务端权威状态；所有数据请求仍携带 `X-Aegis-Admin-Token` 或
宿主 SSO 凭据，并由 `AdminSecurityManager` 在服务端完成认证和授权。浏览器
中的管理凭据仅保存在 `sessionStorage`，关闭标签页后即失效。

### 内置审批流

当前内置审批流覆盖已经实现的高危动作：`CREATE_SCENE`、`RESUME_SLOT`、
`CLOSE_SCENE` 和 `PROMOTE_DB_ONLY`。审批单状态为：

```text
PENDING → APPROVED → CONSUMED
PENDING → REJECTED
PENDING → CANCELED
```

执行协议：

1. 发起人调用 `POST /api/approvals` 创建审批单。审批单必须包含
   `operationType`、`sceneId`、`slotId`（槽级操作必填）、`reason` 和
   `targetSnapshot`；`targetSnapshot` 是事后解释目标状态的证据。
2. 另一个主体调用 approve / reject。发起人不能审批自己的申请。
3. 审批通过后，发起人执行原高危请求，并携带同一个 `approvalId`。
4. 控制面在执行底层动作前消费审批单，校验操作类型、场景、槽和发起人。
5. `APPROVED -> CONSUMED` 只能成功一次；审批单不能复用。
6. 底层动作失败时审批单保持 `CONSUMED`，如需重试必须重新申请。
7. 发起人只能撤销 `PENDING` 审批单；REJECTED / CANCELED / CONSUMED 是终态证据。

审批 API：

```text
POST /api/approvals
POST /api/approvals/{approvalId}/approve
POST /api/approvals/{approvalId}/reject
POST /api/approvals/{approvalId}/cancel
GET  /api/approvals/{approvalId}
GET  /api/approvals
```

权限拆分为 `APPROVAL_READ`、`APPROVAL_REQUEST` 和 `APPROVAL_DECIDE`。
`ONCALL` 只能查看和发起，`OPERATOR` / `ADMIN` 才能决策；这保证“发起”和
“审批”至少由两个不同主体完成。

有 MyBatis 基础设施时，审批记录自动持久化到 `id_admin_approval_record`；
没有 DB 会话时退回容量受控的内存实现，只适合本地演示。生产环境建议
使用 MyBatis 实现，或通过 `AdminApprovalStore` SPI 接入公司统一审批平台。

### 审计持久化与导出

当宿主提供 `SqlSessionTemplate` 与 `PlatformTransactionManager` 时，
`aegis-id-admin` 自动使用 `MyBatisAdminAuditRecorder`，把同一
`operationId` 的 `SUBMITTED / SUCCESS / FAILED` 快照追加写入
`id_admin_audit_record`。表主键为 `(operation_id, record_seq)`，历史快照
不可覆盖；查询接口只返回每个操作的最新快照。缺少 MyBatis 基础设施时，
自动装配退回容量受控的内存实现，用于本地开发。

审计导出接口为：

```text
POST /api/audits/exports
```

请求支持 `sceneId`、`slotId`、`operationType`、`operator`、`status`、
`fromTimestampMillis`、`toTimestampMillis` 和 `limit` 过滤。`limit` 默认
1000、上限 10000；单次导出为同步 CSV 响应，不落盘、不生成后台任务。导出
需要独立的 `AUDIT_EXPORT` 权限；导出动作自身也会记录
`SUBMITTED → SUCCESS / FAILED` 审计。

### 业务 ID 抽样对账

平台无法预知每个业务表的结构，因此业务落库抽样对账采用 SPI 方式接入。
宿主应用实现 `BusinessIdSampleReader`，按稳定顺序从业务库或旁路只读数据源
返回有限样本；平台只做只读校验，不会修改业务数据和发号状态。

```java
@Bean
public BusinessIdSampleReader businessIdSampleReader() {
    // sourceName 应稳定标识采样来源；
    // readSamples 只做只读查询，必须限制返回数量且不允许返回 null。
    return new OrderTableIdSampleReader();
}
```

装配 reader 后可调用 `POST /api/business-reconciliations`。请求必须携带
`sceneId`、`sampleLimit` 和操作原因；`sampleLimit` 为 1～10000。对账器会
校验样本场景、重复 ID、重复业务键、ID 槽位编码、sequence 边界、range 授权、
alloc 观测和严格连号 currentSeq。`UNIQUE_TREND` 场景要求样本能被 DB 授权与
alloc 观测解释；`STRICT_CONTIGUOUS` 场景要求 `slot=0`，且 sequence 小于
严格序列当前值。

该接口同样保持只读。当前业务抽样报告只在响应中返回并写入操作审计，不会写入
单槽对账执行历史表；报告摘要与差异明细会写入
`id_business_reconciliation_report` / `id_business_reconciliation_issue`，
并可通过以下接口独立检索：

```text
GET /api/business-reconciliations
GET /api/business-reconciliations/{reportId}
```

业务抽样报告是事后审计证据，不代表槽位实时状态；发现 CRITICAL 也不会自动
冻结槽或提升 epoch。

### CRITICAL 事件中心

定时对账发现 CRITICAL 时，除自动冻结相关槽外，还会创建一条 P0 管理事件。
事件先落库，再尽力联动外部工单；事件服务不执行恢复动作，也不会绕过审批。

事件幂等键为来源指纹：

```text
SHA-256("RECONCILIATION|" + sceneId + "|" + slotId + "|" + checkedAtMillis)
```

同一份 CRITICAL 对账报告重放时返回原事件，不会重复创建 P0 事件。推荐动作
按稳定错误码生成：

| CRITICAL 类型 | 推荐 |
| --- | --- |
| DB 权威差异 | `MANUAL_REVIEW` |
| Redis 执行态差异 | `PROMOTE_DB_ONLY` |
| 其他可解释差异 | `RESUME_SLOT` |

推荐动作只是恢复审批建议。真实恢复仍必须读取实时权威状态，完成入口隔离、
审批单创建和高危操作二次确认。

事件状态机为：

```text
OPEN → PROCESSING → CLOSED
```

API：

```text
GET  /api/incidents
GET  /api/incidents/{eventId}
POST /api/incidents/{eventId}/acknowledge
POST /api/incidents/{eventId}/close
```

列表支持 `limit`（1～1000）、`sceneId`、`slotId`、`status`、`severity`、
`sourceType` 过滤。接手和关闭需要填写 reason，并分别要求 `INCIDENT_ACK`、
`INCIDENT_RESOLVE` 权限。操作会记录
`SUBMITTED → SUCCESS / FAILED` 审计。

事件存储支持 `AdminIncidentStore` SPI。有 MyBatis 基础设施时自动写入
`id_admin_incident_record`，`source_fingerprint` 有唯一约束；没有 DB 会话时
退回容量受控的内存实现，容量满时拒绝新事件而不是淘汰 P0 证据。外部工单
联动通过 `AdminIncidentTicketPublisher` SPI 接入；发布失败会把工单状态记为
`FAILED`，同一事件重放时可补发，事件关闭后不再补发。

高危操作有显式防护：创建必须确认 SLA；创建、恢复、关闭和 DB_ONLY 提升要求
已通过且未被消费的内置审批单 `approvalId`；恢复、关闭和 DB_ONLY 提升还要求
`approved` 与精确 `confirmText`；DB_ONLY 提升必须确认旧入口已隔离，并携带
`expectedEpoch` 和安全前沿。写操作会记录 `SUBMITTED / SUCCESS / FAILED` 审计。
审计中的 operator 和 principalSource 来自服务端认证主体；请求体中的
`operator` 字段已废弃，不再参与权限判断，也不能伪造审计操作人。写权限不足
会返回 403，并记录 `ACCESS_DENIED:<PERMISSION>` 审计。

操作审计在有 MyBatis 基础设施的应用中自动持久化；没有 DB 会话的应用会退回
内存环形缓冲，只适合演示和最小运维，生产必须提供 DB 基础设施或自定义
`AdminAuditRecorder`。对账执行记录在 `MYBATIS_REDIS` 后端会自动写入
`id_reconciliation_execution` / `id_reconciliation_issue` 两张表，服务重启后
仍可查询；审批记录同样在 `MYBATIS_REDIS` 后端自动写入
`id_admin_approval_record`。本模块已提供 SSO / RBAC 和审批存储 SPI，
但公司 SSO 适配、公司统一审批平台适配、异步审计导出任务和管理后台 UI
仍需宿主或平台侧实现；生产 / 业务报表的异步导出任务已内置。

DDL：

- MySQL：`aegis-id-mybatis/src/main/resources/schema-mysql.sql`
- H2 测试：`aegis-id-mybatis/src/main/resources/schema-h2.sql`

Redis 客户端适配示例：

```java
@Bean
public RedisScriptExecutor redisScriptExecutor(RedisClient client) {
    return new RedisScriptExecutor() {
        @Override
        public List<?> eval(String script, List<String> keys, List<String> args) {
            return client.eval(script, keys, args);
        }
    };
}
```

自定义 Bean 会覆盖内置 Socket 执行器。具体方法名以 Jedis / Lettuce / Redisson 的实际 API 为准；必须把 `RedisScripts` 常量原样交给 Redis 执行，不能先在 Java 侧改写边界值。

## 启动恢复

`FileAllocationIntentStore` 默认将每个 `alloc_id` 意图保存为独立文件，默认目录为：

```text
${java.io.tmpdir}/aegis-id-intents/${aegis.id.consumer}
```

生产环境应通过 `aegis.id.intent-directory` 指定到实例本地持久盘。

Spring / Boot 装配 `LayeredAegisIdService` 后会自动调用：

```java
service.recoverPendingAllocations();
```

恢复规则：

- 只处理 `REQUESTED` / `UNCERTAIN`；
- 先按原 `alloc_id` 查询 Redis，未命中才用同一 `alloc_id` 重试；
- 恢复结果写入 DB 观测表；
- 恢复出的旧批次不重新进入 JVM 缓冲，接受永久跳号；
- 恢复失败会使 Bean 创建失败，避免带着不可解释状态继续发号。

## Redis Lua 边界处理

V1 序列宽度为 55 bit，超过 JavaScript / Lua number 的 `2^53` 安全范围。`RedisScripts` 中：

- sequence、epoch、route_version 全程按十进制字符串保存和比较；
- cursor 推进使用十进制字符串加法；
- 只有 slotId 这类小整数使用 `tonumber`；
- Java 侧返回值用 `Long.parseLong` 解析。

不要在适配器中把边界转换为 `double` 或 JavaScript number。跨语言 API 返回 64 位 ID 时，超过 `2^53` 应使用字符串。

## REMOTE 服务与注册中心 SPI

`aegis-id-server` 提供最小 HTTP 数据面，默认关闭。它复用宿主应用中已有的
`AegisIdService`，不创建额外权威状态：

```yaml
aegis:
  id:
    server:
      enabled: true
      token: change-me
      registry:
        enabled: true
        service-name: aegis-id-server
        host: 10.0.0.1
        port: 8080
        protocol: HTTP
```

数据面接口：

```http
GET /api/v1/scenes/{sceneId}/slots/{slotId}/next-id
X-Aegis-Server-Token: change-me
```

返回示例：

```json
{
  "sceneId": "order",
  "slotId": 3,
  "id": "108086391056891904",
  "generatedAtMillis": 1760000000000
}
```

ID 固定以字符串返回，避免 JavaScript / Lua 超过 `2^53` 后丢精度。鉴权失败返回
401，发号冲突和槽不可分配返回 409。

注册中心通过 `aegis-id-registry-api` 适配。该模块是纯 Java 8 SPI，不依赖 Spring、
Spring Cloud、Nacos、Eureka 或 Consul。宿主应用提供 `ServiceRegistryClient` Bean
并开启 `aegis.id.server.registry.enabled` 后，`SmartLifecycle` 会在启动时注册实例、
优雅停止时反注册。当前提供内存注册客户端和带失败冷却的轮询选择器，真实自研注册
中心适配待注册协议冻结后独立成模块。

业务应用可以使用 `aegis-id-client` 以 REMOTE 模式接入：

```yaml
aegis:
  id:
    client:
      mode: REMOTE
      remote:
        service-name: aegis-id-server
        token: change-me
        connect-timeout-millis: 1000
        read-timeout-millis: 1000
        max-attempts: 1
        max-response-bytes: 65536
        failure-cooldown-millis: 5000
```

客户端自动装配要求 classpath 上存在 `ServiceEndpointSelector`。如果宿主应用提供
`ServiceRegistryClient` 且没有自定义选择器，会默认创建带失败冷却的轮询选择器；
也可以由业务方注入自己的 `ServiceEndpointSelector`，例如直接使用静态地址列表或
未来自研注册中心 SDK 的适配器。

注入客户端后：

```java
AegisIdClient client = ...;
long id = client.nextId("order", 3);
NextIdResult result = client.nextIdWithMetadata("order", 3);
String idText = result.getIdText();
```

`aegis-id-client` 的重试边界必须特别说明：`next-id` 不是幂等接口。客户端默认
`max-attempts=1`；只有 TCP 连接尚未建立、请求确定未送达时，才允许换一个端点重试。
读超时、HTTP 401 / 5xx、响应解析失败、scene / slot 身份不匹配都不会自动重试，
因为此时服务端可能已经消耗一个 ID。调用方若自行补偿，必须接受重复 ID 风险。
客户端只暴露 `AegisIdClient`，不会向业务应用暴露授权、冻结、epoch 等控制面能力。

### gRPC 数据面（可选）

`aegis-id-grpc` 提供独立于 HTTP 的 gRPC 数据面，默认关闭。它复用宿主应用中的
`AegisIdService`，不创建额外权威状态。适合多语言接入、需要更强类型协议或希望
与公司内统一 gRPC 网关打通的场景。

引入模块：

```xml
<dependency>
    <groupId>com.meepio.middleware</groupId>
    <artifactId>aegis-id-grpc</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

服务端配置：

```yaml
aegis:
  id:
    grpc:
      server:
        enabled: true
        port: 9090
        token: change-me
        shutdown-grace-millis: 5000
        max-inbound-message-size: 4194304
```

客户端配置：

```yaml
aegis:
  id:
    grpc:
      client:
        enabled: true
        target: 127.0.0.1:9090
        token: change-me
        deadline-millis: 1000
        max-inbound-message-size: 4194304
        plaintext: true
```

`target` 支持 gRPC 标准 name resolver 语法，例如 `dns:///aegis-id-server:9090`。
`in-process-name` 仅用于测试和单进程集成，不应出现在生产配置中。

协议与安全边界：

- 服务端通过 `x-aegis-server-token` Metadata 鉴权，使用常量时间比较；
- `sceneId` / `slotId` 非法返回 `INVALID_ARGUMENT`；
- `AegisIdException` 映射为 `FAILED_PRECONDITION`；
- 服务内部错误映射为 `INTERNAL`；
- ID 以字符串返回，避免 JavaScript / Lua 超过 `2^53` 后丢精度；
- gRPC `nextId` 与 HTTP `next-id` 一样，不是幂等接口；客户端不自动重试。

生产环境应关闭 `plaintext`，改走 TLS / mTLS。当前 gRPC 依赖统一使用 1.58.0，
并通过 `grpc-bom` 与显式传递依赖钉版，避免 Boot 4 引入的版本混用。

## 构建

```bash
mvn test
```

当前离线环境可用：

```bash
mvn -o test
```

最近一次全量验证结果：

- core：49 个测试（含对账器、业务 ID 抽样对账、执行记录、场景 / 槽查询、多监听器异常隔离与任务异常隔离，以及业务报告内存存储的幂等恢复、容量淘汰和查询）
- mybatis：22 个 H2 集成测试（含严格连号、场景 / 槽查询和对账报告持久化）
- redis：6 个测试，包含 Socket + RESP 协议测试
- redis-jedis：7 个自动装配与执行器测试
- redis-lettuce：6 个自动装配与执行器测试
- redis-redisson：5 个自动装配与执行器测试
- spring-boot-starter：10 个自动装配与属性绑定测试（含 Redis 拓扑校验、DB 对账存储、自定义存储覆盖和全量对账监听器组合）
- registry-api：8 个注册中心 SPI 测试
- server：17 个 REMOTE 数据面 / 注册生命周期 / 数据源装配 / MyBatis 装配 / K8s 探针测试
- client：19 个 REMOTE 客户端、传输和自动装配测试
- grpc：7 个协议与自动装配测试
- admin：221 个管理控制面测试（含业务抽样对账、业务报告持久化与历史查询、持久化审计、CSV 导出、CRITICAL 自动冻结、事件中心、生产观测报表、观测趋势图、报表异步导出与留存清理、Webhook 告警外发）
- drill：6 个协议故障演练测试
- example：编译通过

## 文档

- [技术方案](docs/00-technical-design.md)
- [模式与 ID 契约](docs/01-mode-and-id-contract.md)
- [状态机与故障 Runbook](docs/02-state-machine-and-failure-runbook.md)
- [核心表定义](docs/03-core-tables.md)
- [管理后台产品设计](docs/04-admin-console-product-design.md)
- [实现状态](docs/05-implementation-status.md)
- [服务形态与注册中心适配设计](docs/06-service-form-and-registry-adaptation.md)
- [协议级故障演练](docs/07-fault-injection-drills.md)
- [生产部署指南](docs/08-production-deployment.md)

## 当前边界

本版本尚未提供：

- Jedis / Lettuce / Redisson 适配器的代理和公司统一 Redis SDK 接入（单机、Cluster、Sentinel 自动装配已提供，真实 Cluster / Sentinel 故障演练未完成）
- 旧入口物理隔离、DB_ONLY 恢复 NORMAL 和切换流程的完整控制面编排
- Runbook 时间线页面、业务补偿工单编排和告警自动外发编排（观测趋势图、生产观测报表、报表异步导出、90 天终态留存和手动 Webhook 告警外发已实现）
- 公司 SSO / RBAC 具体适配、公司统一审批平台适配和异步审计导出任务
- 完整故障注入演练
- gRPC TLS / mTLS 生产加固、真实注册中心适配和注册中心断连 / 实例摘除演练

当前已提供最小 REMOTE HTTP 数据面、REMOTE 客户端 SDK、可选 gRPC 数据面和注册中心
中性 SPI，但还不是完整服务化形态；生产使用前仍需补充真实注册中心适配、探活策略和
优雅下线演练。

不要将当前版本直接作为生产唯一性承诺上线。上线前必须先完成实现状态文档中的故障演练和真实 Redis / Cluster / Sentinel 验证。
