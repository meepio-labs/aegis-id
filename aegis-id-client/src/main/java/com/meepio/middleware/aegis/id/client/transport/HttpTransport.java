package com.meepio.middleware.aegis.id.client.transport;

/**
 * HTTP 传输 SPI。
 *
 * <p>默认实现基于 JDK {@code HttpURLConnection}，不引入第三方 HTTP 客户端。
 * 业务应用已经使用 OkHttp、Apache HttpClient 或公司统一网关 SDK 时，可以替换
 * 该 Bean；上层客户端会保留注册中心端点选择、安全重试和响应校验逻辑。</p>
 */
public interface HttpTransport {
    /**
     * 执行请求。
     *
     * <p>实现必须在无法连接时抛出
     * {@code HttpTransportException(requestDelivered=false)}；读响应阶段失败或
     * 响应体异常必须标记 {@code requestDelivered=true}。该标记决定客户端能否
     * 自动换端点重试，不能随意填写。</p>
     *
     * @param request 请求
     * @return 响应
     */
    HttpResponse execute(HttpRequest request);
}
