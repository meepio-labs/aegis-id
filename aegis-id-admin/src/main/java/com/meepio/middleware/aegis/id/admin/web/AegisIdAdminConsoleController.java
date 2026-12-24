package com.meepio.middleware.aegis.id.admin.web;

import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StreamUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Aegis ID 管理后台 Web 控制器。
 *
 * <p>该控制器只负责把随 jar 发布的单页控制台返回给浏览器，不提供任何
 * 数据面或控制面业务能力。页面本身不包含机密信息，所有敏感操作都会由
 * 浏览器继续调用 {@code /api/**}，并接受 {@link com.meepio.middleware.aegis.id.admin.security.AdminSecurityManager}
 * 的认证和权限校验。</p>
 *
 * <p>页面资源放在 classpath 的 {@code aegis-admin/console.html}，而不是
 * Spring Boot 默认 static 目录。这样可以保证：</p>
 * <ol>
 *   <li>资源不会在管理后台关闭时被宿主应用的静态资源映射直接暴露；</li>
 *   <li>页面只能通过本控制器访问，是否开放由 {@code aegis.id.admin.ui.enabled}
 *       与管理后台总开关共同决定；</li>
 *   <li>页面内容不经过模板引擎，保持 Java 8、Spring Boot 2/3/4 兼容。</li>
 * </ol>
 */
@RestController
@RequestMapping("/console")
public final class AegisIdAdminConsoleController {

    /** 控制台单页资源位置；放在非 static 目录，避免绕过装配开关。 */
    private static final String CONSOLE_RESOURCE = "aegis-admin/console.html";

    /** 启动时读取并缓存的 HTML 内容，避免每次请求重复解析 classpath。 */
    private final String consoleHtml;

    public AegisIdAdminConsoleController() {
        ClassPathResource resource = new ClassPathResource(CONSOLE_RESOURCE);
        if (!resource.exists()) {
            throw new IllegalStateException(
                    "aegis-id admin console resource is missing: "
                            + CONSOLE_RESOURCE);
        }
        try {
            InputStream inputStream = resource.getInputStream();
            try {
                this.consoleHtml = StreamUtils.copyToString(inputStream,
                        StandardCharsets.UTF_8);
            } finally {
                inputStream.close();
            }
        } catch (IOException ex) {
            throw new IllegalStateException(
                    "aegis-id admin console resource cannot be read", ex);
        }
    }

    /**
     * 返回管理后台单页应用。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>浏览器访问 {@code /console} 或 {@code /console/}；</li>
     *   <li>本方法返回缓存的 HTML；</li>
     *   <li>页面内的 JavaScript 再携带 {@code X-Aegis-Admin-Token}
     *       调用各个管理 API；</li>
     *   <li>认证失败、权限不足或业务冲突由对应 API 返回 401/403/409。</li>
     * </ol>
     */
    @GetMapping({"", "/"})
    public ResponseEntity<String> console() {
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_HTML)
                .body(consoleHtml);
    }
}
