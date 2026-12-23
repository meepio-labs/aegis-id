package com.meepio.middleware.aegis.id.admin.boot;

import com.meepio.middleware.aegis.id.admin.web.AegisIdAdminController;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.reconcile.InMemoryReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.service.InMemoryAegisIdService;
import org.junit.After;
import org.junit.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 管理后台自动装配测试。
 *
 * <p>验证三个安全边界：</p>
 * <ol>
 *   <li>默认关闭，不创建控制面 Bean；</li>
 *   <li>开启但 Token 为空时启动失败；</li>
 *   <li>开启且 Token 非空时创建控制器。</li>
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
}
