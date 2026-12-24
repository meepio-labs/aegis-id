package com.meepio.middleware.aegis.id.admin.boot;

import com.meepio.middleware.aegis.id.admin.web.AegisIdAdminController;
import com.meepio.middleware.aegis.id.admin.web.AegisIdIncidentController;
import com.meepio.middleware.aegis.id.admin.web.AegisIdAdminConsoleController;
import com.meepio.middleware.aegis.id.admin.security.AdminPermission;
import com.meepio.middleware.aegis.id.admin.security.AdminPrincipal;
import com.meepio.middleware.aegis.id.admin.security.AdminRole;
import com.meepio.middleware.aegis.id.admin.security.AdminSecurityManager;
import com.meepio.middleware.aegis.id.admin.web.AdminAuthenticationException;
import com.meepio.middleware.aegis.id.admin.web.AdminAuthorizationException;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.MyBatisAdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.business.MyBatisBusinessIdSampleReportStore;
import com.meepio.middleware.aegis.id.admin.reconcile.CriticalReconciliationFreezeListener;
import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalService;
import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalStore;
import com.meepio.middleware.aegis.id.admin.approval.InMemoryAdminApprovalStore;
import com.meepio.middleware.aegis.id.admin.approval.MyBatisAdminApprovalStore;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentService;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentStore;
import com.meepio.middleware.aegis.id.admin.incident.CriticalReconciliationIncidentListener;
import com.meepio.middleware.aegis.id.admin.incident.InMemoryAdminIncidentStore;
import com.meepio.middleware.aegis.id.admin.incident.MyBatisAdminIncidentStore;
import com.meepio.middleware.aegis.id.admin.observation.HttpUrlObservationWebhookClient;
import com.meepio.middleware.aegis.id.admin.observation.ObservationReportService;
import com.meepio.middleware.aegis.id.admin.observation.ObservationAlertNotificationService;
import com.meepio.middleware.aegis.id.admin.observation.ObservationWebhookClient;
import com.meepio.middleware.aegis.id.admin.reportexport.InMemoryReportExportStore;
import com.meepio.middleware.aegis.id.admin.reportexport.ReportExportRetentionJob;
import com.meepio.middleware.aegis.id.admin.reportexport.ReportExportService;
import com.meepio.middleware.aegis.id.admin.reportexport.ReportExportStore;
import com.meepio.middleware.aegis.id.admin.failover.ManualSlotEntryIsolationManager;
import com.meepio.middleware.aegis.id.admin.failover.SlotEntryIsolationManager;
import com.meepio.middleware.aegis.id.admin.recovery.InMemorySlotRecoveryStore;
import com.meepio.middleware.aegis.id.admin.recovery.ManualRedisRecoveryReadinessManager;
import com.meepio.middleware.aegis.id.admin.recovery.MyBatisSlotRecoveryStore;
import com.meepio.middleware.aegis.id.admin.recovery.RedisRecoveryReadinessManager;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryService;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryStore;
import com.meepio.middleware.aegis.id.admin.web.AegisIdSlotRecoveryController;
import com.meepio.middleware.aegis.id.admin.web.AegisIdObservationController;
import com.meepio.middleware.aegis.id.admin.web.AegisIdReportExportController;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.reconcile.InMemoryReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSample;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReader;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReconciler;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.business.InMemoryBusinessIdSampleReportStore;
import com.meepio.middleware.aegis.id.core.strict.StrictContiguousIdService;
import com.meepio.middleware.aegis.id.core.service.InMemoryAegisIdService;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.StrictSequenceState;
import com.meepio.middleware.aegis.id.core.model.StrictSequenceStatus;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.After;
import org.junit.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 管理后台自动装配测试。
 *
 * <p>验证安全边界：</p>
 * <ol>
 *   <li>默认关闭，不创建控制面 Bean；</li>
 *   <li>开启但 Token 为空时启动失败；</li>
 *   <li>开启且 Token 非空时创建控制器；</li>
 *   <li>EXTERNAL 模式没有安全管理器时启动失败；</li>
 *   <li>EXTERNAL 模式提供安全管理器时创建控制器。</li>
 * </ol>
 */
