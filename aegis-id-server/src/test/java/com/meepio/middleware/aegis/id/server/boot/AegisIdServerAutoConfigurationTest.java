package com.meepio.middleware.aegis.id.server.boot;

import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.service.InMemoryAegisIdService;
import com.meepio.middleware.aegis.id.server.web.AegisIdServerController;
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

/** REMOTE 服务自动装配测试。 */
public class AegisIdServerAutoConfigurationTest {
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
            context.getBean(AegisIdServerController.class);
            fail("server controller must not be created when disabled");
        } catch (Exception expected) {
            // expected
        }
    }

    @Test
    public void shouldFailWhenEnabledWithoutToken() {
        try {
            run("--aegis.id.server.enabled=true");
            fail("server must fail when token is blank");
        } catch (Exception expected) {
            assertTrue(containsRootMessage(expected,
                    "aegis.id.server.token must not be blank"));
        }
    }

    @Test
    public void shouldCreateControllerWhenEnabledWithToken() {
        context = run("--aegis.id.server.enabled=true",
                "--aegis.id.server.token=test-token");

        AegisIdServerController controller =
                context.getBean(AegisIdServerController.class);
        assertNotNull(controller);
    }

    private ConfigurableApplicationContext run(String... properties) {
        SpringApplication application = new SpringApplication(TestConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        return application.run(properties);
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
    @ImportAutoConfiguration(AegisIdServerAutoConfiguration.class)
    static class TestConfiguration {
        @Bean
        public AegisIdService aegisIdService() {
            return new InMemoryAegisIdService(new AegisIdSettings());
        }
    }
}
