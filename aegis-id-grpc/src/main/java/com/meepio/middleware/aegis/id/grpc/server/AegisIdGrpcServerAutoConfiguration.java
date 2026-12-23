package com.meepio.middleware.aegis.id.grpc.server;

import com.meepio.middleware.aegis.id.core.AegisIdService;
import io.grpc.ServerBuilder;
import io.grpc.ServerInterceptors;
import io.grpc.inprocess.InProcessServerBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;

/**
 * gRPC 数据面服务端自动装配。
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>宿主必须已有 AegisIdService，本模块不创建权威状态；</li>
 *   <li>显式开启 gRPC server 时校验 Token、端口或 in-process 名称；</li>
 *   <li>为业务实现挂载 Token 拦截器；</li>
 *   <li>创建 SmartLifecycle，由 Spring 管理启动和优雅停机。</li>
 * </ol>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AegisIdGrpcServerProperties.class)
@ConditionalOnClass(ServerBuilder.class)
@ConditionalOnBean(AegisIdService.class)
@ConditionalOnProperty(prefix = "aegis.id.grpc.server", name = "enabled",
        havingValue = "true")
public class AegisIdGrpcServerAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(AegisIdGrpcServerLifecycle.class)
    public AegisIdGrpcServerLifecycle aegisIdGrpcServerLifecycle(
            AegisIdService service,
            AegisIdGrpcServerProperties properties) throws IOException {
        properties.validateForEnabled();

        ServerBuilder<?> builder;
        if (properties.getInProcessName() != null
                && !properties.getInProcessName().trim().isEmpty()) {
            builder = InProcessServerBuilder.forName(
                    properties.getInProcessName().trim());
        } else {
            builder = ServerBuilder.forPort(properties.getPort());
        }
        builder.maxInboundMessageSize(properties.getMaxInboundMessageSize())
                .addService(ServerInterceptors.intercept(
                        new AegisIdGrpcDataService(service),
                        new AegisIdGrpcTokenInterceptor(properties.getToken())));
        return new AegisIdGrpcServerLifecycle(builder.build(),
                properties.getShutdownGraceMillis());
    }
}
