package com.meepio.middleware.aegis.id.grpc.client;

import com.meepio.middleware.aegis.id.client.AegisIdClient;
import com.meepio.middleware.aegis.id.client.boot.RemoteAegisIdClientAutoConfiguration;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.grpc.server.AegisIdGrpcServerAutoConfiguration;
import com.meepio.middleware.aegis.id.grpc.server.AegisIdGrpcServerLifecycle;
import io.grpc.ManagedChannel;
import org.junit.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * gRPC 客户端自动装配优先级测试。
 *
 * <p>验证目标：</p>
 * <ol>
 *   <li>显式开启 gRPC 时优先创建 gRPC 客户端，而不是 HTTP REMOTE 客户端；</li>
 *   <li>gRPC 服务端随 Spring 生命周期启动；</li>
 *   <li>配置缺失或冲突时快速失败，避免运行期才暴露。</li>
 * </ol>
 */
public class AegisIdGrpcClientAutoConfigurationTest {

    @Test
    public void shouldPreferGrpcClientOverHttpRemoteClient() {
        String inProcessName = "aegis-autoconfig-" + UUID.randomUUID();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        AegisIdGrpcServerAutoConfiguration.class,
                        AegisIdGrpcClientAutoConfiguration.class,
                        RemoteAegisIdClientAutoConfiguration.class))
                .withUserConfiguration(ServiceConfiguration.class)
                .withPropertyValues(
                        "aegis.id.client.mode=REMOTE",
                        "aegis.id.client.remote.enabled=true",
                        "aegis.id.client.remote.token=http-token",
                        "aegis.id.grpc.server.enabled=true",
                        "aegis.id.grpc.server.in-process-name=" + inProcessName,
                        "aegis.id.grpc.server.token=grpc-token",
                        "aegis.id.grpc.client.enabled=true",
                        "aegis.id.grpc.client.in-process-name=" + inProcessName,
                        "aegis.id.grpc.client.token=grpc-token")
                .run(context -> {
                    assertThat(context).hasSingleBean(AegisIdClient.class);
                    assertThat(context.getBean(AegisIdClient.class))
                            .isInstanceOf(AegisIdGrpcClient.class);
                    assertThat(context).hasSingleBean(ManagedChannel.class);
                    assertThat(context).hasSingleBean(
                            AegisIdGrpcServerLifecycle.class);
                    assertThat(context.getBean(AegisIdGrpcServerLifecycle.class)
                            .isRunning()).isTrue();
                });
    }

    @Test
    public void shouldFailWhenServerTokenIsBlank() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        AegisIdGrpcServerAutoConfiguration.class,
                        AegisIdGrpcClientAutoConfiguration.class))
                .withUserConfiguration(ServiceConfiguration.class)
                .withPropertyValues(
                        "aegis.id.grpc.server.enabled=true",
                        "aegis.id.grpc.server.in-process-name=test-server",
                        "aegis.id.grpc.client.enabled=true",
                        "aegis.id.grpc.client.in-process-name=test-server",
                        "aegis.id.grpc.client.token=grpc-token")
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .hasMessageContaining("grpc.server.token must not be blank"));
    }

    @Test
    public void shouldFailWhenClientTargetAndInProcessNameConflict() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        AegisIdGrpcClientAutoConfiguration.class))
                .withPropertyValues(
                        "aegis.id.grpc.client.enabled=true",
                        "aegis.id.grpc.client.target=127.0.0.1:9090",
                        "aegis.id.grpc.client.in-process-name=test-server",
                        "aegis.id.grpc.client.token=grpc-token")
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .hasMessageContaining(
                                "set exactly one of aegis.id.grpc.client.target"));
    }

    @Configuration(proxyBeanMethods = false)
    static class ServiceConfiguration {
        @Bean
        public AegisIdService aegisIdService() {
            return mock(AegisIdService.class);
        }
    }
}
