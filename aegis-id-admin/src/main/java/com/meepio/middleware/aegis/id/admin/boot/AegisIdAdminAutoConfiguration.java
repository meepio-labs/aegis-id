package com.meepio.middleware.aegis.id.admin.boot;

import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.InMemoryAdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.MyBatisAdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.business.MyBatisBusinessIdSampleReportStore;
import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalService;
import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalStore;
import com.meepio.middleware.aegis.id.admin.approval.InMemoryAdminApprovalStore;
import com.meepio.middleware.aegis.id.admin.approval.MyBatisAdminApprovalStore;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentService;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentStore;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentTicketPublisher;
import com.meepio.middleware.aegis.id.admin.incident.CriticalReconciliationIncidentListener;
import com.meepio.middleware.aegis.id.admin.incident.InMemoryAdminIncidentStore;
import com.meepio.middleware.aegis.id.admin.incident.MyBatisAdminIncidentStore;
import com.meepio.middleware.aegis.id.admin.observation.InMemoryObservationSnapshotStore;
import com.meepio.middleware.aegis.id.admin.observation.HttpUrlObservationWebhookClient;
import com.meepio.middleware.aegis.id.admin.observation.MyBatisObservationSnapshotStore;
import com.meepio.middleware.aegis.id.admin.observation.ObservationAlertService;
import com.meepio.middleware.aegis.id.admin.observation.ObservationAlertNotificationService;
import com.meepio.middleware.aegis.id.admin.observation.ObservationWebhookClient;
import com.meepio.middleware.aegis.id.admin.observation.ObservationMonitorJob;
import com.meepio.middleware.aegis.id.admin.observation.ObservationReportService;
import com.meepio.middleware.aegis.id.admin.observation.ObservationSnapshotService;
import com.meepio.middleware.aegis.id.admin.observation.ObservationSnapshotStore;
import com.meepio.middleware.aegis.id.admin.observation.ObservationTrendService;
import com.meepio.middleware.aegis.id.admin.reportexport.InMemoryReportExportStore;
import com.meepio.middleware.aegis.id.admin.reportexport.MyBatisReportExportStore;
import com.meepio.middleware.aegis.id.admin.reportexport.ReportExportRetentionJob;
import com.meepio.middleware.aegis.id.admin.reportexport.ReportExportService;
import com.meepio.middleware.aegis.id.admin.reportexport.ReportExportStore;
import com.meepio.middleware.aegis.id.admin.failover.InMemorySlotFailoverStore;
import com.meepio.middleware.aegis.id.admin.failover.ManualSlotEntryIsolationManager;
import com.meepio.middleware.aegis.id.admin.failover.MyBatisSlotFailoverStore;
import com.meepio.middleware.aegis.id.admin.failover.SlotEntryIsolationManager;
import com.meepio.middleware.aegis.id.admin.failover.SlotFailoverService;
import com.meepio.middleware.aegis.id.admin.failover.SlotFailoverStore;
import com.meepio.middleware.aegis.id.admin.recovery.InMemorySlotRecoveryStore;
import com.meepio.middleware.aegis.id.admin.recovery.ManualRedisRecoveryReadinessManager;
import com.meepio.middleware.aegis.id.admin.recovery.MyBatisSlotRecoveryStore;
import com.meepio.middleware.aegis.id.admin.recovery.RedisRecoveryReadinessManager;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryService;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryStore;
import com.meepio.middleware.aegis.id.admin.web.AegisIdAdminConsoleController;
import com.meepio.middleware.aegis.id.admin.web.AegisIdSlotFailoverController;
import com.meepio.middleware.aegis.id.admin.web.AegisIdSlotRecoveryController;
import com.meepio.middleware.aegis.id.admin.security.AdminSecurityManager;
import com.meepio.middleware.aegis.id.admin.security.StaticTokenAdminSecurityManager;
import com.meepio.middleware.aegis.id.admin.reconcile.CriticalReconciliationFreezeListener;
import com.meepio.middleware.aegis.id.admin.web.AegisIdAdminController;
import com.meepio.middleware.aegis.id.admin.web.AegisIdIncidentController;
import com.meepio.middleware.aegis.id.admin.web.AegisIdObservationController;
import com.meepio.middleware.aegis.id.admin.web.AegisIdReportExportController;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.authority.AegisIdAuthority;
import com.meepio.middleware.aegis.id.core.reconcile.InMemoryReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.SegmentReconciler;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReader;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReconciler;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.business.InMemoryBusinessIdSampleReportStore;
import com.meepio.middleware.aegis.id.core.strict.StrictContiguousIdService;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Aegis ID 管理后台自动装配。
 *
 * <p>装配条件：</p>
 * <ol>
 *   <li>classpath 存在 Spring MVC 注解类；</li>
 *   <li>容器中已有 AegisIdService；</li>
 *   <li>{@code aegis.id.admin.enabled=true}；</li>
 *   <li>TOKEN 模式下 {@code aegis.id.admin.token} 非空；</li>
 *   <li>EXTERNAL 模式下宿主应用提供 AdminSecurityManager Bean。</li>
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

    /**
     * Token 校验器。
     *
     * <p>仅在默认 TOKEN 安全模式下创建。EXTERNAL 模式不要求静态 Token，
     * 凭据解析完全交给宿主应用提供的安全管理器。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.security", name = "mode",
            havingValue = "TOKEN", matchIfMissing = true)
    @ConditionalOnMissingBean(AdminTokenVerifier.class)
    public AdminTokenVerifier adminTokenVerifier(AdminConsoleProperties properties) {
        properties.validateForEnabled();
        return new AdminTokenVerifier(properties.getToken());
    }

    /**
     * 默认静态 Token 安全管理器。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>使用配置的 Token 做恒定时间校验；</li>
     *   <li>把该 Token 映射为本地可信主体；</li>
     *   <li>按配置角色判断能力权限。</li>
     * </ol>
     *
     * <p>如果宿主应用已经提供 AdminSecurityManager，本 Bean 退让，
     * 即使仍处于 TOKEN 模式也尊重自定义 SSO / RBAC 适配。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.security", name = "mode",
            havingValue = "TOKEN", matchIfMissing = true)
    @ConditionalOnMissingBean(AdminSecurityManager.class)
    public AdminSecurityManager staticTokenAdminSecurityManager(
            AdminConsoleProperties properties, AdminTokenVerifier tokenVerifier) {
        properties.validateForEnabled();
        AdminConsoleProperties.Security security = properties.getSecurity();
        return new StaticTokenAdminSecurityManager(tokenVerifier,
                security.getOperatorId(), security.getOperatorName(),
                security.getRole(), security.getSourceType());
    }

    /**
     * 默认内存审计。
     *
     * <p>生产应用应提供自己的 AdminAuditRecorder Bean，本自动配置会退让。</p>
     */
    @Bean
    @ConditionalOnMissingBean
    public AdminAuditRecorder adminAuditRecorder(
            AdminConsoleProperties properties,
            ObjectProvider<SqlSessionTemplate> sqlSessionTemplateProvider,
            ObjectProvider<PlatformTransactionManager> transactionManagerProvider) {
        properties.validateForEnabled();
        SqlSessionTemplate sqlSessionTemplate = sqlSessionTemplateProvider.getIfAvailable();
        PlatformTransactionManager transactionManager =
                transactionManagerProvider.getIfAvailable();
        if (sqlSessionTemplate != null && transactionManager != null) {
            return new MyBatisAdminAuditRecorder(sqlSessionTemplate,
                    new TransactionTemplate(transactionManager));
        }
        return new InMemoryAdminAuditRecorder(properties.getAuditCapacity());
    }

    /**
     * 定时对账 CRITICAL 自动冻结监听器。
     *
     * <p>执行语义：</p>
     * <ol>
     *   <li>只响应对账成功且发现 CRITICAL 的报告；</li>
     *   <li>槽尚未冻结时执行 freezeSlot，并写入 AUTO_FREEZE_SLOT 审计；</li>
     *   <li>槽已冻结或报告非 CRITICAL 时不重复动作；</li>
     *   <li>对账执行失败不自动冻结，交由外部告警和人工判断。</li>
     * </ol>
     *
     * <p>该 Bean 实现 {@code ReconciliationAlertListener}，Boot 装配层会把
     * 它与日志监听器、公司告警适配器一起组成 Composite 监听器。手动对账端点
     * 不经过该监听器，仍保持只读。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.auto-freeze", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    @ConditionalOnMissingBean(CriticalReconciliationFreezeListener.class)
    public CriticalReconciliationFreezeListener criticalReconciliationFreezeListener(
            AegisIdService service, AdminAuditRecorder auditRecorder) {
        return new CriticalReconciliationFreezeListener(service, auditRecorder);
    }

    /**
     * 默认事件存储。
     *
     * <p>宿主提供 MyBatis 会话与事务管理器时，P0 事件证据必须自动持久化到
     * {@code id_admin_incident_record}；只有本地演示环境才允许退回内存实现。
     * 该规则防止服务重启后丢失 CRITICAL 证据，但启动日志仍显示成功。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.incident", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    @ConditionalOnMissingBean(AdminIncidentStore.class)
    public AdminIncidentStore adminIncidentStore(
            AdminConsoleProperties properties,
            ObjectProvider<SqlSessionTemplate> sqlSessionTemplateProvider,
            ObjectProvider<PlatformTransactionManager> transactionManagerProvider) {
        properties.validateForEnabled();
        SqlSessionTemplate sqlSessionTemplate = sqlSessionTemplateProvider.getIfAvailable();
        PlatformTransactionManager transactionManager =
                transactionManagerProvider.getIfAvailable();
        if (sqlSessionTemplate != null && transactionManager != null) {
            return new MyBatisAdminIncidentStore(sqlSessionTemplate,
                    new TransactionTemplate(transactionManager));
        }
        return new InMemoryAdminIncidentStore(
                properties.getIncident().getCapacity());
    }

    /**
     * 管理事件服务。
     *
     * <p>事件服务只负责证据落库、恢复建议、工单联动和事件状态机。
     * 外部工单发布器是可选 SPI：宿主未提供时事件仍完整保留，工单状态
     * 保持 NONE；提供后可用同一来源指纹补发工单。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.incident", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    @ConditionalOnMissingBean
    public AdminIncidentService adminIncidentService(
            AdminIncidentStore incidentStore,
            ObjectProvider<AdminIncidentTicketPublisher> ticketPublisherProvider) {
        return new AdminIncidentService(incidentStore,
                ticketPublisherProvider.getIfAvailable());
    }

    /**
     * CRITICAL 对账自动创建 P0 事件。
     *
     * <p>执行语义：</p>
     * <ol>
     *   <li>只处理成功产出的 CRITICAL 报告；</li>
     *   <li>按 scene + slot + checkedAt 的来源指纹幂等；</li>
     *   <li>事件先落库，工单联动 best-effort；</li>
     *   <li>审计 SUBMITTED 写失败时优先保证事件创建，事后重新抛出；</li>
     *   <li>对账执行失败不自动创建事件，避免基础设施抖动放大为事件风暴。</li>
     * </ol>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.incident", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    @ConditionalOnMissingBean(CriticalReconciliationIncidentListener.class)
    public CriticalReconciliationIncidentListener criticalReconciliationIncidentListener(
            AdminIncidentService incidentService,
            AdminAuditRecorder auditRecorder) {
        return new CriticalReconciliationIncidentListener(incidentService,
                auditRecorder);
    }

    /**
     * 默认审批存储。
     *
     * <p>宿主提供 MyBatis 会话与事务管理器时，审批证据自动持久化到
     * {@code id_admin_approval_record}；缺少 DB 基础设施时退回内存实现，
     * 仅适合演示。生产环境不应依赖内存审批记录。</p>
     */
    @Bean
    @ConditionalOnMissingBean(AdminApprovalStore.class)
    public AdminApprovalStore adminApprovalStore(
            AdminConsoleProperties properties,
            ObjectProvider<SqlSessionTemplate> sqlSessionTemplateProvider,
            ObjectProvider<PlatformTransactionManager> transactionManagerProvider) {
        properties.validateForEnabled();
        SqlSessionTemplate sqlSessionTemplate = sqlSessionTemplateProvider.getIfAvailable();
        PlatformTransactionManager transactionManager =
                transactionManagerProvider.getIfAvailable();
        if (sqlSessionTemplate != null && transactionManager != null) {
            return new MyBatisAdminApprovalStore(sqlSessionTemplate,
                    new TransactionTemplate(transactionManager));
        }
        return new InMemoryAdminApprovalStore(properties.getApprovalCapacity());
    }

    /**
     * 内置审批服务。
     *
     * <p>该服务负责提交、审批、拒绝、撤销和一次性消费审批单。宿主可以替换
     * 为公司审批平台适配，但必须保持安全不变量：审批人不能是发起人；
     * 审批目标必须与高危操作完全匹配；APPROVED 只能被消费一次。</p>
     */
    @Bean
    @ConditionalOnMissingBean
    public AdminApprovalService adminApprovalService(AdminApprovalStore approvalStore) {
        return new AdminApprovalService(approvalStore);
    }

    /**
     * 默认槽故障切换会话存储。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>故障切换能力显式开启后才装配；</li>
     *   <li>存在 MyBatis 会话和事务管理器时，使用 DB 持久化；</li>
     *   <li>否则退回内存实现，仅适合本地演示；</li>
     *   <li>宿主自定义实现优先。</li>
     * </ol>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.slot-failover",
            name = "enabled", havingValue = "true")
    @ConditionalOnMissingBean(SlotFailoverStore.class)
    public SlotFailoverStore slotFailoverStore(
            AdminConsoleProperties properties,
            ObjectProvider<SqlSessionTemplate> sqlSessionTemplateProvider,
            ObjectProvider<PlatformTransactionManager> transactionManagerProvider) {
        properties.validateForEnabled();
        SqlSessionTemplate sqlSessionTemplate =
                sqlSessionTemplateProvider.getIfAvailable();
        PlatformTransactionManager transactionManager =
                transactionManagerProvider.getIfAvailable();
        if (sqlSessionTemplate != null && transactionManager != null) {
            return new MyBatisSlotFailoverStore(sqlSessionTemplate,
                    new TransactionTemplate(transactionManager));
        }
        return new InMemorySlotFailoverStore(
                properties.getSlotFailover().getCapacity());
    }

    /**
     * 可选人工隔离适配器。
     *
     * <p>只有同时显式开启 slot-failover.enabled 和
     * manual-isolation-enabled 才创建。生产环境应提供真实适配器 Bean；
     * 该 Bean 会因 @ConditionalOnMissingBean 自动退让。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.slot-failover",
            name = {"enabled", "manual-isolation-enabled"},
            havingValue = "true")
    @ConditionalOnMissingBean(SlotEntryIsolationManager.class)
    public SlotEntryIsolationManager manualSlotEntryIsolationManager() {
        return new ManualSlotEntryIsolationManager();
    }

    /**
     * 槽故障切换编排服务。
     *
     * <p>只有真实或显式启用的人工隔离适配器存在时才装配。没有隔离适配器
     * 时直接暴露 API 会诱导操作员把请求体当物理隔离证据，因此这里选择
     * 不装配而不是创建假实现。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.slot-failover",
            name = "enabled", havingValue = "true")
    @ConditionalOnBean(SlotEntryIsolationManager.class)
    @ConditionalOnMissingBean
    public SlotFailoverService slotFailoverService(
            AegisIdService service,
            SlotEntryIsolationManager isolationManager,
            SlotFailoverStore store) {
        return new SlotFailoverService(service, isolationManager, store);
    }

    /**
     * 默认 DB_ONLY 恢复会话存储。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>恢复编排显式开启后才装配；</li>
     *   <li>存在 MyBatis 会话和事务管理器时，优先持久化到 DB；</li>
     *   <li>否则退回内存实现，仅适合本地演示；</li>
     *   <li>宿主自定义实现优先。</li>
     * </ol>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.slot-recovery",
            name = "enabled", havingValue = "true")
    @ConditionalOnMissingBean(SlotRecoveryStore.class)
    public SlotRecoveryStore slotRecoveryStore(
            AdminConsoleProperties properties,
            ObjectProvider<SqlSessionTemplate> sqlSessionTemplateProvider,
            ObjectProvider<PlatformTransactionManager> transactionManagerProvider) {
        properties.validateForEnabled();
        SqlSessionTemplate sqlSessionTemplate =
                sqlSessionTemplateProvider.getIfAvailable();
        PlatformTransactionManager transactionManager =
                transactionManagerProvider.getIfAvailable();
        if (sqlSessionTemplate != null && transactionManager != null) {
            return new MyBatisSlotRecoveryStore(sqlSessionTemplate,
                    new TransactionTemplate(transactionManager));
        }
        return new InMemorySlotRecoveryStore(
                properties.getSlotRecovery().getCapacity());
    }

    /**
     * 可选人工 Redis 就绪适配器。
     *
     * <p>只有同时显式开启 slot-recovery.enabled 和
     * manual-readiness-enabled 才创建。该适配器不执行真实探测；宿主提供
     * 真实 RedisRecoveryReadinessManager Bean 时会自动退让。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.slot-recovery",
            name = {"enabled", "manual-readiness-enabled"},
            havingValue = "true")
    @ConditionalOnMissingBean(RedisRecoveryReadinessManager.class)
    public RedisRecoveryReadinessManager manualRedisRecoveryReadinessManager() {
        return new ManualRedisRecoveryReadinessManager();
    }

    /**
     * DB_ONLY 恢复编排服务。
     *
     * <p>只有 Redis 就绪适配器和旧入口隔离适配器都存在时才装配。缺少任一
     * 适配器都禁止暴露 API，避免把请求体字段误当成物理证据。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.slot-recovery",
            name = "enabled", havingValue = "true")
    @ConditionalOnBean({RedisRecoveryReadinessManager.class,
            SlotEntryIsolationManager.class})
    @ConditionalOnMissingBean
    public SlotRecoveryService slotRecoveryService(
            AegisIdService service,
            RedisRecoveryReadinessManager readinessManager,
            SlotEntryIsolationManager isolationManager,
            SlotRecoveryStore store) {
        return new SlotRecoveryService(service, readinessManager,
                isolationManager, store);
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

    /**
     * 默认业务 ID 采样对账器。
     *
     * <p>创建条件：</p>
     * <ol>
     *   <li>容器中已有 AegisIdService，可以读取平台权威观测；</li>
     *   <li>宿主提供 BusinessIdSampleReader，可以从业务表或旁路数据源
     *       读取只读样本。</li>
     * </ol>
     *
     * <p>严格连号服务是可选依赖：UNIQUE_TREND 场景不需要它；
     * STRICT_CONTIGUOUS 场景在缺少该服务时，对账器会在执行期明确拒绝，
     * 避免返回无法解释的假健康报告。</p>
     */
    @Bean
    @ConditionalOnBean(BusinessIdSampleReader.class)
    @ConditionalOnMissingBean(BusinessIdSampleReconciler.class)
    public BusinessIdSampleReconciler businessIdSampleReconciler(
            AegisIdService service,
            BusinessIdSampleReader reader,
            ObjectProvider<StrictContiguousIdService> strictServiceProvider) {
        return new BusinessIdSampleReconciler(service, reader,
                strictServiceProvider.getIfAvailable());
    }

    /**
     * 默认业务 ID 抽样对账报告存储。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>宿主自定义 Bean 存在时直接退让；</li>
     *   <li>存在 MyBatis 会话与事务管理器时，选择 DB 持久化实现；</li>
     *   <li>否则退回内存实现，仅用于本地演示或最小控制面验证。</li>
     * </ol>
     *
     * <p>业务对账报告是事故复盘证据。生产环境应确保 MyBatis 基础设施
     * 存在，避免服务重启后无法解释“当时为什么发现 CRITICAL”。</p>
     */
    @Bean
    @ConditionalOnMissingBean(BusinessIdSampleReportStore.class)
    public BusinessIdSampleReportStore businessIdSampleReportStore(
            AdminConsoleProperties properties,
            ObjectProvider<SqlSessionTemplate> sqlSessionTemplateProvider,
            ObjectProvider<PlatformTransactionManager> transactionManagerProvider) {
        properties.validateForEnabled();
        SqlSessionTemplate sqlSessionTemplate =
                sqlSessionTemplateProvider.getIfAvailable();
        PlatformTransactionManager transactionManager =
                transactionManagerProvider.getIfAvailable();
        if (sqlSessionTemplate != null && transactionManager != null) {
            return new MyBatisBusinessIdSampleReportStore(sqlSessionTemplate,
                    new TransactionTemplate(transactionManager));
        }
        return new InMemoryBusinessIdSampleReportStore(
                properties.getBusinessReconciliationCapacity());
    }

    /**
     * 内置管理后台 Web UI。
     *
     * <p>执行边界：</p>
     * <ul>
     *   <li>只返回静态 HTML，不读写 DB / Redis / 权威状态；</li>
     *   <li>页面内的所有数据请求仍走 {@code /api/**}，由服务端安全管理器
     *       完成认证与权限判断；</li>
     *   <li>默认开启，生产可使用 {@code aegis.id.admin.ui.enabled=false}
     *       只保留 API 形态。</li>
     * </ul>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.ui", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    @ConditionalOnMissingBean
    public AegisIdAdminConsoleController aegisIdAdminConsoleController() {
        return new AegisIdAdminConsoleController();
    }

    /**
     * 管理控制器。
     *
     * <p>SegmentReconciler 和 BusinessIdSampleReconciler 都允许为空，由
     * 对应端点显式返回 503。这样不同后端可以按需装配能力，同时调用方
     * 能够明确看到“能力不存在”，而不是得到空结果或假健康报告。</p>
     */
    @Bean
    @ConditionalOnMissingBean
    public AegisIdAdminController aegisIdAdminController(
            AegisIdService service,
            AdminConsoleProperties properties,
            ObjectProvider<SegmentReconciler> reconcilerProvider,
            ObjectProvider<ReconciliationReportStore> reportStoreProvider,
            ObjectProvider<AdminSecurityManager> securityManagerProvider,
            ObjectProvider<StrictContiguousIdService> strictServiceProvider,
            ObjectProvider<BusinessIdSampleReconciler> businessReconcilerProvider,
            ObjectProvider<BusinessIdSampleReportStore> businessReportStoreProvider,
            AdminAuditRecorder auditRecorder,
            AdminApprovalService approvalService) {
        properties.validateForEnabled();
        AdminSecurityManager securityManager = securityManagerProvider.getIfAvailable();
        if (securityManager == null) {
            // EXTERNAL 模式必须显式接入宿主安全系统；启动失败比静默开放
            // 或退回无鉴权更安全，也更容易在部署阶段发现问题。
            throw new BeanCreationException(
                    "aegis-id admin requires an AdminSecurityManager bean; "
                    + "provide an SSO/RBAC adapter or set "
                    + "aegis.id.admin.security.mode=TOKEN with a non-blank token");
        }
        return new AegisIdAdminController(service,
                reconcilerProvider.getIfAvailable(),
                reportStoreProvider.getIfAvailable(), securityManager,
                strictServiceProvider.getIfAvailable(),
                businessReconcilerProvider.getIfAvailable(),
                businessReportStoreProvider.getIfAvailable(), approvalService,
                auditRecorder);
    }

    /**
     * 管理事件控制器。
     *
     * <p>事件 API 独立于主管理控制器，避免把故障处置接口混入日常场景和槽
     * 管理接口。它只提供查询、接手和关闭；高危恢复仍必须走审批与执行接口。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.incident", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    @ConditionalOnMissingBean
    public AegisIdIncidentController aegisIdIncidentController(
            AdminIncidentService incidentService,
            ObjectProvider<AdminSecurityManager> securityManagerProvider,
            AdminAuditRecorder auditRecorder) {
        AdminSecurityManager securityManager = securityManagerProvider.getIfAvailable();
        if (securityManager == null) {
            throw new BeanCreationException(
                    "aegis-id incident API requires an AdminSecurityManager bean");
        }
        return new AegisIdIncidentController(incidentService, securityManager,
                auditRecorder);
    }

    /**
     * 槽故障切换编排控制器。
     *
     * <p>与事件控制器一样独立装配。它只在故障切换能力开启且存在隔离适配器
     * 时创建；提升动作仍复用内置审批服务，保证双人复核和一次性消费。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.slot-failover",
            name = "enabled", havingValue = "true")
    @ConditionalOnBean({SlotFailoverService.class,
            SlotEntryIsolationManager.class})
    @ConditionalOnMissingBean
    public AegisIdSlotFailoverController aegisIdSlotFailoverController(
            SlotFailoverService failoverService,
            ObjectProvider<AdminSecurityManager> securityManagerProvider,
            AdminApprovalService approvalService,
            AdminAuditRecorder auditRecorder) {
        AdminSecurityManager securityManager =
                securityManagerProvider.getIfAvailable();
        if (securityManager == null) {
            throw new BeanCreationException(
                    "aegis-id slot failover API requires an "
                            + "AdminSecurityManager bean");
        }
        return new AegisIdSlotFailoverController(failoverService,
                securityManager, approvalService, auditRecorder);
    }

    /** DB_ONLY 恢复编排控制器；只有服务装配成功后才暴露。 */
    @Bean
    @ConditionalOnBean(SlotRecoveryService.class)
    public AegisIdSlotRecoveryController aegisIdSlotRecoveryController(
            SlotRecoveryService recoveryService,
            AdminSecurityManager securityManager,
            AdminApprovalService approvalService,
            AdminAuditRecorder auditRecorder) {
        return new AegisIdSlotRecoveryController(recoveryService,
                securityManager, approvalService, auditRecorder);
    }

    /**
     * 生产观测报表聚合服务。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>从 AegisIdService 读取场景契约和槽权威状态；</li>
     *   <li>用 ObjectProvider 读取可选证据存储，允许宿主只装配部分能力；
     *       缺失的存储会在报表顶部标记 historyAvailable=false；</li>
     *   <li>校验管理后台阈值后创建只读服务。</li>
     * </ol>
     */
    @Bean
    @ConditionalOnMissingBean
    public ObservationReportService observationReportService(
            AegisIdService service,
            AdminConsoleProperties properties,
            ObjectProvider<ReconciliationReportStore> reportStoreProvider,
            ObjectProvider<SlotFailoverStore> failoverStoreProvider,
            ObjectProvider<SlotRecoveryStore> recoveryStoreProvider) {
        properties.validateForEnabled();
        return new ObservationReportService(service,
                reportStoreProvider.getIfAvailable(),
                failoverStoreProvider.getIfAvailable(),
                recoveryStoreProvider.getIfAvailable(), properties);
    }

    /**
     * 生产观测报表控制器。
     *
     * <p>报表能力与场景、事件和故障编排解耦，管理后台开启即默认可用。
     * 它始终只读，不写审计，也不提供任何修改槽状态的隐藏参数。</p>
     */
    @Bean
    @ConditionalOnBean(ObservationReportService.class)
    public AegisIdObservationController aegisIdObservationController(
            ObservationReportService reportService,
            ObservationTrendService trendService,
            ObjectProvider<ObservationAlertService> alertServiceProvider,
            ObjectProvider<AdminIncidentService> incidentServiceProvider,
            ObjectProvider<ObservationAlertNotificationService>
                    notificationServiceProvider,
            AdminAuditRecorder auditRecorder,
            ObjectProvider<AdminSecurityManager> securityManagerProvider) {
        AdminSecurityManager securityManager =
                securityManagerProvider.getIfAvailable();
        if (securityManager == null) {
            throw new BeanCreationException(
                    "aegis-id observation API requires an "
                            + "AdminSecurityManager bean");
        }
        ObservationAlertService alertService =
                alertServiceProvider.getIfAvailable();
        return new AegisIdObservationController(reportService, trendService,
                alertService, incidentServiceProvider.getIfAvailable(),
                notificationServiceProvider.getIfAvailable(),
                securityManager, auditRecorder);
    }

    /**
     * 默认观测快照存储。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>宿主自定义实现优先；</li>
     *   <li>存在 MyBatis 会话时写入 {@code id_observation_snapshot}；</li>
     *   <li>否则退回内存实现，仅适合演示，容量满时显式拒绝。</li>
     * </ol>
     */
    @Bean
    @ConditionalOnMissingBean(ObservationSnapshotStore.class)
    public ObservationSnapshotStore observationSnapshotStore(
            AdminConsoleProperties properties,
            ObjectProvider<SqlSessionTemplate> sqlSessionTemplateProvider) {
        properties.validateForEnabled();
        SqlSessionTemplate sqlSessionTemplate =
                sqlSessionTemplateProvider.getIfAvailable();
        if (sqlSessionTemplate != null) {
            return new MyBatisObservationSnapshotStore(sqlSessionTemplate);
        }
        return new InMemoryObservationSnapshotStore(
                properties.getObservation().getSnapshotCapacity());
    }

    /** 快照记录服务：只追加时间序列，不推导处置动作。 */
    @Bean
    @ConditionalOnMissingBean
    public ObservationSnapshotService observationSnapshotService(
            ObservationSnapshotStore snapshotStore) {
        return new ObservationSnapshotService(snapshotStore);
    }

    /** 趋势聚合服务：把快照按时间桶聚合成峰值与末值。 */
    @Bean
    @ConditionalOnMissingBean
    public ObservationTrendService observationTrendService(
            ObservationSnapshotStore snapshotStore) {
        return new ObservationTrendService(snapshotStore);
    }

    /** 观测阈值告警服务：只创建 / 复用管理事件，不执行恢复。 */
    @Bean
    @ConditionalOnBean(AdminIncidentService.class)
    @ConditionalOnMissingBean
    public ObservationAlertService observationAlertService(
            AdminIncidentService incidentService,
            AdminConsoleProperties properties) {
        properties.validateForEnabled();
        return new ObservationAlertService(incidentService, properties);
    }

    /**
     * 默认 Webhook 客户端。
     *
     * <p>只在通知能力显式开启时创建。宿主如果已有公司统一 HTTP / IM
     * 网关客户端，可提供自己的 ObservationWebhookClient Bean，本实现
     * 会自动退让。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix =
            "aegis.id.admin.alert-notification", name = "enabled",
            havingValue = "true")
    @ConditionalOnMissingBean(ObservationWebhookClient.class)
    public ObservationWebhookClient observationWebhookClient(
            AdminConsoleProperties properties) {
        properties.validateForEnabled();
        return new HttpUrlObservationWebhookClient(properties);
    }

    /**
     * 观测告警通知服务。
     *
     * <p>服务依赖事件中心，因为通知必须基于已落库的 eventId。若事件
     * 中心被关闭，手动通知端点返回 503，避免把临时内存对象伪装成
     * 可审计告警。</p>
     */
    @Bean
    @ConditionalOnBean(AdminIncidentService.class)
    @ConditionalOnProperty(prefix =
            "aegis.id.admin.alert-notification", name = "enabled",
            havingValue = "true")
    @ConditionalOnMissingBean
    public ObservationAlertNotificationService observationAlertNotificationService(
            AdminConsoleProperties properties,
            ObjectProvider<ObservationWebhookClient>
                    webhookClientProvider) {
        properties.validateForEnabled();
        ObservationWebhookClient client =
                webhookClientProvider.getIfAvailable();
        if (client == null) {
            throw new BeanCreationException(
                    "observation alert notification requires an "
                            + "ObservationWebhookClient bean");
        }
        return new ObservationAlertNotificationService(properties, client);
    }

    /**
     * 周期观测监控任务。
     *
     * <p>先写快照再评估告警。即使告警写入失败，本轮指标仍进入趋势历史，
     * 避免事故窗口在趋势图上消失。任务只依赖观测和事件服务，不直接访问
     * 槽恢复接口。</p>
     */
    @Bean(destroyMethod = "stop")
    @ConditionalOnBean({ObservationReportService.class,
            ObservationSnapshotService.class, ObservationAlertService.class})
    @ConditionalOnProperty(prefix = "aegis.id.admin.observation",
            name = "monitor-enabled", havingValue = "true", matchIfMissing = true)
    @ConditionalOnMissingBean
    public ObservationMonitorJob observationMonitorJob(
            ObservationReportService reportService,
            ObservationSnapshotService snapshotService,
            ObservationAlertService alertService,
            AdminConsoleProperties properties) {
        properties.validateForEnabled();
        ObservationMonitorJob job = new ObservationMonitorJob(reportService,
                snapshotService, alertService, properties);
        job.start();
        return job;
    }

    /**
     * 默认报表导出任务存储。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>宿主自定义实现优先；</li>
     *   <li>存在 MyBatis 会话时持久化到 {@code id_report_export_task}；</li>
     *   <li>否则退回内存实现，仅适合本地演示，容量满时显式拒绝。</li>
     * </ol>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.report-export",
            name = "enabled", havingValue = "true", matchIfMissing = true)
    @ConditionalOnMissingBean(ReportExportStore.class)
    public ReportExportStore reportExportStore(
            AdminConsoleProperties properties,
            ObjectProvider<SqlSessionTemplate> sqlSessionTemplateProvider) {
        properties.validateForEnabled();
        SqlSessionTemplate sqlSessionTemplate =
                sqlSessionTemplateProvider.getIfAvailable();
        if (sqlSessionTemplate != null) {
            return new MyBatisReportExportStore(sqlSessionTemplate);
        }
        return new InMemoryReportExportStore(
                properties.getReportExport().getCapacity());
    }

    /**
     * 报表导出单线程执行器。
     *
     * <p>导出可能读取上千条历史记录并把 CSV 写入 DB。单线程是有意设计：
     * 避免多个管理请求并发导出时放大 DB 压力；任务排队时间可通过列表页
     * 的 PENDING 状态观察。</p>
     */
    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(prefix = "aegis.id.admin.report-export",
            name = "enabled", havingValue = "true", matchIfMissing = true)
    public ExecutorService reportExportExecutor() {
        return Executors.newSingleThreadExecutor(
                new java.util.concurrent.ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable runnable) {
                        Thread thread = new Thread(runnable,
                                "aegis-report-export-worker");
                        thread.setDaemon(true);
                        return thread;
                    }
                });
    }

    /**
     * 报表导出任务服务。
     *
     * <p>观测报表服务和业务报告存储都是可选依赖。缺失时不阻止管理后台
     * 启动，但对应类型任务会以 FAILED 终态结束，并保留明确错误原因。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.report-export",
            name = "enabled", havingValue = "true", matchIfMissing = true)
    @ConditionalOnMissingBean
    public ReportExportService reportExportService(
            ReportExportStore exportStore,
            ExecutorService exportExecutor,
            ObjectProvider<ObservationReportService> observationServiceProvider,
            ObjectProvider<BusinessIdSampleReportStore>
                    businessReportStoreProvider) {
        return new ReportExportService(exportStore,
                observationServiceProvider.getIfAvailable(),
                businessReportStoreProvider.getIfAvailable(), exportExecutor);
    }

    /**
     * 报表导出留存清理任务。
     *
     * <p>只有导出能力开启时才启动。清理按 fixed delay 调度，一次失败不会
     * 停止后续调度；应用关闭时由 Spring 调用 stop 取消线程。</p>
     */
    @Bean(destroyMethod = "stop")
    @ConditionalOnProperty(prefix = "aegis.id.admin.report-export",
            name = "enabled", havingValue = "true", matchIfMissing = true)
    @ConditionalOnMissingBean
    public ReportExportRetentionJob reportExportRetentionJob(
            AdminConsoleProperties properties, ReportExportStore exportStore) {
        properties.validateForEnabled();
        ReportExportRetentionJob job = new ReportExportRetentionJob(
                exportStore,
                properties.getReportExport().getRetentionMillis(),
                properties.getReportExport().getCleanupIntervalMillis());
        job.start();
        return job;
    }

    /**
     * 报表导出控制器。
     *
     * <p>API 与主管理控制器分离，避免主控制器继续膨胀。提交和下载使用
     * 独立权限点，审计只记录任务受理结果，不把 CSV 内容写入审计表。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.admin.report-export",
            name = "enabled", havingValue = "true", matchIfMissing = true)
    @ConditionalOnMissingBean
    public AegisIdReportExportController aegisIdReportExportController(
            ReportExportService exportService,
            AdminSecurityManager securityManager,
            AdminAuditRecorder auditRecorder) {
        return new AegisIdReportExportController(exportService,
                securityManager, auditRecorder);
    }
}
