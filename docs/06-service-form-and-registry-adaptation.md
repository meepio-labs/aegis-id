# 服务形态与注册中心适配设计

本文冻结 Aegis ID 的服务形态边界，以及接入自研注册中心时的适配边界。

当前版本实现 `LOCAL` 内嵌 SDK 形态、最小 `REMOTE` HTTP 数据面和可选 gRPC
数据面，并提供注册中心中性 SPI。注册中心只影响服务发现，不影响 ID 唯一性；
core、DB 权威实现和 Redis 拆段实现不引入注册中心概念。

## 1. 设计结论

| 问题 | 结论 |
|---|---|
| Aegis ID 是否依赖注册中心保证唯一性 | 不依赖 |
| 注册中心影响什么 | 只影响服务发现、实例选择和服务调用 |
| 注册中心不影响什么 | 授权边界、epoch、route_version、range_id、alloc_id、ID 生成 |
| 当前是否实现注册中心适配 | 已实现中性 SPI 和内存实现 |
| 当前是否预留接口边界 | 已实现 |
| 适配代码放在哪里 | 独立模块，不进入 core |
| route_version 是否来自注册中心 | 不来自 |
| 当前可用服务形态 | `LOCAL` SDK 内嵌、最小 `REMOTE` HTTP / gRPC 数据面 |

核心判断：

```text
DB 授权 + Redis 拆段 + JVM 本地缓冲
        ↑
   决定唯一性与故障语义

注册中心
        ↑
   只决定如何找到 aegis-id-server
```

因此，注册中心不可用不能导致 DB / Redis 权威状态被修改，也不能影响 `LOCAL` 模式下
已经进入 JVM 双缓冲的存量号段继续本地发号。

## 2. 两种服务形态

### 2.1 LOCAL：SDK 内嵌模式

这是当前已实现的模式。

```text
业务应用实例 1 ─┐
业务应用实例 2 ─┼─ 内嵌 Aegis ID SDK
业务应用实例 3 ─┘        │
                         ├─ JVM current/next 双缓冲发号
                         ├─ Redis 小批拆段
                         └─ DB 低频授权与控制面状态
```

特点：

- 正常逐号发号发生在业务 JVM 内，不走网络；
- 业务应用多实例即可水平扩展；
- SDK 不需要感知业务应用的注册中心；
- 注册中心是否可用与 ID 唯一性无关；
- 适合 Java / JVM 生态和高吞吐场景。

### 2.2 REMOTE：独立服务模式

当前已提供最小 HTTP 数据面和可选 gRPC 数据面，用于多语言业务和统一平台治理。

```text
业务服务 A ─┐
业务服务 B ─┼→ 注册中心发现 aegis-id-server
业务服务 C ─┘        │
                     ├─ aegis-id-server 1
                     ├─ aegis-id-server 2
                     └─ aegis-id-server 3
                              │
                              ├─ 内部仍复用 Aegis ID SDK
                              ├─ JVM 双缓冲承接调用方 QPS
                              ├─ Redis 拆段
                              └─ DB 授权
```

特点：

- 业务方可通过 HTTP 或 gRPC 调用统一发号服务；
- 适合非 JVM 语言、统一鉴权、统一配额和统一观测；
- 发号服务实例自身无权威状态，可以多实例水平扩容；
- 每个发号服务实例内部仍使用 JVM 双缓冲；
- 服务不可用时调用方发号失败，这是 REMOTE 模式的可用性代价。

`REMOTE` 模式不改变唯一性协议，只改变调用边界。当前已提供 `aegis-id-server`
最小 REST 数据面、`aegis-id-client` HTTP 客户端 SDK，以及 `aegis-id-grpc`
可选 gRPC 数据面；真实注册中心适配和完整探活 / 摘除演练仍在后续批次实现。

## 3. 模块边界

服务化能力放在独立模块，不修改核心模块：

| 模块 | 职责 |
|---|---|
| `aegis-id-registry-api` | 中性服务发现 SPI，不绑定具体注册中心 |
| `aegis-id-registry-meep` | 未来自研注册中心适配实现 |
| `aegis-id-registry-nacos` | 可选 Nacos 适配实现 |
| `aegis-id-server` | 独立数据面服务，当前提供最小 REST API |
| `aegis-id-client` | REMOTE 业务客户端 SDK，当前提供 HTTP 取号和安全重试 |
| `aegis-id-grpc` | 可选 gRPC 数据面模块，提供 proto、服务端和客户端自动装配 |

模块依赖方向必须保持：

