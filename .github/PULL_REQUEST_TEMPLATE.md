## 变更目的

<!-- 说明为什么做这个变更，并关联 issue / design discussion。 -->

## 变更内容

<!-- 概括主要修改点。 -->

## 影响范围

<!-- 说明影响的模块、公开 API、配置、DB schema、Redis Key、SLA 或故障语义。 -->

## 验证结果

<!-- 列出实际执行的命令，不要只写“已测试”。 -->

```bash
mvn test
mvn -Pboot-3 test
mvn -Pboot-4 test
```

## 检查清单

- [ ] 保持 Java 8 class 输出
- [ ] 核心协议与故障语义未被隐式改变
- [ ] 64 bit Redis 边界未转换为 double
- [ ] 已补充或更新测试
- [ ] 已更新相关设计文档
- [ ] 不包含真实密钥、内网地址和个人路径