public class AegisIdAdminAutoConfigurationTest {

    private ConfigurableApplicationContext context;

    @After
    public void tearDown() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    public void shouldStayDisabledByDefault() {
        context = run();

        try {
            context.getBean(AegisIdAdminController.class);
            fail("admin controller must not be created when disabled");
        } catch (Exception expected) {
            // expected: BeanFactory 会抛 NoSuchBeanDefinitionException。
        }
    }

    @Test
    public void shouldFailToStartWhenEnabledWithoutToken() {
        try {
            SpringApplication application = application();
            application.run("--aegis.id.admin.enabled=true");
            fail("admin console must fail when token is blank");
        } catch (Exception expected) {
            // Spring 会把 IllegalStateException 包装成 BeanCreationException；
            // 测试必须沿异常链找到根因，避免依赖具体包装类型。
            assertTrue(containsRootMessage(expected,
                    "aegis.id.admin.token must not be blank"));
        }
    }

    @Test
    public void shouldCreateControllerWhenEnabledWithToken() {
        context = run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token");

        AegisIdAdminController controller =
                context.getBean(AegisIdAdminController.class);
        assertNotNull(controller);
        assertTrue(context.getBean(ReconciliationReportStore.class)
                instanceof InMemoryReconciliationReportStore);
        assertTrue(context.getBean(AdminApprovalStore.class)
                instanceof InMemoryAdminApprovalStore);
        assertNotNull(context.getBean(AdminApprovalService.class));
    }

    /**
     * 管理后台 Web UI 默认随控制面一起开启。
     *
     * <p>页面本身不包含机密，所有 API 仍需携带凭据；默认开启便于本地
     * 验证和应急排障。</p>
     */
    @Test
    public void shouldCreateConsoleControllerByDefault() {
        context = run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token");

        assertNotNull(context.getBean(AegisIdAdminConsoleController.class));
    }

    /**
     * 宿主可以显式关闭 Web UI，只保留 HTTP API。
     *
     * <p>该开关只影响 /console 页面入口，不会影响任何管理 API 的装配，
     * 也不会改变认证和权限边界。</p>
     */
    @Test
    public void shouldDisableConsoleControllerWhenConfigured() {
        context = run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token",
                "--aegis.id.admin.ui.enabled=false");

