package com.meepio.middleware.aegis.id.server.web;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.server.boot.AegisIdServerProperties;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Aegis ID REMOTE 数据面 Controller。
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>校验 Token；</li>
 *   <li>调用本地 AegisIdService.nextId；</li>
 *   <li>把 long ID 转成字符串返回，避免跨语言精度丢失。</li>
 * </ol>
 */
@RestController
@RequestMapping("/api/v1")
public final class AegisIdServerController {
    /** 数据面鉴权请求头。 */
    public static final String TOKEN_HEADER = "X-Aegis-Server-Token";

    /** 本地发号服务。 */
    private final AegisIdService service;

    /** 服务配置。 */
    private final AegisIdServerProperties properties;

    public AegisIdServerController(AegisIdService service,
            AegisIdServerProperties properties) {
        if (service == null) {
            throw new IllegalArgumentException("service must not be null");
        }
        if (properties == null) {
            throw new IllegalArgumentException("properties must not be null");
        }
        this.service = service;
        this.properties = properties;
    }

    /**
     * 返回下一个 ID。
     *
     * @param sceneId 场景 ID
     * @param slotId 逻辑槽 ID
     * @param token 请求 Token
     * @return 字符串形式的 ID 响应
     */
    @GetMapping("/scenes/{sceneId}/slots/{slotId}/next-id")
    public NextIdResponse nextId(
            @PathVariable String sceneId,
            @PathVariable int slotId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        verifyToken(token);
        long id = service.nextId(sceneId, slotId);
        return new NextIdResponse(sceneId, slotId, id,
                System.currentTimeMillis());
    }

    /** Token 校验失败。 */
    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<String> unauthorized(UnauthorizedException error) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(error.getMessage());
    }

    /** 发号服务异常映射为 409，避免把业务冲突伪装成通用 500。 */
    @ExceptionHandler(AegisIdException.class)
    public ResponseEntity<String> conflict(AegisIdException error) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(error.getMessage());
    }

    private void verifyToken(String token) {
        String expected = properties.getToken();
        if (expected == null || expected.trim().isEmpty()) {
            throw new UnauthorizedException("server token is not configured");
        }
        if (token == null
                || !MessageDigest.isEqual(
                        expected.getBytes(StandardCharsets.UTF_8),
                        token.getBytes(StandardCharsets.UTF_8))) {
            throw new UnauthorizedException("invalid server token");
        }
    }

    /** 内部未授权异常。 */
    private static final class UnauthorizedException extends RuntimeException {
        private UnauthorizedException(String message) {
            super(message);
        }
    }
}