```text
aegis-id-core
    ↑
aegis-id-spring-boot-starter
    ↑
aegis-id-server

aegis-id-registry-api
    ↑
aegis-id-registry-meep

aegis-id-server ──依赖──→ aegis-id-registry-api
aegis-id-client ──依赖──→ aegis-id-registry-api
```

禁止以下依赖：

```text
aegis-id-core → 任何 registry 模块
aegis-id-mybatis → 任何 registry 模块
aegis-id-redis → 任何 registry 模块
aegis-id-registry-api → Spring Cloud / Nacos / Eureka / Consul
```

这样可以确保：

1. 发号正确性核心不感知注册中心；
2. 适配层不会污染 SDK；
3. 自研注册中心 API 变化时只调整独立适配模块；
4. LOCAL 和 REMOTE 可以独立演进。

## 4. 中性 SPI

以下接口已经落在 `aegis-id-registry-api` 中。该模块是纯 Java 8，不依赖 Spring、
Spring Cloud、Nacos、Eureka 或 Consul；真实注册中心协议冻结后，只需新增独立
适配模块实现这些接口。

### 4.1 服务实例信息

```java
package com.meepio.middleware.aegis.id.registry;

/**
 * Aegis ID 服务实例的中性描述。
 *
 * <p>该模型只描述服务发现所需字段，不复用任何注册中心 SDK 的原生类型，
 * 避免注册中心 API 演进影响 Aegis ID。</p>
 */
public final class ServiceInstanceInfo {

    /** 服务名，例如 aegis-id-server。 */
    private String serviceName;

    /** 实例唯一 ID，用于注册、反注册和故障标记。 */
    private String instanceId;

    /** 服务监听地址。 */
    private String host;

    /** 服务监听端口。 */
    private int port;

    /** 访问协议：HTTP / HTTPS / GRPC。 */
    private String protocol;

    /** 服务代码版本，用于灰度和平滑升级。 */
    private String version;

    /** 逻辑区域，用于就近路由。 */
    private String region;

    /** 可用区或机房单元，用于故障隔离。 */
    private String zone;

    /** 路由权重，由选择策略解释。 */
    private int weight;

    /** 注册中心健康状态；最终可用性仍以调用结果和主动健康检查为准。 */
    private boolean healthy;
}
```

### 4.2 注册中心客户端

```java
public interface ServiceRegistryClient {

    /**
     * 注册服务实例。
     *
     * <p>只负责服务发现元数据，不注册 DB 授权资格，也不注册 epoch / route_version。</p>
     */
    void register(ServiceInstanceInfo instance);

    /** 反注册服务实例，服务优雅下线时必须调用。 */
    void deregister(ServiceInstanceInfo instance);

    /** 查询指定服务的实例列表。 */
    List<ServiceInstanceInfo> getInstances(String serviceName);
}
```

### 4.3 实例选择策略

```java
public interface ServiceEndpointSelector {

    /** 为一次调用选择服务实例。 */
    ServiceInstanceInfo select(String serviceName);

    /** 标记调用失败，供健康检查或临时摘除策略使用。 */
    void markFailure(ServiceInstanceInfo instance, Throwable error);
}
```

实现要求：

- SPI 只允许抛出统一包装异常或 JDK 原生异常，不泄漏具体注册中心异常类型；
- `getInstances` 不允许返回 null，无实例时抛出明确异常；
- 选择策略不得修改 DB / Redis 状态；
- 健康摘除只影响调用路由，不能触发 epoch 提升；
- 适配器必须支持优雅启动和优雅下线。

## 5. 配置形态

当前 `aegis-id-server` 支持以下配置：

```yaml
aegis:
  id:
    server:
      enabled: true
      token: change-me
      registry:
        enabled: true
        service-name: aegis-id-server
        instance-id: ""
        host: 10.0.0.1
        port: 8080
        protocol: HTTP
        version: 1.0.0
```

`aegis.id.server.enabled` 默认关闭；开启时必须配置非空 token。注册生命周期默认
关闭，只有宿主应用提供 `ServiceRegistryClient` Bean 并显式开启时才注册实例。

REMOTE 客户端已支持以下配置形态：

```yaml
aegis:
  id:
    client:
      mode: REMOTE
      remote:
        enabled: true
        service-name: aegis-id-server
        token: change-me
        connect-timeout-millis: 1000
        read-timeout-millis: 1000
        max-attempts: 1
        max-response-bytes: 65536
        failure-cooldown-millis: 5000
```

