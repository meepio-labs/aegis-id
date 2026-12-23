package com.meepio.middleware.aegis.id.admin.boot;

import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.InMemoryAdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.web.AegisIdAdminController;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.authority.AegisIdAuthority;
import com.meepio.middleware.aegis.id.core.reconcile.InMemoryReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.SegmentReconciler;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Aegis ID 管理后台自动装配。
 *
 * <p>装配条件：</p>
 * <ol>
 *   <li>classpath 存在 Spring MVC 注解类；</li>
 *   <li>容器中已有 AegisIdService；</li>
 *   <li>{@code aegis.id.admin.enabled=true}；</li>
 *   <li>{@code aegis.id.admin.token} 非空。</li>
 * </ol>
 *
 * <p>该自动装配使用字符串引用主 SDK 自动配置，避免 admin 模块反向依赖
 * starter。这样 admin 可以单独发布，也能跟随已有 Aegis ID 服务装配。</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AdminConsoleProperties.class)
@AutoConfigureAfter(
        name = "com.meepio.middleware.aegis.id.boot.AegisIdAutoConfiguration")
@ConditionalOnClass(
        name = "org.springframework.web.bind.annotation.RestController")
@ConditionalOnBean(AegisIdService.class)
@ConditionalOnProperty(prefix = "aegis.id.admin", name = "enabled",
        havingValue = "true")
public class AegisIdAdminAutoConfiguration {

    /** Token 校验器。启用管理后台时强制要求非空 Token。 */
    @Bean
    @ConditionalOnMissingBean
    public AdminTokenVerifier adminTokenVerifier(AdminConsoleProperties properties) {
        properties.validateForEnabled();
        return new AdminTokenVerifier(properties.getToken());
    }

    /**
     * 默认内存审计。
     *
     * <p>生产应用应提供自己的 AdminAuditRecorder Bean，本自动配置会退让。</p>
     */
    @Bean
    @ConditionalOnMissingBean
    public AdminAuditRecorder adminAuditRecorder(AdminConsoleProperties properties) {
        properties.validateForEnabled();
        return new InMemoryAdminAuditRecorder(properties.getAuditCapacity());
    }

    /**
     * 默认内存对账报告存储。
     *
     * <p>管理后台即使未开启定时对账，也需要保留手动对账结果，供值班
     * 查看和后续审计。生产应用可提供自己的存储实现，本 Bean 会退让。</p>
     */
    @Bean
    @ConditionalOnMissingBean(ReconciliationReportStore.class)
    public ReconciliationReportStore reconciliationReportStore(
            AdminConsoleProperties properties) {
        properties.validateForEnabled();
        return new InMemoryReconciliationReportStore(
                properties.getReconciliationCapacity());
    }

    /**
     * 默认对账器。
     *
     * <p>只有容器中同时存在 DB authority 和 Redis allocator 时才创建。
     * MEMORY 后端没有拆段执行态，对账端点会返回 503，而不是返回假健康。</p>
     */
    @Bean
    @ConditionalOnBean({AegisIdAuthority.class, SegmentAllocator.class})
    @ConditionalOnMissingBean(SegmentReconciler.class)
    public SegmentReconciler segmentReconciler(
            ObjectProvider<AegisIdAuthority> authorityProvider,
            ObjectProvider<SegmentAllocator> allocatorProvider) {
        AegisIdAuthority authority = authorityProvider.getIfAvailable();
        SegmentAllocator allocator = allocatorProvider.getIfAvailable();
        if (authority == null || allocator == null) {
            throw new IllegalStateException(
                    "SegmentReconciler requires AegisIdAuthority and SegmentAllocator");
        }
        return new SegmentReconciler(authority, allocator);
    }

    /** 管理控制器。reconciler 允许为空，由端点显式返回 503。 */
    @Bean
    @ConditionalOnMissingBean
    public AegisIdAdminController aegisIdAdminController(
            AegisIdService service,
            ObjectProvider<SegmentReconciler> reconcilerProvider,
            ObjectProvider<ReconciliationReportStore> reportStoreProvider,
            AdminTokenVerifier tokenVerifier,
            AdminAuditRecorder auditRecorder) {
        return new AegisIdAdminController(service,
                reconcilerProvider.getIfAvailable(),
                reportStoreProvider.getIfAvailable(), tokenVerifier, auditRecorder);
    }
}
