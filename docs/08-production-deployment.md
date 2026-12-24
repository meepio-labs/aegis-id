# Aegis ID 生产部署指南

本文定义数据面服务的最小生产运行边界：容器镜像、Kubernetes 探针、优雅排水、
配置外部化、部署顺序和发布校验。管理控制面应独立部署，不与高并发数据面混部。

## 1. 部署形态

```text
业务 SDK / REMOTE client
        │
        ▼
K8s Service: aegis-id-server
        │
        ├─ Pod A：aegis-id-server（DB + Redis 分层模式）
        └─ Pod B：aegis-id-server（DB + Redis 分层模式）
                 │
                 ├─ MySQL：DB 权威授权边界
                 └─ Redis：授权范围内原子拆段
```

数据面至少部署 2 个副本。单副本可以跑通功能验收，但不能作为生产拓扑。

## 2. 镜像构建

默认镜像是 Java 8 + Boot 2.7：

```bash
docker build -t ghcr.io/meepio-labs/aegis-id:0.1.0 .
```

Boot 3 / Boot 4 镜像必须使用 Java 17+ 运行时：

```bash
docker build \
  --build-arg MAVEN_IMAGE=maven:3.9.9-eclipse-temurin-17 \
  --build-arg RUNTIME_IMAGE=eclipse-temurin:17-jre \
  --build-arg MAVEN_PROFILE=boot-3 \
  -t ghcr.io/meepio-labs/aegis-id:boot3 .
```

镜像执行 `aegis-id-server`，默认配置只允许 MEMORY 冒烟。生产 ConfigMap 必须设置：

```text
AEGIS_ID_BACKEND=MYBATIS_REDIS
AEGIS_ID_REDIS_CLIENT=jedis
AEGIS_ID_REDIS_TOPOLOGY=single
AEGIS_ID_SERVER_ENABLED=true
```

## 3. 配置与密钥

非敏感配置来自 `deploy/kubernetes/configmap.yaml`，敏感配置必须通过 Secret 注入：

| 变量 | 说明 |
| --- | --- |
| `SPRING_DATASOURCE_URL` | MySQL JDBC URL |
| `SPRING_DATASOURCE_USERNAME` | DB 用户 |
| `SPRING_DATASOURCE_PASSWORD` | DB 密码 |
| `AEGIS_ID_SERVER_TOKEN` | 数据面访问 Token |
| `AEGIS_ID_REDIS_PASSWORD` | Redis 密码，可为空 |

创建 Secret：

```bash
kubectl -n aegis-id create secret generic aegis-id-secret \
  --from-literal=SPRING_DATASOURCE_USERNAME='<db-user>' \
  --from-literal=SPRING_DATASOURCE_PASSWORD='<db-password>' \
  --from-literal=AEGIS_ID_SERVER_TOKEN='<server-token>' \
  --from-literal=AEGIS_ID_REDIS_PASSWORD='<redis-password>'
```

不要修改 `secret.example.yaml` 后直接部署，也不要把真实密钥提交进 Git。

### Redis 拓扑

默认模板使用 `single` 拓扑：

```text
AEGIS_ID_REDIS_TOPOLOGY=single
AEGIS_ID_REDIS_HOST=redis.middleware.svc.cluster.local
AEGIS_ID_REDIS_PORT=6379
```

Redis Cluster 使用种子节点列表，`database` 必须为 0：

```text
AEGIS_ID_REDIS_TOPOLOGY=cluster
AEGIS_ID_REDIS_NODES=redis-cluster-1.middleware.svc.cluster.local:6379,redis-cluster-2.middleware.svc.cluster.local:6379
AEGIS_ID_REDIS_DATABASE=0
AEGIS_ID_REDIS_CLUSTER_MAX_ATTEMPTS=5
```

Redis Sentinel 使用哨兵节点列表和 master 名称。`AEGIS_ID_REDIS_PASSWORD`
是数据节点密码；哨兵启用独立 ACL 时才设置 `AEGIS_ID_REDIS_SENTINEL_PASSWORD`：

```text
AEGIS_ID_REDIS_TOPOLOGY=sentinel
AEGIS_ID_REDIS_NODES=redis-sentinel-1.middleware.svc.cluster.local:26379,redis-sentinel-2.middleware.svc.cluster.local:26379
AEGIS_ID_REDIS_SENTINEL_MASTER=aegis-id-master
```

拓扑切换会创建新的客户端连接，但不改变 DB 授权边界和 Redis 拆段协议。
怀疑 Redis 状态回退时，仍必须冻结槽并提升 epoch，不能通过重启客户端从旧
计数器继续补段。

