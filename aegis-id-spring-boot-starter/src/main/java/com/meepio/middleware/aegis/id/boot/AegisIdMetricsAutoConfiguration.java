package com.meepio.middleware.aegis.id.boot;

import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Micrometer 指标自动装配。
 *
 * <p>该配置必须在核心 {@link AegisIdAutoConfiguration} 之后执行，确保先存在
 * 原始 {@code aegisIdService}，再创建带指标的 Primary 代理。业务方仍按
 * {@link AegisIdService} 注入，不感知 Micrometer，也不需要修改调用代码。</p>
 *
 * <p>启用条件：</p>
 * <ul>
 *   <li>classpath 存在 Micrometer，说明宿主具备指标基础能力；</li>
 *   <li>容器存在 MeterRegistry，说明应用已经接入指标系统；</li>
 *   <li>容器存在 Aegis ID 核心服务。</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@AutoConfigureAfter(AegisIdAutoConfiguration.class)
@ConditionalOnClass(MeterRegistry.class)
@ConditionalOnBean(MeterRegistry.class)
public class AegisIdMetricsAutoConfiguration {

    @Bean
    @Primary
    public AegisIdService metricsAegisIdService(
            @Qualifier("aegisIdService") AegisIdService delegate,
            MeterRegistry meterRegistry) {
        return new MetricsAegisIdService(delegate, meterRegistry);
    }

    /**
     * 对账指标适配器。
     *
     * <p>指标只在宿主提供 MeterRegistry 时启用。核心任务通过
     * ReconciliationMetrics 接口回调，因此不引入 Micrometer 运行依赖。</p>
     */
    @Bean
    @ConditionalOnMissingBean(ReconciliationMetrics.class)
    public ReconciliationMetrics reconciliationMetrics(MeterRegistry meterRegistry) {
        return new MicrometerReconciliationMetrics(meterRegistry);
    }
}
