package com.meepio.middleware.aegis.id.example;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Aegis ID 示例应用。
 *
 * <p>默认使用 MEMORY 后端，目的是演示 Spring Boot 自动装配和 API 形态，
 * 不代表生产唯一性。生产接入应选择 MYBATIS_REDIS，并提供数据库、事务和
 * Redis 脚本执行器相关 Bean。</p>
 */
@SpringBootApplication
public class AegisIdExampleApplication {

    public static void main(String[] args) {
        SpringApplication.run(AegisIdExampleApplication.class, args);
    }
}
