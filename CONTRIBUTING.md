# 贡献指南

感谢你参与 Aegis ID。本项目属于 [meepio-labs](https://github.com/meepio-labs)，
当前定位是分布式发号器的工程基线，任何变更都必须优先保持协议和故障语义可解释。

## 1. 分支模型

- `main` 是受保护的主干分支。
- `main` 禁止直接 push、force push 和删除。
- 所有变更必须通过 Pull Request 合入。
- PR 至少需要 1 个 approving review，且所有 conversation 必须解决后才能合并。
- 仓库要求 linear history，合并时会使用 squash 或 rebase，避免主干出现交叉合并提交。

建议分支命名：

```text
feature/<short-description>
fix/<short-description>
docs/<short-description>
chore/<short-description>
```

## 2. 本地验证

提交 PR 前至少执行默认测试矩阵：

```bash
mvn test
```

如果修改了 Spring / Boot 兼容性、自动装配或 Servlet API 相关代码，必须补充执行：

```bash
mvn -Pboot-3 test
mvn -Pboot-4 test
```

注意：

- SDK class 文件必须保持 Java 8。
- 不要为了 Boot 3 / Boot 4 引入源码级 Java 17+ 语法。
- 不要修改核心 ID 协议、epoch 语义或 Lua 边界处理，除非先更新设计文档和测试。

## 3. Pull Request 要求

PR 描述需要包含：

1. 变更目的；
2. 影响范围；
3. 设计依据或问题链接；
4. 已执行的验证命令；
5. 是否影响公开 API、DB schema、Redis Key 或故障语义。

如果涉及以下内容，必须先更新对应文档并说明兼容性：

| 变更类型 | 必须更新的文档 |
|---|---|
| ID 布局、模式、SLA | `docs/01-mode-and-id-contract.md` |
| 状态机、故障恢复、Runbook | `docs/02-state-machine-and-failure-runbook.md` |
| DB 表结构 | `docs/03-core-tables.md` |
| 管理控制面 | `docs/04-admin-console-product-design.md` |
| 服务形态、注册中心边界 | `docs/06-service-form-and-registry-adaptation.md` |
| Redis Lua 或 64 bit 边界处理 | `README.md` |

## 4. 代码风格

- Java 源码保持 Java 8 语法。
- 类、方法、核心字段和关键流程必须保留中文注释。
- 注释需要解释协议不变量、边界条件和故障语义，不要只重复代码字面含义。
- 核心逻辑必须有单元测试或 H2 集成测试覆盖。
- Redis 边界值不得转换为 `double`。

## 5. 安全与敏感信息

- 不要提交真实 Redis、DB、Token、证书、内网地址或个人路径。
- 示例配置只能使用 `change-me`、`secret` 等占位值。
- 发现安全问题不要在公开 issue 中描述细节，按 [SECURITY.md](SECURITY.md) 处理。