        try {
            context.getBean(AegisIdAdminConsoleController.class);
            fail("console controller must not be created when UI is disabled");
        } catch (Exception expected) {
            // expected: BeanFactory 会抛 NoSuchBeanDefinitionException。
        }
    }

    /**
     * 管理后台开启时，默认创建 CRITICAL 自动冻结监听器。
     *
     * <p>默认开启符合 UNIQUE_TREND 的安全语义：发现疑似回退或重叠时，
     * “停止发号”优先于继续暴露重复风险。该 Bean 只有在定时对账同时开启时
     * 才会实际消费报告。</p>
     */
    @Test
    public void shouldCreateCriticalAutoFreezeListenerByDefault() {
        context = run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token");

        assertNotNull(context.getBean(CriticalReconciliationFreezeListener.class));
    }

    /**
     * 管理后台开启时，事件中心默认可用。
     *
     * <p>事件中心默认开启是产品语义：CRITICAL 对账必须留下 P0 证据和恢复
     * 建议。这里验证事件存储、事件服务、自动监听器和独立 HTTP 控制器都完成
     * 装配，避免上线后才发现“有对账、无事件”的断层。</p>
     */
    @Test
    public void shouldCreateIncidentCenterByDefaultWhenAdminEnabled() {
        context = run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token");

        assertTrue(context.getBean(AdminIncidentStore.class)
                instanceof InMemoryAdminIncidentStore);
        assertNotNull(context.getBean(AdminIncidentService.class));
        assertNotNull(context.getBean(
                CriticalReconciliationIncidentListener.class));
        assertNotNull(context.getBean(AegisIdIncidentController.class));
    }

    /**
     * 显式关闭事件中心只适合演练或测试环境。
     *
     * <p>关闭后 CRITICAL 仍会自动冻结槽，但不再生成 P0 事件、恢复建议和
     * 工单联动。该开关不能失效，否则测试环境行为会意外进入生产。</p>
     */
    @Test
    public void shouldDisableIncidentCenterWhenConfigured() {
        context = run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token",
                "--aegis.id.admin.incident.enabled=false");

        try {
            context.getBean(AdminIncidentService.class);
            fail("incident center must not be created when disabled");
        } catch (Exception expected) {
            // expected: BeanFactory 会抛 NoSuchBeanDefinitionException。
        }
    }

    /**
     * 管理后台开启时，生产观测报表必须完整装配。
     *
     * <p>报表是值班解释线上影响的核心入口。这里同时断言聚合服务和
     * 只读 HTTP 控制器存在，防止出现“服务存在但控制台没有入口”的断层。
     * 可选证据存储缺失时服务仍然可用，并在报表顶部明确标记不可用，
     * 这个语义由 ObservationReportServiceTest 单独覆盖。</p>
     */
    @Test
    public void shouldCreateObservationReportWhenAdminEnabled() {
        context = run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token");

        assertNotNull(context.getBean(ObservationReportService.class));
        assertNotNull(context.getBean(AegisIdObservationController.class));
    }

    /**
     * 管理后台开启时，报表异步导出链路必须完整装配。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>创建导出任务存储；</li>
     *   <li>创建单线程导出执行器和服务；</li>
     *   <li>启动留存清理任务；</li>
     *   <li>暴露提交、查询和下载 HTTP API。</li>
     * </ol>
     * <p>该测试防止后续重构时只保留服务而漏掉 Controller 或清理任务，
     * 导致“有导出实现但平台不可用”的断层。</p>
     */
    @Test
    public void shouldCreateReportExportChainWhenAdminEnabled() {
        context = run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token");

        assertTrue(context.getBean(ReportExportStore.class)
                instanceof InMemoryReportExportStore);
        assertNotNull(context.getBean(ReportExportService.class));
        assertNotNull(context.getBean(ReportExportRetentionJob.class));
        assertNotNull(context.getBean(AegisIdReportExportController.class));
    }

    /**
     * 告警通知默认关闭。
     *
     * <p>通知会向外部系统发送生产事件摘要，必须显式配置后才开启。这里
     * 同时验证默认 Webhook 客户端和通知服务都不创建，避免半装配状态
     * 暴露一个看似可用的手动通知 API。</p>
     */
    @Test
    public void shouldNotCreateAlertNotificationByDefault() {
        context = run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token");

        try {
            context.getBean(ObservationWebhookClient.class);
            fail("default webhook client must not be created when disabled");
        } catch (Exception expected) {
            // expected：通知能力默认关闭。
        }
        try {
            context.getBean(ObservationAlertNotificationService.class);
            fail("notification service must not be created when disabled");
        } catch (Exception expected) {
            // expected：通知能力默认关闭。
        }
    }

    /**
     * 显式开启通知后必须完整装配，并注入观测控制器。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>创建默认 JDK Webhook 客户端；</li>
     *   <li>事件中心存在时创建通知服务；</li>
     *   <li>通知服务注入观测控制器的可选字段。</li>
     * </ol>
     * <p>若 Controller 漏注入，API 会表现为 503，而服务 Bean 本身存在，
     * 这种断层只能通过装配测试提前发现。</p>
     */
    @Test
    public void shouldCreateAndInjectAlertNotificationWhenEnabled() {
        context = run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token",
                "--aegis.id.admin.alert-notification.enabled=true",
                "--aegis.id.admin.alert-notification.channels[0].id=main",
                "--aegis.id.admin.alert-notification.channels[0].url=http://example.test/hook",
                "--aegis.id.admin.alert-notification.channels[0].minimum-severity=P2");

        assertTrue(context.getBean(ObservationWebhookClient.class)
                instanceof HttpUrlObservationWebhookClient);
        assertNotNull(context.getBean(ObservationAlertNotificationService.class));
        AegisIdObservationController controller =
                context.getBean(AegisIdObservationController.class);
        Object incidentService = ReflectionTestUtils.getField(
                controller, "incidentService");
        Object notificationService = ReflectionTestUtils.getField(
                controller, "notificationService");

        assertTrue(incidentService instanceof AdminIncidentService);
        assertTrue(notificationService
                instanceof ObservationAlertNotificationService);
    }

    /**
     * 宿主自定义 Webhook 客户端优先，默认 JDK 实现自动退让。
     *
     * <p>公司统一 IM 网关、密钥托管客户端或带连接池的实现都应通过 SPI
     * 注入。若默认实现没有退让，宿主会被迫同时维护两个 HTTP 出口。</p>
     */
    @Test
    public void shouldBackOffDefaultWebhookClientWhenCustomClientExists() {
        SpringApplication application = new SpringApplication(
                TestConfiguration.class, CustomWebhookConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        context = application.run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token",
                "--aegis.id.admin.alert-notification.enabled=true",
                "--aegis.id.admin.alert-notification.channels[0].id=main",
                "--aegis.id.admin.alert-notification.channels[0].url=http://example.test/hook",
                "--aegis.id.admin.alert-notification.channels[0].minimum-severity=P2");

        ObservationWebhookClient client =
                context.getBean(ObservationWebhookClient.class);

        assertTrue(client instanceof RecordingWebhookClient);
        assertNotNull(context.getBean(ObservationAlertNotificationService.class));
    }

    /**
     * 通知开启但没有任何启用通道时必须启动失败。
     *
     * <p>这是显式失败而不是静默可用：否则手动通知 API 会成功返回
     * “attempted=0”，值班会误以为提醒已经送达。</p>
     */
    @Test
    public void shouldFailStartupWhenAlertNotificationHasNoEnabledChannel() {
        try {
            run("--aegis.id.admin.enabled=true",
                    "--aegis.id.admin.token=test-token",
                    "--aegis.id.admin.alert-notification.enabled=true");
            fail("alert notification requires an enabled channel");
        } catch (Exception expected) {
            assertTrue(containsRootMessage(expected,
                    "at least one enabled channel"));
        }
    }

    /**
     * 演练或特殊环境可以显式关闭自动冻结。
     *
     * <p>关闭后平台不会自动修改槽状态，但必须依赖外部告警和人工 Runbook。
     * 该测试防止开关失效后变成不可解释的静默自动化。</p>
     */
    @Test
    public void shouldDisableCriticalAutoFreezeListenerWhenConfigured() {
        context = run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token",
                "--aegis.id.admin.auto-freeze.enabled=false");

        try {
            context.getBean(CriticalReconciliationFreezeListener.class);
            fail("critical auto freeze listener must not be created when disabled");
        } catch (Exception expected) {
            // expected: BeanFactory 会抛 NoSuchBeanDefinitionException。
        }
    }

    /**
     * EXTERNAL 模式表示凭据解析交给宿主安全系统。
     *
     * <p>如果没有 AdminSecurityManager，启动必须失败。这个失败是安全边界：
     * 不能因为静态 Token 为空而静默开放管理面，也不能退回无鉴权模式。</p>
     */
    @Test
    public void shouldFailExternalModeWithoutSecurityManager() {
        try {
            SpringApplication application = application();
            application.run("--aegis.id.admin.enabled=true",
                    "--aegis.id.admin.security.mode=EXTERNAL");
            fail("external mode must fail without an AdminSecurityManager");
        } catch (Exception expected) {
            assertTrue(containsRootMessage(expected,
                    "requires an AdminSecurityManager"));
        }
    }

    /**
     * EXTERNAL 模式配合宿主自定义安全管理器时可以创建控制面。
     *
     * <p>该测试不配置静态 Token，证明 Token 不是 EXTERNAL 模式的必要条件；
     * 凭据解析和授权完全由宿主提供的 AdminSecurityManager 决定。</p>
     */
    @Test
    public void shouldCreateControllerInExternalModeWithCustomManager() {
        SpringApplication application = new SpringApplication(
                TestConfiguration.class, ExternalSecurityConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        context = application.run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.security.mode=EXTERNAL");

        AegisIdAdminController controller =
                context.getBean(AegisIdAdminController.class);
        AdminSecurityManager manager = context.getBean(AdminSecurityManager.class);
        assertNotNull(controller);
        assertNotNull(manager);
        assertNotNull(manager.authenticate("any-sso-ticket"));
    }

    /**
     * 自动装配必须把可选严格连号服务注入控制面。
     *
     * <p>这里通过反射检查私有字段，目的不是测试字段实现细节，而是证明
     * ObjectProvider 的可选依赖没有在装配层丢失；否则运行时只能表现为
     * 严格序列查询 503，问题难以从外部发现。</p>
     */
    @Test
    public void shouldInjectOptionalStrictContiguousService() {
        SpringApplication application = new SpringApplication(
                TestConfiguration.class, StrictServiceConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        context = application.run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token");

        AegisIdAdminController controller =
                context.getBean(AegisIdAdminController.class);
        Object injected = ReflectionTestUtils.getField(
                controller, "strictContiguousIdService");

        assertTrue(injected instanceof StrictContiguousIdService);
    }

    /**
     * 宿主提供业务样本 Reader 时，自动装配应创建业务采样对账器并注入控制面。
     *
     * <p>该测试证明可选能力不会在装配层丢失。若注入失败，端点会表现为
     * 永远 503，而 Bean 表面看起来仍然创建成功，问题不容易从启动日志发现。</p>
     */
    @Test
    public void shouldCreateAndInjectBusinessSampleReconcilerWhenReaderExists() {
        SpringApplication application = new SpringApplication(
                TestConfiguration.class, BusinessReaderConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        context = application.run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token");

        assertNotNull(context.getBean(BusinessIdSampleReconciler.class));
        AegisIdAdminController controller =
                context.getBean(AegisIdAdminController.class);
        Object injected = ReflectionTestUtils.getField(
                controller, "businessIdSampleReconciler");

        assertTrue(injected instanceof BusinessIdSampleReconciler);
    }

    /**
     * 默认业务对账报告存储必须存在，并注入控制面。
     *
     * <p>没有 MyBatis 基础设施时退回内存实现是本地演示语义。关键断言是
     * Bean 不能缺失：否则 POST 能返回报告，但历史列表永远 503，形成
     * “操作成功但证据不可查”的隐性行为。</p>
     */
    @Test
    public void shouldCreateAndInjectInMemoryBusinessReportStoreByDefault() {
        context = run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token");

        BusinessIdSampleReportStore store =
                context.getBean(BusinessIdSampleReportStore.class);
        AegisIdAdminController controller =
                context.getBean(AegisIdAdminController.class);
        Object injected = ReflectionTestUtils.getField(
                controller, "businessReportStore");

        assertTrue(store instanceof InMemoryBusinessIdSampleReportStore);
        assertTrue(injected == store);
    }

    /**
     * 宿主已经提供 MyBatis 会话与事务管理器时，默认审计应自动切换为
     * DB 追加式实现。
     *
     * <p>这个选择非常重要：如果装配层仍然退回内存实现，服务重启后所有
     * 管理操作证据都会丢失，但启动日志不会出现任何错误。该测试把这种
     * “静默降级”变成显式失败。</p>
     */
    @Test
    public void shouldUseMyBatisAuditRecorderWhenInfrastructureExists()
            throws Exception {
        SpringApplication application = new SpringApplication(
                TestConfiguration.class, MyBatisConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        context = application.run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token");

        AdminAuditRecorder recorder = context.getBean(AdminAuditRecorder.class);

        assertTrue(recorder instanceof MyBatisAdminAuditRecorder);
    }

    /**
     * 宿主提供 MyBatis 基础设施时，审批证据也必须选择持久化实现。
     *
     * <p>审批单不仅是操作凭证，也是双人复核的事后证据。若自动装配退回
     * 内存实现，服务重启后审批状态会丢失，已经消费的证据无法解释。
     * 该测试用于防止这种静默降级。</p>
     */
    @Test
    public void shouldUseMyBatisApprovalStoreWhenInfrastructureExists()
            throws Exception {
        SpringApplication application = new SpringApplication(
                TestConfiguration.class, MyBatisConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        context = application.run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token");

        AdminApprovalStore store = context.getBean(AdminApprovalStore.class);

        assertTrue(store instanceof MyBatisAdminApprovalStore);
    }

    /**
     * 宿主提供 MyBatis 基础设施时，P0 事件证据必须持久化。
     *
     * <p>事件是 CRITICAL 差异的结构化证据。如果装配层静默退回内存实现，
     * 服务重启后事件列表为空，但冻结动作和工单链接都无法复盘。该测试用于
     * 防止这类证据丢失。</p>
     */
    @Test
    public void shouldUseMyBatisIncidentStoreWhenInfrastructureExists()
            throws Exception {
        SpringApplication application = new SpringApplication(
                TestConfiguration.class, MyBatisConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        context = application.run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token");

        AdminIncidentStore store = context.getBean(AdminIncidentStore.class);

        assertTrue(store instanceof MyBatisAdminIncidentStore);
    }

    /**
     * DB_ONLY 恢复编排默认必须保持关闭。
     *
     * <p>恢复动作会重新打开 Redis 补段入口，风险高于普通控制面查询。
     * 即使管理后台整体开启，只要未显式配置 slot-recovery.enabled，也不应
     * 创建任何恢复会话存储、服务或 HTTP 入口。</p>
     */
    @Test
    public void shouldKeepSlotRecoveryDisabledByDefault() {
        context = run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token");

        try {
            context.getBean(SlotRecoveryService.class);
            fail("slot recovery must stay disabled by default");
        } catch (Exception expected) {
            // expected: 恢复编排必须显式开启。
        }
    }

    /**
     * 缺少旧入口隔离适配器时不得暴露恢复 API。
     *
     * <p>Redis 就绪适配器可以人工显式开启，但旧入口隔离没有适配器时，
     * 服务无法证明 DB_ONLY 旧入口已经关闭。此时保留存储和人工 readiness
     * Bean 没问题，但必须不创建 SlotRecoveryService 和 HTTP Controller，
     * 避免把请求体证据误当成物理隔离证据。</p>
     */
    @Test
    public void shouldNotCreateSlotRecoveryServiceWithoutIsolationManager() {
        context = run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token",
                "--aegis.id.admin.slot-recovery.enabled=true",
                "--aegis.id.admin.slot-recovery.manual-readiness-enabled=true");

        assertTrue(context.getBean(RedisRecoveryReadinessManager.class)
                instanceof ManualRedisRecoveryReadinessManager);
        assertTrue(context.getBean(SlotRecoveryStore.class)
                instanceof InMemorySlotRecoveryStore);
        try {
            context.getBean(SlotRecoveryService.class);
            fail("slot recovery service requires an isolation manager");
        } catch (Exception expected) {
            // expected: 缺少物理隔离适配器。
        }
    }

    /**
     * 两个物理证据适配器都存在时，恢复编排才完整装配。
     *
     * <p>测试同时使用人工 Redis 就绪适配器和人工隔离适配器，证明开关、
     * SPI 和 Controller 的条件链没有断层。生产应替换为真实探测和路由控制
     * 适配器。</p>
     */
    @Test
    public void shouldCreateSlotRecoveryOrchestrationWhenAdaptersExist() {
        SpringApplication application = new SpringApplication(
                TestConfiguration.class, RecoveryAdaptersConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        context = application.run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token",
                "--aegis.id.admin.slot-recovery.enabled=true");

        assertTrue(context.getBean(SlotRecoveryStore.class)
                instanceof InMemorySlotRecoveryStore);
        assertNotNull(context.getBean(SlotRecoveryService.class));
        assertNotNull(context.getBean(AegisIdSlotRecoveryController.class));
    }

    /**
     * 有 MyBatis 基础设施时，恢复会话必须持久化。
     *
     * <p>RECOVERING 是崩溃窗口，内存会话无法支持跨进程人工对账。若这里
     * 静默退回内存实现，事故后将无法解释审批是否消费、旧入口是否隔离、
     * 权威恢复是否已提交。</p>
     */
    @Test
    public void shouldUseMyBatisSlotRecoveryStoreWhenInfrastructureExists() {
        SpringApplication application = new SpringApplication(
                TestConfiguration.class, MyBatisConfiguration.class,
                RecoveryAdaptersConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        context = application.run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token",
                "--aegis.id.admin.slot-recovery.enabled=true");

        SlotRecoveryStore store = context.getBean(SlotRecoveryStore.class);

        assertTrue(store instanceof MyBatisSlotRecoveryStore);
        assertNotNull(context.getBean(SlotRecoveryService.class));
    }

    /**
     * 有 MyBatis 基础设施时，业务对账报告必须持久化。
     *
     * <p>业务抽样报告常用于事故复盘。如果这里仍退回内存实现，服务重启后
     * 将无法回答 CRITICAL 是何时发现、来自哪个业务数据源。</p>
     */
    @Test
    public void shouldUseMyBatisBusinessReportStoreWhenInfrastructureExists() {
        SpringApplication application = new SpringApplication(
                TestConfiguration.class, MyBatisConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        context = application.run("--aegis.id.admin.enabled=true",
                "--aegis.id.admin.token=test-token");

        BusinessIdSampleReportStore store =
                context.getBean(BusinessIdSampleReportStore.class);
        AegisIdAdminController controller =
                context.getBean(AegisIdAdminController.class);
        Object injected = ReflectionTestUtils.getField(
                controller, "businessReportStore");

        assertTrue(store instanceof MyBatisBusinessIdSampleReportStore);
        assertTrue(injected == store);
    }

    private ConfigurableApplicationContext run(String... properties) {
        SpringApplication application = application();
        return application.run(properties);
    }

    private SpringApplication application() {
        SpringApplication application = new SpringApplication(TestConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        return application;
    }

    private static boolean containsRootMessage(Throwable ex, String expected) {
        Throwable current = ex;
        while (current != null) {
            if (current.getMessage() != null
                    && current.getMessage().contains(expected)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    @Configuration
    @ImportAutoConfiguration(AegisIdAdminAutoConfiguration.class)
    static class TestConfiguration {
        @Bean
        public AegisIdService aegisIdService() {
            return new InMemoryAegisIdService(new AegisIdSettings());
        }
    }

    /** 提供一个只读严格连号服务，用于验证可选注入路径。 */
    @Configuration
    static class StrictServiceConfiguration {
        @Bean
        public StrictContiguousIdService strictContiguousIdService() {
            return new StrictContiguousIdService() {
                @Override
                public long nextId(String sceneId) {
                    throw new UnsupportedOperationException("auto-configuration test");
                }

                @Override
                public Scene getScene(String sceneId) {
                    throw new UnsupportedOperationException("auto-configuration test");
                }

                @Override
                public StrictSequenceState getSequence(String sceneId) {
                    return new StrictSequenceState(sceneId, 0L, 0L,
                            StrictSequenceStatus.ACTIVE);
                }

                @Override
                public void closeScene(String sceneId) {
                    throw new UnsupportedOperationException("auto-configuration test");
                }
            };
        }
    }

    /** 提供一个只读业务样本 Reader，验证可选业务对账能力装配。 */
    @Configuration
    static class BusinessReaderConfiguration {
        @Bean
        public BusinessIdSampleReader businessIdSampleReader() {
            return new BusinessIdSampleReader() {
                @Override
                public String sourceName() {
                    return "test-business-db";
                }

                @Override
                public java.util.List<BusinessIdSample> readSamples(
                        String sceneId, int limit) {
                    return Collections.emptyList();
                }
            };
        }
    }

    /** 提供一个标记型 Webhook SPI 实现，用于验证默认实现退让。 */
    @Configuration
    static class CustomWebhookConfiguration {
        @Bean
        public ObservationWebhookClient observationWebhookClient() {
            return new RecordingWebhookClient();
        }
    }

    /** 测试专用 SPI 标记；不发起网络请求。 */
    static final class RecordingWebhookClient
            implements ObservationWebhookClient {
        @Override
        public com.meepio.middleware.aegis.id.admin.observation
                .ObservationAlertChannelResult send(
                com.meepio.middleware.aegis.id.admin.observation
                        .ObservationAlertNotification notification,
                AdminConsoleProperties.AlertNotification.Channel channel) {
            throw new UnsupportedOperationException("auto-configuration test");
        }
    }

    /**
     * 提供最小 MyBatis 基础设施，模拟宿主已经装配 DB 访问能力。
     *
     * <p>这里不执行任何 SQL；本测试只关心自动装配选择哪个 recorder 实现。
     * SQL 行为由 MyBatisAdminAuditRecorderTest 单独验证。</p>
     */
    @Configuration
    static class MyBatisConfiguration {
        @Bean
        public JdbcDataSource dataSource() {
            JdbcDataSource dataSource = new JdbcDataSource();
            dataSource.setURL("jdbc:h2:mem:aegis_admin_autoconfigure_test;"
                    + "DB_CLOSE_DELAY=-1");
            dataSource.setUser("sa");
            dataSource.setPassword("");
            return dataSource;
        }

        @Bean
        public SqlSessionFactory sqlSessionFactory(
                JdbcDataSource dataSource) throws Exception {
            SqlSessionFactoryBean factoryBean = new SqlSessionFactoryBean();
            factoryBean.setDataSource(dataSource);
            return factoryBean.getObject();
        }

        @Bean
        public SqlSessionTemplate sqlSessionTemplate(
                SqlSessionFactory sqlSessionFactory) {
            return new SqlSessionTemplate(sqlSessionFactory);
        }

        @Bean
        public PlatformTransactionManager transactionManager(
                JdbcDataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }
    }

    /**
     * 模拟宿主 SSO / RBAC 适配。
     *
     * <p>这里返回 VIEWER 主体，认证任意非空 ticket；真实实现应解析公司
     * SSO ticket、校验会话有效性和账号状态，并把公司角色映射为内置权限。</p>
     */
    @Configuration
    static class ExternalSecurityConfiguration {
        @Bean
        public AdminSecurityManager adminSecurityManager() {
            return new AdminSecurityManager() {
                @Override
                public AdminPrincipal authenticate(String presentedToken) {
                    if (presentedToken == null || presentedToken.trim().isEmpty()) {
                        throw new AdminAuthenticationException("SSO ticket is required");
                    }
                    return new AdminPrincipal("sso-user-001", "SSO User",
                            Collections.singleton(AdminRole.VIEWER), "SSO",
                            Collections.<String, String>emptyMap());
                }

                @Override
                public void requirePermission(AdminPrincipal principal,
                        AdminPermission permission) {
                    for (AdminRole role : principal.getRoles()) {
                        if (role.implies(permission)) {
                            return;
                        }
                    }
                    throw new AdminAuthorizationException(
                            "SSO principal lacks " + permission.name());
                }
            };
        }
    }

    /**
     * 提供恢复编排的最小人工适配器。
     *
     * <p>这里只用于装配条件测试；生产必须替换为真实 Redis 探测和入口
     * 隔离实现，不能把人工适配器作为默认安全边界。</p>
     */
    @Configuration
    static class RecoveryAdaptersConfiguration {
        @Bean
        public RedisRecoveryReadinessManager redisRecoveryReadinessManager() {
            return new ManualRedisRecoveryReadinessManager();
        }

        @Bean
        public SlotEntryIsolationManager slotEntryIsolationManager() {
            return new ManualSlotEntryIsolationManager();
        }
    }
}
