package com.meepio.middleware.aegis.id.redis;

import com.meepio.middleware.aegis.id.core.AegisIdException;

import java.io.BufferedInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 基于 Java Socket + RESP 协议的 Redis 脚本执行器。
 *
 * <p>这是无第三方依赖的独立 Redis 适配器，适合作为最小可运行实现。它每次
 * eval 建立一个短连接，顺序执行 AUTH / SELECT / EVAL，避免多线程共享一个
 * Socket 带来的半包、乱序和连接状态问题。性能敏感场景可以在此基础上增加
 * 连接池，或由业务方提供 Jedis / Lettuce 版 {@link RedisScriptExecutor}。</p>
 *
 * <p>执行流程：</p>
 * <pre>
 * eval(script, keys, args)
 *   1. 建立带连接和读超时的 TCP 连接
 *   2. 如配置密码，先执行 AUTH
 *   3. 如 database != 0，先执行 SELECT
 *   4. 以 RESP Array 发送 EVAL script numkeys key... arg...
 *   5. 解析 Redis 返回，Bulk String 返回 Java String，Integer 返回 Long，
 *      Array 返回 List，错误统一包装为 AegisIdException
 * </pre>
 *
 * <p>适配器不会改写 Lua 脚本、keys 顺序和参数。64 位边界在 Lua 中是字符串，
 * Redis 返回 Bulk String 后由 Java 按 UTF-8 解码，因此不会经过 double。</p>
 */
public final class SocketRedisScriptExecutor implements RedisScriptExecutor {
    /** Redis 主机名或 IP。 */
    private final String host;

    /** Redis 端口。 */
    private final int port;

    /** Redis 密码；null 或空表示不执行 AUTH。 */
    private final String password;

    /** Redis 逻辑库编号；0 表示不执行 SELECT。 */
    private final int database;

    /** TCP 连接超时，单位毫秒。 */
    private final int connectTimeoutMillis;

    /** Redis 读超时，单位毫秒。 */
    private final int readTimeoutMillis;

    public SocketRedisScriptExecutor(String host, int port) {
        this(host, port, null, 0, 2000, 2000);
    }

    public SocketRedisScriptExecutor(String host, int port, String password,
                                     int database, int connectTimeoutMillis,
                                     int readTimeoutMillis) {
        if (host == null || host.trim().isEmpty()) {
            throw new AegisIdException("redis host must not be empty");
        }
        if (port <= 0 || port > 65535) {
            throw new AegisIdException("redis port out of range: " + port);
        }
        if (database < 0) {
            throw new AegisIdException("redis database must not be negative");
        }
        if (connectTimeoutMillis <= 0 || readTimeoutMillis <= 0) {
            throw new AegisIdException("redis timeouts must be positive");
        }
        this.host = host;
        this.port = port;
        this.password = password == null || password.trim().isEmpty() ? null : password;
        this.database = database;
        this.connectTimeoutMillis = connectTimeoutMillis;
        this.readTimeoutMillis = readTimeoutMillis;
    }

