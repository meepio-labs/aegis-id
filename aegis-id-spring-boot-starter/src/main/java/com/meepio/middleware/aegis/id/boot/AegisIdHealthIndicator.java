package com.meepio.middleware.aegis.id.boot;

import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;

import java.util.Map;

/**
 * Spring Boot 2 / Spring Boot 3 的 Aegis ID 健康指示器。
 *
 * <p>Spring Boot 4 将健康 API 拆分到 {@code spring-boot-health} 并调整了
 * 包名。为了保证同一个 starter 同时兼容 Boot 2 / 3 / 4，这里把探测逻辑
 * 放在 {@link AegisIdHealthSupport}，本类只负责把中立结果转换成 Boot 2 / 3
 * 的 {@code Health} 对象。Boot 4 使用
 * {@link AegisIdBoot4HealthIndicator}。</p>
 */
public final class AegisIdHealthIndicator extends AegisIdHealthSupport
        implements HealthIndicator {

    public AegisIdHealthIndicator(AegisIdService service, AegisIdSettings settings,
            AegisIdProperties.Health properties,
            ObjectProvider<SegmentAllocator> allocatorProvider) {
        super(service, settings, properties, allocatorProvider);
    }

    /**
     * 执行只读探测并转换为 Actuator Health。
     *
     * @return Boot 2 / Boot 3 健康结果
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
