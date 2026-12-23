package com.meepio.middleware.aegis.id.boot;

import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

import java.util.Map;

/**
 * Spring Boot 4 的 Aegis ID 健康指示器。
 *
 * <p>Boot 4 将 {@code HealthIndicator} / {@code Health} 迁移到
 * {@code org.springframework.boot.health.contributor} 包，并拆分到
 * {@code spring-boot-health} 模块。本类只做 API 适配；只读探测、权威状态
 * 判断和 Redis 观测逻辑全部复用 {@link AegisIdHealthSupport}，避免与
 * Boot 2 / 3 适配器产生逻辑漂移。</p>
 */
public final class AegisIdBoot4HealthIndicator extends AegisIdHealthSupport
        implements HealthIndicator {

    public AegisIdBoot4HealthIndicator(AegisIdService service,
            AegisIdSettings settings, AegisIdProperties.Health properties,
            ObjectProvider<SegmentAllocator> allocatorProvider) {
        super(service, settings, properties, allocatorProvider);
    }

    /**
     * 执行只读探测并转换为 Boot 4 Health。
     *
     * @return Spring Boot 4 健康结果
     */
    @Override
    public Health health() {
        AegisIdHealthSnapshot snapshot = healthSnapshot();
        Health.Builder builder;
        switch (snapshot.getStatus()) {
            case OUT_OF_SERVICE:
                builder = Health.outOfService();
                break;
            case DOWN:
                builder = snapshot.getError() == null
                        ? Health.down()
                        : Health.down(snapshot.getError());
                break;
            case UP:
            default:
                builder = Health.up();
                break;
        }

        for (Map.Entry<String, Object> entry : snapshot.getDetails().entrySet()) {
            builder.withDetail(entry.getKey(), entry.getValue());
        }
        return builder.build();
    }
}