## 4. 数据库初始化

首次部署前，由 DBA 执行 `aegis-id-mybatis/src/main/resources` 下的 MySQL DDL：

1. 创建 `aegis_id` 数据库和专用账号；
2. 执行 `schema-mysql.sql`；
3. 校验唯一索引和防重叠约束存在；
4. 创建场景、槽并确认模式冻结；
5. 记录初始 `epoch / route_version / authorized_end`。

平台不允许通过数据面 API 自动改表。DDL 变更必须走版本化发布和回滚方案。

## 5. 探针语义

| 探针 | 路径 | 包含项 | 失败动作 |
| --- | --- | --- | --- |
| startup | `/actuator/health/liveness` | 进程生命周期 | 阻挡流量，超时重启 |
| liveness | `/actuator/health/liveness` | 进程生命周期 | 重启进程 |
| readiness | `/actuator/health/readiness` | 进程生命周期 + `aegisId` 只读探测 | 摘除流量，不重启 |

关键原则：

- DB 或 Redis 异常不允许触发 liveness 重启风暴；
- readiness 可以摘流量，但不会调用 `nextId` 消耗号码；
- server 内置轻量探针，不强制引入完整 Actuator 管理端点；
- liveness 不代表发号依赖可用；
- readiness 建议配置低频真实 `scene + slot`。

## 6. 优雅上下线

停止流程：

1. Pod 进入 Terminating，K8s 从 Service endpoints 异步移除；
2. `preStop sleep 10` 等待路由摘流；
3. 进程收到 SIGTERM，Spring 开启 graceful shutdown；
4. Tomcat 停止接收新请求，等待在途 HTTP 请求；
5. `SmartLifecycle` 停止注册中心、对账等后台组件；
6. 超过 `spring.lifecycle.timeout-per-shutdown-phase=30s` 后强制退出；
7. `terminationGracePeriodSeconds=45` 大于应用停机预算。

注意：JVM 本地缓冲中的剩余号码按预占处理，不因实例停止而回收。实例重启后
只恢复未确认 `alloc_id`，已消费和已废弃区间不重新发放。

## 7. 部署

```bash
# 1. 初始化数据库
# 2. 创建真实 Secret
# 3. 部署 K8s 资源
kubectl apply -k deploy/kubernetes

# 4. 观察启动
kubectl -n aegis-id get pods -w

# 5. 验证探针
kubectl -n aegis-id port-forward deploy/aegis-id-server 8080:8080
curl http://127.0.0.1:8080/actuator/health/liveness
curl http://127.0.0.1:8080/actuator/health/readiness
```

生产入口应从网关或注册中心访问，不建议长期使用 port-forward。

## 8. 发布前检查

- `kubectl -n aegis-id get deploy aegis-id-server` 副本 Ready；
- readiness 探针全部通过；
- 日志无 `range_id` / `alloc_id` UNCERTAIN 错误；
- DB 授权前沿与 Redis 安装边界对账无 CRITICAL；
- `intent` Volume 可写，且容器重启后恢复扫描正常；
- 镜像以非 root 运行，`readOnlyRootFilesystem=true`；
- 滚动发布期间 `maxUnavailable=0`；
- 至少一个副本保持 Ready；
- 数据面 Token 和 DB / Redis 密码没有进入镜像层或 ConfigMap。

## 9. 故障时的部署动作

| 现象 | 部署动作 | 禁止动作 |
| --- | --- | --- |
| Redis 超时 | 观察本地缓冲；readiness 摘流 | 立即重启全部 Pod |
| Redis 状态回退 | 冻结槽，提升 epoch，未确认尾部废弃 | 从旧计数器继续补段 |
| DB 不可用 | readiness 摘流；本地缓冲可按存量继续 | 各实例自行直连 DB 抢号 |
| 探针失败 | 先定位依赖，再决定重启 | 用 liveness 掩盖依赖故障 |
| 滚动发布卡住 | 保留旧副本，回滚新 ReplicaSet | 强制全量替换 |

## 10. 已知边界

- 默认 Redis 适配器是单机 Jedis；Cluster / Sentinel 已支持自动装配，
  但尚未完成真实主从切换和复制延迟演练；
- Secret 模板只是示例，不提供密钥管理；
- `intent` 使用 emptyDir，Pod 重建后文件丢失，未确认区间按跳号处理；
  如需跨 Pod 保留，应替换为独立 PVC 或公司本地存储；
- 镜像默认包含 MySQL 驱动，可按公司安全基线替换；
- K8s Service 不是注册中心；自研注册中心接入时打开 registry 配置并提供
  `ServiceRegistryClient` Bean。
