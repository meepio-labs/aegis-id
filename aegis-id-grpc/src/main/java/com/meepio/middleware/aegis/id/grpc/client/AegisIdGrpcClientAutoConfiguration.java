package com.meepio.middleware.aegis.id.grpc.client;

import com.meepio.middleware.aegis.id.client.AegisIdClient;
import com.meepio.middleware.aegis.id.client.boot.RemoteAegisIdClientAutoConfiguration;
import com.meepio.middleware.aegis.id.grpc.proto.AegisIdDataServiceGrpc;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.inprocess.InProcessChannelBuilder;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * gRPC 客户端自动装配。
 *
 * <p>装配顺序放在 HTTP REMOTE 客户端之前：显式开启 gRPC 客户端时优先创建
 * gRPC 实现；如果宿主已有 AegisIdClient Bean，则保持宿主选择，不重复创建。</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AegisIdGrpcClientProperties.class)
@ConditionalOnClass(AegisIdDataServiceGrpc.class)
@AutoConfigureBefore(RemoteAegisIdClientAutoConfiguration.class)
@ConditionalOnProperty(prefix = "aegis.id.grpc.client", name = "enabled",
        havingValue = "true")
public class AegisIdGrpcClientAutoConfiguration {

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnMissingBean(ManagedChannel.class)
    public ManagedChannel aegisIdGrpcChannel(
            AegisIdGrpcClientProperties properties) {
        properties.validateForEnabled();
        if (properties.getInProcessName() != null
                && !properties.getInProcessName().trim().isEmpty()) {
            return InProcessChannelBuilder.forName(
                            properties.getInProcessName().trim())
                    .maxInboundMessageSize(properties.getMaxInboundMessageSize())
                    .build();
        }
        ManagedChannelBuilder<?> builder = ManagedChannelBuilder
                .forTarget(properties.getTarget().trim())
                .maxInboundMessageSize(properties.getMaxInboundMessageSize());
        if (properties.isPlaintext()) {
            builder.usePlaintext();
        }
        return builder.build();
    }

    @Bean
    @ConditionalOnMissingBean(AegisIdClient.class)
    public AegisIdClient aegisIdGrpcClient(
            ManagedChannel channel,
            AegisIdGrpcClientProperties properties) {
        properties.validateForEnabled();
        return new AegisIdGrpcClient(channel, properties.getToken(),
                properties.getDeadlineMillis());
    }
}
