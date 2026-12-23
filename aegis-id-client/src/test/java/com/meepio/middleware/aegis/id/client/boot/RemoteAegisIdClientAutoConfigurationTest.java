package com.meepio.middleware.aegis.id.client.boot;

import com.meepio.middleware.aegis.id.client.AegisIdClient;
import com.meepio.middleware.aegis.id.client.RemoteAegisIdClient;
import com.meepio.middleware.aegis.id.client.transport.HttpUrlConnectionTransport;
import com.meepio.middleware.aegis.id.registry.InMemoryServiceRegistryClient;
import com.meepio.middleware.aegis.id.registry.RoundRobinServiceEndpointSelector;
import com.meepio.middleware.aegis.id.registry.ServiceEndpointSelector;
import com.meepio.middleware.aegis.id.registry.ServiceInstanceInfo;
import com.meepio.middleware.aegis.id.registry.ServiceRegistryClient;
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

/** REMOTE 客户端自动装配测试。 */
public class RemoteAegisIdClientAutoConfigurationTest {
    private ConfigurableApplicationContext context;

    @After
    public void tearDown() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    public void shouldStayDisabledInLocalMode() {
        context = run();

        try {
            context.getBean(AegisIdClient.class);
            fail("LOCAL mode must not create remote client");
        } catch (Throwable expected) {
            // expected
        }
    }

    @Test
    public void shouldFailWhenRemoteModeHasNoEndpointSelector() {
        try {
            context = runWithoutRegistry("--aegis.id.client.mode=REMOTE",
                    "--aegis.id.client.remote.token=test-token");
            fail("remote mode without selector must fail");
        } catch (Throwable expected) {
            assertTrue(containsRootMessage(expected, "ServiceEndpointSelector"));
        }
    }

    @Test
    public void shouldFailWhenRemoteModeHasBlankToken() {
        try {
            run("--aegis.id.client.mode=REMOTE",
                    "--aegis.id.client.remote.service-name=aegis-id-server");
            fail("blank token must fail");
        } catch (Exception expected) {
            assertTrue(containsRootMessage(expected,
                    "aegis.id.client.remote.token must not be blank"));
        }
    }

    @Test
    public void shouldCreateDefaultSelectorTransportAndClient() {
        context = run("--aegis.id.client.mode=REMOTE",
                "--aegis.id.client.remote.token=test-token");

        assertNotNull(context.getBean(RoundRobinServiceEndpointSelector.class));
        assertNotNull(context.getBean(HttpUrlConnectionTransport.class));
        AegisIdClient client = context.getBean(AegisIdClient.class);
        assertTrue(client instanceof RemoteAegisIdClient);
    }

    @Test
    public void shouldAllowCustomSelectorWithoutRegistryClient() {
        context = SpringApplication.run(TestConfigurationWithCustomSelector.class,
                "--aegis.id.client.mode=REMOTE",
                "--aegis.id.client.remote.token=test-token",
                "--spring.main.web-application-type=none");

        assertNotNull(context.getBean(AegisIdClient.class));
        assertNotNull(context.getBean(CustomSelector.class));
    }

    @Test
    public void shouldAllowRemoteClientExplicitlyDisabled() {
        context = run("--aegis.id.client.mode=REMOTE",
                "--aegis.id.client.remote.enabled=false",
                "--aegis.id.client.remote.token=test-token");

        try {
            context.getBean(AegisIdClient.class);
            fail("remote client can be explicitly disabled");
        } catch (Exception expected) {
            // expected
        }
    }

    private ConfigurableApplicationContext run(String... properties) {
        SpringApplication application = new SpringApplication(TestConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        return application.run(properties);
    }

    private ConfigurableApplicationContext runWithoutRegistry(String... properties) {
        SpringApplication application =
                new SpringApplication(TestConfigurationWithoutRegistry.class);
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
    @ImportAutoConfiguration(RemoteAegisIdClientAutoConfiguration.class)
    static class TestConfiguration {
        @Bean
        public ServiceRegistryClient serviceRegistryClient() {
            InMemoryServiceRegistryClient client = new InMemoryServiceRegistryClient();
            client.register(ServiceInstanceInfo.builder()
                    .serviceName("aegis-id-server")
                    .instanceId("instance-1")
                    .host("127.0.0.1")
                    .port(8080)
                    .protocol("HTTP")
                    .version("1.0.0")
                    .build());
            return client;
        }
    }

    @Configuration
    @ImportAutoConfiguration(RemoteAegisIdClientAutoConfiguration.class)
    static class TestConfigurationWithoutRegistry {
        // 场景：REMOTE 模式既没有自定义 selector，也没有注册中心客户端。
    }

    @Configuration
    @ImportAutoConfiguration(RemoteAegisIdClientAutoConfiguration.class)
    static class TestConfigurationWithCustomSelector {
        @Bean
        public ServiceEndpointSelector serviceEndpointSelector() {
            return new CustomSelector();
        }
    }

    /** 自定义选择器标记。 */
    static final class CustomSelector implements ServiceEndpointSelector {
        @Override
        public ServiceInstanceInfo select(String serviceName) {
            throw new UnsupportedOperationException("not used in auto-config test");
        }

        @Override
        public void markFailure(ServiceInstanceInfo instance, Throwable error) {
            // not used in auto-config test
        }
    }
}
