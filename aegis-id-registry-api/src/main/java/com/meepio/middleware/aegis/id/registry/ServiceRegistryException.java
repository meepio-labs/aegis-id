package com.meepio.middleware.aegis.id.registry;

/**
 * 注册中心适配的统一运行时异常。
 *
 * <p>适配层必须把具体注册中心异常包装成该类型，避免调用方感知原生 SDK。</p>
 */
public final class ServiceRegistryException extends RuntimeException {
    public ServiceRegistryException(String message) {
        super(message);
    }

    public ServiceRegistryException(String message, Throwable cause) {
        super(message, cause);
    }
}
