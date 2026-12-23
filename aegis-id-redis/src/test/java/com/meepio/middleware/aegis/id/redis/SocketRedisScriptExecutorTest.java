package com.meepio.middleware.aegis.id.redis;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 使用本地 TCP 服务模拟 Redis RESP 协议，验证 Socket 适配器的编码和解析。
 */
public class SocketRedisScriptExecutorTest {
    private ServerSocket serverSocket;
    private AtomicReference<String> lastCommand;
    private Thread serverThread;
    private volatile boolean running;

    @Before
    public void setUp() throws Exception {
        serverSocket = new ServerSocket(0);
        lastCommand = new AtomicReference<String>();
        running = true;
        serverThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (running) {
                    serveOne();
                }
            }
        });
        serverThread.setDaemon(true);
        serverThread.start();
    }

    @After
    public void tearDown() throws Exception {
        running = false;
        serverSocket.close();
        serverThread.join(1000L);
    }

    @Test
    public void shouldSendEvalAndParseArrayReply() throws Exception {
        SocketRedisScriptExecutor executor = new SocketRedisScriptExecutor(
                "127.0.0.1", serverSocket.getLocalPort());

        List<?> result = executor.eval("return {1, 'two'}",
                Arrays.asList("key-1", "key-2"), Arrays.asList("arg-1"));

        assertEquals(Arrays.asList("1", "two"), result);
        assertTrue(lastCommand.get().startsWith("*6\r\n$4\r\nEVAL\r\n"));
        assertTrue(lastCommand.get().contains("$17\r\nreturn {1, 'two'}\r\n"));
        assertTrue(lastCommand.get().contains("$5\r\nkey-1\r\n"));
        assertTrue(lastCommand.get().contains("$5\r\narg-1\r\n"));
    }

    @Test
    public void shouldWrapRedisErrorReply() throws Exception {
        SocketRedisScriptExecutor executor = new SocketRedisScriptExecutor(
                "127.0.0.1", serverSocket.getLocalPort());
        try {
            executor.eval("return redis.error_reply('ERR')",
                    Arrays.asList("key"), Arrays.asList("arg"));
            fail("redis error reply must be wrapped");
        } catch (AegisIdException expected) {
            assertTrue(expected.getMessage().contains("ERR"));
        }
    }

    private void serveOne() {
        Socket socket = null;
        try {
            socket = serverSocket.accept();
            socket.setSoTimeout(2000);
            InputStream input = socket.getInputStream();
            OutputStream output = socket.getOutputStream();
            String command = readCommand(input);
            lastCommand.set(command);
            if (command.contains("return {1, 'two'}")) {
                output.write("*2\r\n$1\r\n1\r\n$3\r\ntwo\r\n".getBytes(
                        StandardCharsets.UTF_8));
            } else {
                output.write("-ERR simulated\r\n".getBytes(StandardCharsets.UTF_8));
            }
            output.flush();
        } catch (IOException ignored) {
            // 测试关闭 serverSocket 时会出现 accept 异常，忽略即可。
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                    // 忽略关闭异常。
                }
            }
        }
    }

    private static String readCommand(InputStream input) throws IOException {
        // RESP 请求一定以 Array 开头。这里不使用 available() 猜剩余字节，
        // 而是严格按照数组长度和 Bulk String 长度读取，避免 TCP 分片导致测试抖动。
        int type = input.read();
        if (type != '*') {
            throw new IOException("expected RESP array request, got: " + (char) type);
        }
        int argumentCount = Integer.parseInt(readLine(input));

        StringBuilder command = new StringBuilder();
        command.append('*').append(argumentCount).append("\r\n");
        for (int i = 0; i < argumentCount; i++) {
            int argumentType = input.read();
            if (argumentType != '$') {
                throw new IOException("expected bulk string argument, got: "
                        + (char) argumentType);
            }
            int length = Integer.parseInt(readLine(input));
            byte[] bytes = new byte[length];
            int offset = 0;
            while (offset < bytes.length) {
                int read = input.read(bytes, offset, bytes.length - offset);
                if (read < 0) {
                    throw new IOException("connection closed in command argument");
                }
                offset += read;
            }
            requireCrlf(input);
            command.append('$').append(length).append("\r\n");
            command.append(new String(bytes, StandardCharsets.UTF_8)).append("\r\n");
        }
        return command.toString();
    }

    private static String readLine(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int first = input.read();
        int second = input.read();
        if (first < 0 || second < 0) {
            throw new IOException("connection closed in command line");
        }
        while (true) {
            if (first == '\r' && second == '\n') {
                return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            }
            bytes.write(first);
            first = second;
            second = input.read();
            if (second < 0) {
                throw new IOException("connection closed in command line");
            }
        }
    }

    private static void requireCrlf(InputStream input) throws IOException {
        int first = input.read();
        int second = input.read();
        if (first != '\r' || second != '\n') {
            throw new IOException("invalid command argument terminator");
        }
    }
}
