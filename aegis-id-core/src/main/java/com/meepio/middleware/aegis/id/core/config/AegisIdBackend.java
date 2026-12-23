package com.meepio.middleware.aegis.id.core.config;

/** Aegis ID 运行后端。 */
public enum AegisIdBackend {
    /** 单进程内存实现，仅用于本地开发和测试。 */
    MEMORY,

    /**
     * DB 权威 + Redis 拆段 + JVM 本地双缓冲。
     *
     * <p>DB 层使用 MyBatis 访问。该后端只代表装配形态，不改变 SLA：
     * 异步 Redis 故障检测前仍可能存在重复窗口，业务唯一索引仍是最后防线。</p>
     */
    MYBATIS_REDIS
}
