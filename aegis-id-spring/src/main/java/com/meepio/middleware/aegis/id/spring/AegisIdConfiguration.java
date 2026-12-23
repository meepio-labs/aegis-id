package com.meepio.middleware.aegis.id.spring;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.authority.AegisIdAuthority;
import com.meepio.middleware.aegis.id.core.config.AegisIdBackend;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.intent.AllocationIntentStore;
import com.meepio.middleware.aegis.id.core.intent.RangeAuthorizationIntentStore;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;
import com.meepio.middleware.aegis.id.core.service.InMemoryAegisIdService;
import com.meepio.middleware.aegis.id.core.service.LayeredAegisIdService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Aegis ID 的纯 Spring 装配入口。
 *
 * <p>该配置类只负责把已经存在的领域对象组装成 {@link AegisIdService}：
 * DB 权威仓储、Redis 拆段器和 JVM 意图存储仍由应用显式提供。这样做的目的
 * 是把 Spring 的依赖装配和发号协议本身解耦：</p>
 *
 * <ul>
 *   <li>{@code MEMORY}：单进程测试或本地演示，没有跨进程唯一性承诺；</li>
 *   <li>{@code MYBATIS_REDIS}：生产分层模式，DB 保存权威边界，
 *       Redis 只在授权范围内拆段，JVM 本地消费已合法领取的号段。</li>
 * </ul>
 *
 * <p>启动时会调用 {@code recoverPendingAllocations()}。该方法只恢复
 * “请求前已持久化的 alloc_id”，用于确认超时结果；恢复出的旧号段仅用于审计，
 * 不会重新进入 JVM 双缓冲，避免旧进程残留状态与新进程同时发号。</p>
 */
@Configuration
public class AegisIdConfiguration {

    @Bean
    public AegisIdService aegisIdService(AegisIdSettings settings,
            ObjectProvider<AegisIdAuthority> authorityProvider,
            ObjectProvider<SegmentAllocator> allocatorProvider,
            ObjectProvider<AllocationIntentStore> intentStoreProvider,
            ObjectProvider<RangeAuthorizationIntentStore> rangeIntentStoreProvider) {
        if (settings.getBackend() == null
                || settings.getBackend() == AegisIdBackend.MEMORY) {
            return new InMemoryAegisIdService(settings);
        }

        AegisIdAuthority authority = authorityProvider.getIfAvailable();
        SegmentAllocator allocator = allocatorProvider.getIfAvailable();
        AllocationIntentStore intentStore = intentStoreProvider.getIfAvailable();
        RangeAuthorizationIntentStore rangeIntentStore =
                rangeIntentStoreProvider.getIfAvailable();
        if (authority == null || allocator == null || intentStore == null) {
            throw new AegisIdException("MYBATIS_REDIS backend requires AegisIdAuthority, "
                    + "SegmentAllocator and AllocationIntentStore beans");
        }
        LayeredAegisIdService service = new LayeredAegisIdService(authority, allocator,
                intentStore, settings.getAllocBatchSize(), settings.getConsumer(),
                rangeIntentStore);
        service.recoverPendingAllocations();
        return service;
    }
}
