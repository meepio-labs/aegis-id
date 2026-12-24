# syntax=docker/dockerfile:1
#
# Aegis ID 数据面镜像。
#
# 默认构建与运行均为 Java 8：
#   docker build -t aegis-id:0.1.0 .
#
# 构建 Boot 3 / Boot 4 镜像时，必须同时替换构建和运行镜像为 Java 17+，
# 并切换 Maven profile：
#   docker build --build-arg MAVEN_IMAGE=maven:3.9.9-eclipse-temurin-17 \
#                --build-arg RUNTIME_IMAGE=eclipse-temurin:17-jre \
#                --build-arg MAVEN_PROFILE=boot-3 -t aegis-id:boot3 .

ARG MAVEN_IMAGE=maven:3.9.9-eclipse-temurin-8
ARG RUNTIME_IMAGE=eclipse-temurin:8-jre

FROM ${MAVEN_IMAGE} AS builder
WORKDIR /workspace
COPY . .
# 默认 profile 不传 -P；Boot 3 / Boot 4 传入 boot-3 / boot-4。
ARG MAVEN_PROFILE=
# Maven profile 会切换产物目录（target / target-boot-3 / target-boot-4）。
# 构建完成后统一复制到固定路径，避免运行层关心具体 Boot 矩阵。
RUN mvn -q -DskipTests package ${MAVEN_PROFILE:+-P$MAVEN_PROFILE} \
    && cp aegis-id-server/target*/aegis-id-server-*.jar \
           /workspace/aegis-id-server.jar

FROM ${RUNTIME_IMAGE} AS runtime
WORKDIR /app

# intent 文件是 alloc_id 幂等恢复的持久化前提，必须可写且随实例生命周期保留。
RUN mkdir -p /var/lib/aegis-id/intents \
    && chown -R 65532:65532 /app /var/lib/aegis-id

COPY --from=builder --chown=65532:65532 \
    /workspace/aegis-id-server.jar \
    /app/aegis-id-server.jar

USER 65532:65532
ENV AEGIS_ID_INTENT_DIRECTORY=/var/lib/aegis-id/intents \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -Dfile.encoding=UTF-8"

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/aegis-id-server.jar"]