当前客户端协议由注册实例元数据中的 `protocol` 决定，支持 HTTP / HTTPS；gRPC
仍是独立后续能力，不在当前配置项中伪装支持。

配置语义约束：

- `mode=LOCAL`：业务应用直接使用内嵌 SDK；
- `mode=REMOTE`：客户端只调用独立服务，不直接访问平台 DB / Redis；
- `mode` 不允许热切换，必须随业务应用发布变更；
- `REMOTE` 客户端不能绕过 `aegis-id-server` 直接访问 DB 或 Redis；
- 注册中心类型可以按环境配置，但不影响 ID 协议。

客户端重试语义是服务化边界的一部分：

- `next-id` 不是幂等接口，默认 `max-attempts=1`；
- 只有 TCP 连接阶段失败且请求未送达时，才允许换端点重试；
- 读超时、5xx、鉴权失败、响应解析失败和 scene / slot 不匹配禁止自动重试；
- 这些失败表示服务端可能已经消耗 ID，调用方自行补偿时必须接受重复风险。

## 6. 与控制面状态的关系

注册中心和服务实例信息不参与以下控制面判断：

| 控制面字段或动作 | 权威来源 |
|---|---|
| epoch | DB 槽状态 |
| route_version | DB 路由状态与审计记录 |
| owner | DB 槽状态 |
| authorized_end | DB range 授权 |
| Redis bucket | 平台路由配置 |
| FROZEN / DB_ONLY | DB 槽状态 |
| 旧入口隔离 | 代理、路由开关或平台网络策略 |

原因：

1. 注册中心只代表“实例当前是否可发现”，不证明实例已停止发号；
2. 服务实例下线不等于 JVM 缓冲耗尽，也不等于旧请求全部结束；
3. Redis 状态回退必须由 DB 权威和对账判断，不能由注册中心事件自动修复；
4. epoch 提升必须走控制面条件更新和审计，不能由服务发现事件自动触发。

## 7. 故障语义

### 7.1 LOCAL 模式

注册中心不可用时：

- 不影响 DB / Redis 已有状态；
- 不影响业务 JVM 已经持有的本地号段；
- 后续补段失败按 Redis / DB 故障语义处理；
- 不触发任何控制面状态变更。

### 7.2 REMOTE 模式

注册中心不可用时：

- 客户端无法发现新实例，调用可能失败；
- 已建立连接是否可用由调用结果和连接池状态决定；
- 服务端实例仍按自身 DB / Redis / JVM 状态执行发号；
- 不自动降级为业务直连 DB；
- 不自动提升 epoch；
- 不自动进入 DB_ONLY。

### 7.3 服务实例异常

实例故障只表示该服务实例不可用，不能表示号码空间状态。恢复动作仍必须走：

```text
冻结
→ 隔离旧入口
→ 对账确认
→ DB 条件提升 epoch / route_version
→ 新入口生效
```

## 8. 后续实现清单

已完成：

1. 新增 `aegis-id-registry-api`；
2. 用内存实现完成 SPI 单元测试；
3. 新增 `aegis-id-server` 最小 HTTP 服务；
4. 覆盖 server 自动装配、鉴权、ID 字符串返回和注册生命周期测试。
5. 新增 `aegis-id-client`，覆盖选点、传输、解析、安全重试和 Boot 2 / 3 / 4
   自动装配测试。

实现自研注册中心适配前，需要先冻结：

1. 注册中心服务注册协议；
2. 心跳与健康检查协议；
3. 订阅推送或定时拉取语义；
4. 实例元数据字段；
5. 权限与认证方式；
6. 优雅下线确认语义；
7. SDK 版本和 Java 8 兼容要求。

后续实现顺序建议：

1. 实现自研注册中心适配；
2. 增加注册中心断连、实例列表抖动、实例下线、服务重启演练；
3. 再考虑 gRPC 数据面和 Nacos / Eureka / Consul 等其他适配。

## 9. 验收标准

注册中心适配完成时必须满足：

- `aegis-id-core` 无任何 registry 依赖；
- LOCAL 模式在注册中心完全不可用时仍可消费 JVM 已缓冲号段；
- REMOTE 模式在注册中心不可用时失败语义明确；
- 服务多实例水平扩容时 ID 不重复；
- 实例摘除不会触发 epoch / route_version 变更；
- 注册中心适配异常不会影响 Redis Script 执行协议；
- Boot 2 / 3 / 4 兼容矩阵通过；
- 注册中心断连和恢复有测试覆盖；
- 服务优雅下线不会重复注册或悬挂实例。
