package com.meepio.middleware.aegis.id.client.transport;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** JDK HTTP 传输实现测试。 */
public class HttpUrlConnectionTransportTest {
    private HttpServer server;

    @After
    public void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void shouldReturnResponseAndSendHeaders() throws Exception {
        server = startServer(new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                assertEquals("GET", exchange.getRequestMethod());
                assertEquals("test-token",
                        exchange.getRequestHeaders().getFirst("X-Aegis-Server-Token"));
                write(exchange, 200, "ok");
            }
        });
        HttpUrlConnectionTransport transport = new HttpUrlConnectionTransport(1024);

        HttpResponse response = transport.execute(
                HttpRequest.get("http://127.0.0.1:" + port() + "/api/v1/test")
                        .header("X-Aegis-Server-Token", "test-token")
                        .connectTimeoutMillis(1000)
                        .readTimeoutMillis(1000)
                        .build());

        assertEquals(200, response.getStatus());
        assertEquals("ok", response.getBody());
    }

    @Test
    public void shouldReadErrorBodyForNon2xxResponse() throws Exception {
        server = startServer(new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                write(exchange, 409, "slot is frozen");
            }
        });
        HttpUrlConnectionTransport transport = new HttpUrlConnectionTransport(1024);

        HttpResponse response = transport.execute(
                HttpRequest.get("http://127.0.0.1:" + port() + "/api/v1/test")
                        .connectTimeoutMillis(1000)
                        .readTimeoutMillis(1000)
                        .build());

        assertEquals(409, response.getStatus());
        assertEquals("slot is frozen", response.getBody());
    }

    @Test
    public void shouldRejectOversizedResponse() throws Exception {
        server = startServer(new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                write(exchange, 200, "12345678901234567890");
            }
        });
        HttpUrlConnectionTransport transport = new HttpUrlConnectionTransport(8);

        try {
            transport.execute(
                    HttpRequest.get("http://127.0.0.1:" + port() + "/api/v1/test")
                            .connectTimeoutMillis(1000)
                            .readTimeoutMillis(1000)
                            .build());
            fail("oversized response must fail");
        } catch (HttpTransportException expected) {
            // 响应已经收到，不能自动换端点重试。
            assertTrue(expected.isRequestDelivered());
        }
    }

    private int port() {
        return server.getAddress().getPort();
    }

    private static HttpServer startServer(HttpHandler handler) throws IOException {
        HttpServer server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", handler);
        server.start();
        return server;
    }

    private static void write(HttpExchange exchange, int status, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        OutputStream output = exchange.getResponseBody();
        try {
            output.write(bytes);
        } finally {
            output.close();
        }
    }
}
