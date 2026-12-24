package com.meepio.middleware.aegis.id.admin.observation;

import com.meepio.middleware.aegis.id.admin.boot.AdminConsoleProperties;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentCreationRequest;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentRecord;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentService;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentSeverity;
import com.meepio.middleware.aegis.id.admin.incident.InMemoryAdminIncidentStore;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * JDK Webhook 客户端协议测试。
 *
 * <p>该测试启动本地 HTTP 服务，验证真实网络调用中的四个关键边界：</p>
 * <ol>
 *   <li>2xx 响应视为 SUCCESS，且 JSON 字段完整；</li>
 *   <li>非 2xx 响应只标记 FAILED，不抛异常阻断其他通道；</li>
 *   <li>secret-header 必须原样传给外部网关；</li>
 *   <li>连接失败转换为通道失败结果，管理面请求线程不被异常打断。</li>
 * </ol>
 */
public class HttpUrlObservationWebhookClientTest {

    /** 本地测试 HTTP 服务；端口由系统分配，避免测试间端口冲突。 */
    private HttpServer server;

    /** 最近一次请求的 X-Test-Secret 头值；每次测试前清空。 */
    private String secretHeaderValue;

    /** 最近一次请求的 Secret 值；每次测试前清空。 */
    private String secretValue;

    /** 最近一次请求体；用于断言外发 JSON 字段。 */
    private String requestBody;

    /** 当前测试使用的通道；启动本地服务后填充真实端口。 */
    private AdminConsoleProperties.AlertNotification.Channel activeChannel;

    @Before
    public void setUp() throws IOException {
        secretHeaderValue = null;
        secretValue = null;
        requestBody = null;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 1);
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    /**
     * 验证成功路径。
     *
     * <p>执行流程：启动 200 响应服务 -> 发送事件 -> 断言安全头、JSON
     * 字段和 SUCCESS 状态。JSON 中必须包含 eventId、场景、槽位、级别、
     * 错误码和推荐动作，这些字段是外部群判断影响范围的最小证据。</p>
     */
    @Test
    public void shouldSendJsonWithSecretHeaderOnSuccess() throws Exception {
        startServer(200, "ok");
        HttpUrlObservationWebhookClient client =
                new HttpUrlObservationWebhookClient(properties());
        AdminIncidentRecord incident = incident();

        ObservationAlertChannelResult result = client.send(
                ObservationAlertNotification.from(incident),
                activeChannel);

        assertEquals("SUCCESS", result.getStatus());
        assertEquals("main", result.getChannelId());
        assertTrue(result.getMessage().contains("HTTP 200"));
        assertEquals("secret-value", secretHeaderValue);
        assertEquals("secret-value", secretValue);
        assertTrue(requestBody.contains(
                "\"eventId\":\"" + incident.getEventId() + "\""));
        assertTrue(requestBody.contains("\"sourceType\":\"OBSERVATION_ALERT\""));
        assertTrue(requestBody.contains("\"severity\":\"P0\""));
        assertTrue(requestBody.contains("\"sceneId\":\"order\""));
        assertTrue(requestBody.contains("\"slotId\":3"));
        assertTrue(requestBody.contains("\"status\":\"OPEN\""));
        assertTrue(requestBody.contains("\"criticalCodes\":[\"OBS_TEST\"]"));
        assertTrue(requestBody.contains(
                "\"recommendedApprovalType\":\"MANUAL_REVIEW\""));
    }

    /** 非 2xx 不能被当成成功；外部网关的错误摘要必须保留在结果中。 */
    @Test
    public void shouldReturnFailedForNon2xxResponse() throws Exception {
        startServer(500, "webhook rejected");
        HttpUrlObservationWebhookClient client =
                new HttpUrlObservationWebhookClient(properties());

        ObservationAlertChannelResult result = client.send(
                ObservationAlertNotification.from(incident()),
                activeChannel);

        assertEquals("FAILED", result.getStatus());
        assertTrue(result.getMessage().contains("HTTP 500"));
        assertTrue(result.getMessage().contains("webhook rejected"));
    }

    /**
     * 连接失败必须转换为 FAILED，而不是抛异常。
     *
     * <p>通知服务会遍历多个通道。如果单个不可达通道抛出异常，后续通道
     * 虽然仍能被 catch，但调用方容易误把基础设施故障当成通知服务错误。
     * 这里显式验证客户端本身已经完成错误转换。</p>
     */
    @Test
    public void shouldConvertConnectionFailureToChannelFailure() {
        AdminConsoleProperties.AlertNotification.Channel channel = channel();
        // 端口 1 通常无监听，用于稳定触发本机连接拒绝；不依赖外网 DNS。
        channel.setUrl("http://127.0.0.1:1/hook");
        HttpUrlObservationWebhookClient client =
                new HttpUrlObservationWebhookClient(properties());

        ObservationAlertChannelResult result = client.send(
                ObservationAlertNotification.from(incident()), channel);

        assertEquals("FAILED", result.getStatus());
        assertEquals("main", result.getChannelId());
        assertTrue(result.getMessage().length() > 0);
    }

    private void startServer(int status, String response)
            throws IOException {
        server.createContext("/hook", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                requestBody = readBody(exchange.getRequestBody());
                secretHeaderValue = exchange.getRequestHeaders().getFirst(
                        "X-Test-Secret");
                if (secretHeaderValue != null) {
                    secretValue = secretHeaderValue;
                }
                byte[] body = response.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, body.length);
                OutputStream output = exchange.getResponseBody();
                try {
                    output.write(body);
                    output.flush();
                } finally {
                    output.close();
                }
            }
        });
        server.start();
        activeChannel = channel();
        activeChannel.setUrl("http://127.0.0.1:"
                + server.getAddress().getPort() + "/hook");
    }

    private static String readBody(InputStream inputStream)
            throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[512];
        int read;
        while ((read = inputStream.read(buffer)) >= 0) {
            output.write(buffer, 0, read);
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }

    private AdminConsoleProperties properties() {
        AdminConsoleProperties properties = new AdminConsoleProperties();
        properties.getAlertNotification().setEnabled(true);
        properties.getAlertNotification().getChannels().add(channel());
        return properties;
    }

    private AdminConsoleProperties.AlertNotification.Channel channel() {
        AdminConsoleProperties.AlertNotification.Channel channel =
                new AdminConsoleProperties.AlertNotification.Channel();
        channel.setId("main");
        channel.setUrl("http://127.0.0.1/hook");
        channel.setSecretHeader("X-Test-Secret");
        channel.setSecretValue("secret-value");
        channel.setMinimumSeverity(AdminIncidentSeverity.P2);
        return channel;
    }

    private AdminIncidentRecord incident() {
        AdminIncidentService service = new AdminIncidentService(
                new InMemoryAdminIncidentStore(10));
        return service.create(new AdminIncidentCreationRequest(
                "OBSERVATION_ALERT", "event-success", "order", 3,
                AdminIncidentSeverity.P0,
                Collections.singletonList("OBS_TEST"), "test incident",
                "test summary", "MANUAL_REVIEW", "test reason"), 100L);
    }
}
