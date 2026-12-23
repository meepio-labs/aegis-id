# 支持说明

## 使用问题

请先阅读：

- [README.md](README.md)
- [实现状态](docs/05-implementation-status.md)
- [状态机与故障 Runbook](docs/02-state-machine-and-failure-runbook.md)

如果问题仍无法解决，可以在 GitHub Issues 中提交使用问题。

提交 issue 时请包含：

1. Aegis ID 版本或 commit；
2. Spring / Spring Boot 版本；
3. `aegis.id.backend` 和 `aegis.id.mode`；
4. 是否使用 Redis，以及 Redis 部署形态；
5. 最小复现步骤；
6. 错误日志和期望行为。

## 功能与设计讨论

涉及协议、SLA、ID 布局、故障语义、DB schema 或 Redis Key 的变更，建议先提交
design discussion，而不是直接实现代码。

讨论时请说明：

- 当前协议为什么不满足需求；
- 目标语义是唯一、趋势递增、严格连号还是其他；
- 是否接受跳号和故障窗口；
- 对 DB、Redis、JVM 和管理控制面的影响；
- 迁移和回滚方案。

## 生产支持边界

当前版本尚未完成真实 Redis Cluster 验证、完整故障注入、持久化审计、SSO / RBAC
和 DB_ONLY 完整编排。生产接入前请先阅读实现状态文档中的上线前清单。
