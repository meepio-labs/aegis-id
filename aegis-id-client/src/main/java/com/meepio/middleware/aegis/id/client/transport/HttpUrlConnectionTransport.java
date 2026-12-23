package com.meepio.middleware.aegis.id.client.transport;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * 基于 JDK HttpURLConnection 的默认传输实现。
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>构造 URL 并打开连接；此阶段失败代表请求未送达；</li>
 *   <li>显式 connect，连接失败也代表请求未送达；</li>
 *   <li>读取状态码和响应体；此阶段失败代表请求可能已经送达；</li>
 *   <li>限制响应体大小，防止异常网关把客户端内存打爆；</li>
 *   <li>finally 中 disconnect，避免连接残留。</li>
 * </ol>
 */
public final class HttpUrlConnectionTransport implements HttpTransport {
    /** 单个响应最大字节数。 */
    private final int maxResponseBytes;

    public HttpUrlConnectionTransport(int maxResponseBytes) {
        if (maxResponseBytes <= 0) {
            throw new IllegalArgumentException("maxResponseBytes must be positive");
        }
        this.maxResponseBytes = maxResponseBytes;
    }

    @Override
    public HttpResponse execute(HttpRequest request) {
        HttpURLConnection connection = null;
        boolean connected = false;
        try {
            URL url = new URL(request.getUrl());
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(request.getConnectTimeoutMillis());
            connection.setReadTimeout(request.getReadTimeoutMillis());
            connection.setRequestMethod(request.getMethod());
            connection.setInstanceFollowRedirects(false);
            for (java.util.Map.Entry<String, String> header
                    : request.getHeaders().entrySet()) {
                connection.setRequestProperty(header.getKey(), header.getValue());
            }

            // connect 只建立 TCP/握手，不读取业务响应。失败可证明请求未送达。
            connection.connect();
            connected = true;

            int status = connection.getResponseCode();
            InputStream stream = status >= 400
                    ? connection.getErrorStream() : connection.getInputStream();
            String body = readBody(stream, maxResponseBytes);
            return new HttpResponse(status, body);
        } catch (MalformedURLException error) {
            throw new HttpTransportException(
                    "invalid remote server url: " + request.getUrl(), false, error);
        } catch (IOException error) {
            // connected=false 表示 connect 阶段失败，可以安全换端点重试；
            // connected=true 表示已经建立连接并进入读响应阶段，可能已送达。
            throw new HttpTransportException(
                    "http transport failed: " + error.getMessage(),
                    connected, error);
        } catch (RuntimeException error) {
            throw new HttpTransportException(
                    "http transport failed unexpectedly: " + error.getMessage(),
                    true, error);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * 读取响应体并限制大小。
     *
     * <p>响应体超限时请求已经送达，必须标记为不可自动重试。</p>
     */
    private static String readBody(InputStream stream, int maxResponseBytes)
            throws IOException {
        if (stream == null) {
            return "";
        }
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int total = 0;
            int length;
            while ((length = stream.read(buffer)) != -1) {
                total += length;
                if (total > maxResponseBytes) {
                    throw new IOException(
                            "http response exceeds max bytes: " + maxResponseBytes);
                }
                output.write(buffer, 0, length);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            stream.close();
        }
    }
}
