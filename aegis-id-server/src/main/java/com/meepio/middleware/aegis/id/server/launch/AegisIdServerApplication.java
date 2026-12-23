package com.meepio.middleware.aegis.id.server.launch;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Aegis ID REMOTE 数据面服务启动入口。
 *
 * <p>该模块复用现有 starter 的 AegisIdService 装配，只改变调用边界：
 * 调用方通过 HTTP 访问本服务，服务内部仍使用 JVM 双缓冲发号。</p>
 */
@SpringBootApplication
public class AegisIdServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(AegisIdServerApplication.class, args);
    }
}
