package com.meepio.middleware.aegis.id.admin.web;

import com.meepio.middleware.aegis.id.admin.api.ErrorResponse;
import com.meepio.middleware.aegis.id.core.AegisIdException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * 管理 API 的统一异常映射。
 *
 * <p>异常处理原则：</p>
 * <ul>
 *   <li>鉴权问题返回 401；</li>
 *   <li>已认证但权限不足返回 403；</li>
 *   <li>请求字段错误返回 400；</li>
 *   <li>资源不存在返回 404；</li>
 *   <li>状态冲突、CAS 失败、幂等冲突返回 409；</li>
 *   <li>对账组件缺失返回 503。</li>
 * </ul>
 */
@ControllerAdvice
public final class AdminApiExceptionHandler {

    @ExceptionHandler(AdminAuthenticationException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    @ResponseBody
    public ErrorResponse unauthorized(AdminAuthenticationException ex) {
        return new ErrorResponse("UNAUTHORIZED", ex.getMessage());
    }

    @ExceptionHandler(AdminAuthorizationException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    @ResponseBody
    public ErrorResponse forbidden(AdminAuthorizationException ex) {
        return new ErrorResponse("FORBIDDEN", ex.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    @ResponseBody
    public ErrorResponse badRequest(IllegalArgumentException ex) {
        return new ErrorResponse("INVALID_ARGUMENT", ex.getMessage());
    }

    /**
     * 映射状态冲突。
     *
     * <p>审批单已决策、已消费、并发 CAS 失败等场景不能被客户端简单重试；
     * 必须重新读取当前状态并按新证据决策。</p>
     */
    @ExceptionHandler(IllegalStateException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    @ResponseBody
    public ErrorResponse conflict(IllegalStateException ex) {
        return new ErrorResponse("CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(AdminReconciliationUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    @ResponseBody
    public ErrorResponse unavailable(AdminReconciliationUnavailableException ex) {
        return new ErrorResponse("RECONCILER_UNAVAILABLE", ex.getMessage());
    }

    @ExceptionHandler(AdminStrictContiguousUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    @ResponseBody
    public ErrorResponse strictContiguousUnavailable(
            AdminStrictContiguousUnavailableException ex) {
        return new ErrorResponse("STRICT_CONTIGUOUS_UNAVAILABLE", ex.getMessage());
    }

    @ExceptionHandler(AdminObservationAlertUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    @ResponseBody
    public ErrorResponse observationAlertUnavailable(
            AdminObservationAlertUnavailableException ex) {
        return new ErrorResponse("OBSERVATION_ALERT_UNAVAILABLE",
                ex.getMessage());
    }

    @ExceptionHandler(AdminObservationNotificationUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    @ResponseBody
    public ErrorResponse observationNotificationUnavailable(
            AdminObservationNotificationUnavailableException ex) {
        return new ErrorResponse("OBSERVATION_NOTIFICATION_UNAVAILABLE",
                ex.getMessage());
    }

    /**
     * 映射底层 Aegis ID 异常。
     *
     * <p>core 目前没有结构化错误码，因此按稳定消息前缀分类。没有匹配到
     * not found / conflict 语义的异常返回 500，避免把未知基础设施错误伪装成
     * 可重试的客户端错误。</p>
     */
    @ExceptionHandler(AegisIdException.class)
    @ResponseBody
    public ResponseEntity<ErrorResponse> aegisError(AegisIdException ex) {
        String message = ex.getMessage() == null ? "" : ex.getMessage();
        if (message.contains("not found")) {
            // Spring 5 使用 status(HttpStatus)，Spring 6/7 使用 status(HttpStatusCode)。
            // 两者的字节码方法签名不同；status(int) 在 5/6/7 均存在，可保证
            // Java 8 编译产物在 Boot 2/3/4 下使用同一份二进制兼容调用。
            return ResponseEntity.status(HttpStatus.NOT_FOUND.value())
                    .body(new ErrorResponse("NOT_FOUND", message));
        }
        if (isConflict(message)) {
            // 同上：用 int 状态码规避跨 Spring 大版本的方法签名变化。
            return ResponseEntity.status(HttpStatus.CONFLICT.value())
                    .body(new ErrorResponse("CONFLICT", message));
        }
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR.value())
                .body(new ErrorResponse("AEGIS_ID_ERROR", message));
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    @ResponseBody
    public ErrorResponse unexpected(Exception ex) {
        return new ErrorResponse("INTERNAL_ERROR", ex.getMessage());
    }

    private static boolean isConflict(String message) {
        return message.contains("already exists")
                || message.contains("conflict")
                || message.contains("stale epoch")
                || message.contains("terminal")
                || message.contains("not frozen")
                || message.contains("not active")
                || message.contains("not allocatable")
                || message.contains("must not go backwards");
    }
}