    @Override
    public List<?> eval(String script, List<String> keys, List<String> args) {
        if (script == null || script.trim().isEmpty()) {
            throw new AegisIdException("redis script must not be empty");
        }
        if (keys == null || args == null) {
            throw new AegisIdException("redis keys and args must not be null");
        }

        Socket socket = new Socket();
        try {
            // 第 1 步：建立短连接，显式设置连接和读超时。
            SocketAddress address = new InetSocketAddress(host, port);
            socket.connect(address, connectTimeoutMillis);
            socket.setSoTimeout(readTimeoutMillis);
            socket.setTcpNoDelay(true);

            InputStream input = new BufferedInputStream(socket.getInputStream());
            OutputStream output = socket.getOutputStream();

            // 第 2 步：配置密码和 DB。这两个命令必须逐条确认成功。
            if (password != null) {
                writeCommand(output, "AUTH", password);
                requireSimpleOk(readReply(input), "AUTH");
            }
            if (database != 0) {
                writeCommand(output, "SELECT", String.valueOf(database));
                requireSimpleOk(readReply(input), "SELECT");
            }

            // 第 3 步：构造 EVAL。RESP 数组第一个元素是脚本，第二个是 numkeys，
            // 随后依次是 keys 和 args。顺序不能调整，否则 Lua 的 KEYS/ARGV 错位。
            List<String> command = new ArrayList<String>();
            command.add("EVAL");
            command.add(script);
            command.add(String.valueOf(keys.size()));
            command.addAll(keys);
            command.addAll(args);
            writeCommand(output, command.toArray(new String[command.size()]));

            // 第 4 步：解析 RESP 返回。Lua 返回数组时会被转换为 java.util.List。
            Object reply = readReply(input);
            if (reply instanceof List) {
                return (List<?>) reply;
            }
            List<Object> single = new ArrayList<Object>();
            single.add(reply);
            return single;
        } catch (IOException e) {
            throw new AegisIdException("cannot execute redis script on "
                    + host + ":" + port, e);
        } catch (RuntimeException e) {
            throw e;
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
                // 连接关闭失败不能掩盖原始 Redis 错误。
            }
        }
    }

    /**
     * 写一个 RESP Array 命令。
     *
     * <p>所有参数按 UTF-8 字节发送。RESP 协议本身按字节长度编码，因此中文、
     * Lua 脚本和 key 都能安全传输。</p>
     */
    private static void writeCommand(OutputStream output, String... command)
            throws IOException {
        DataOutputStream stream = new DataOutputStream(output);
        stream.writeByte('*');
        stream.writeBytes(String.valueOf(command.length));
        stream.writeBytes("\r\n");
        for (String argument : command) {
            byte[] bytes = argument.getBytes(StandardCharsets.UTF_8);
            stream.writeByte('$');
            stream.writeBytes(String.valueOf(bytes.length));
            stream.writeBytes("\r\n");
            stream.write(bytes);
            stream.writeBytes("\r\n");
        }
        stream.flush();
    }

    /** 递归解析 RESP2 返回值，兼容 Redis 3～8 的 EVAL 返回格式。 */
    private static Object readReply(InputStream input) throws IOException {
        int type = input.read();
        if (type < 0) {
            throw new IOException("redis connection closed before reply");
        }
        String line = readLine(input);
        if (type == '+') {
            return line;
        }
        if (type == '-') {
            throw new AegisIdException("redis command failed: " + line);
        }
        if (type == ':') {
            try {
                return Long.valueOf(line);
            } catch (NumberFormatException e) {
                throw new AegisIdException("invalid redis integer reply: " + line);
            }
        }
        if (type == '$') {
            int length = parseLength(line);
            if (length < 0) {
                return null;
            }
            byte[] bytes = new byte[length];
            readFully(input, bytes);
            requireCrlf(input);
            return new String(bytes, StandardCharsets.UTF_8);
        }
        if (type == '*') {
            int length = parseLength(line);
            if (length < 0) {
                return null;
            }
            List<Object> values = new ArrayList<Object>(length);
            for (int i = 0; i < length; i++) {
                values.add(readReply(input));
            }
            return values;
        }
        throw new AegisIdException("unsupported redis reply type: "
                + (char) type + " " + line);
    }

    /** 读取一行 RESP 内容，不包含结尾 CRLF。 */
    private static String readLine(InputStream input) throws IOException {
        StringBuilder builder = new StringBuilder();
        int first = input.read();
        if (first < 0) {
            throw new IOException("redis connection closed in reply");
        }
        int second = input.read();
        if (second < 0) {
            throw new IOException("redis connection closed in reply");
        }
        while (true) {
            if (first == '\r' && second == '\n') {
                return builder.toString();
            }
            builder.append((char) first);
            first = second;
            second = input.read();
            if (second < 0) {
                throw new IOException("redis connection closed in reply");
            }
        }
    }

    private static int parseLength(String line) {
        try {
            return Integer.parseInt(line);
        } catch (NumberFormatException e) {
            throw new AegisIdException("invalid redis length reply: " + line);
        }
    }

    private static void readFully(InputStream input, byte[] bytes) throws IOException {
        int offset = 0;
        while (offset < bytes.length) {
            int read = input.read(bytes, offset, bytes.length - offset);
            if (read < 0) {
                throw new IOException("redis connection closed in bulk reply");
            }
            offset += read;
        }
    }

    private static void requireCrlf(InputStream input) throws IOException {
        int first = input.read();
        int second = input.read();
        if (first != '\r' || second != '\n') {
            throw new IOException("invalid bulk reply terminator");
        }
    }

    private static void requireSimpleOk(Object reply, String command) {
        if (!"OK".equals(reply)) {
            throw new AegisIdException("redis " + command + " failed: " + reply);
        }
    }
}
