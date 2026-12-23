package com.meepio.middleware.aegis.id.client;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * REMOTE next-id 响应解析器。
 *
 * <p>数据面响应字段少且顺序固定，因此这里使用一个严格正则解析器，不把
 * Jackson 等 JSON 库强行传递给业务应用。解析器必须同时满足：</p>
 * <ul>
 *   <li>只接受服务器契约定义的字段顺序；</li>
 *   <li>ID 必须是 JSON 字符串，防止 64 bit 数值在中间层被折算成 double；</li>
 *   <li>解析后的 sceneId / slotId 必须由客户端再次比对请求参数。</li>
 * </ul>
 */
final class RemoteNextIdResponseParser {
    /**
     * 服务器响应契约：
     * {"sceneId":"...","slotId":3,"id":"108...","generatedAtMillis":176...}
     */
    private static final Pattern RESPONSE_PATTERN = Pattern.compile(
            "^\\s*\\{\\s*"
                    + "\"sceneId\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"\\s*,\\s*"
                    + "\"slotId\"\\s*:\\s*(\\d+)\\s*,\\s*"
                    + "\"id\"\\s*:\\s*\"(\\d+)\"\\s*,\\s*"
                    + "\"generatedAtMillis\"\\s*:\\s*(\\d+)\\s*"
                    + "\\}\\s*$");

    private RemoteNextIdResponseParser() {
    }

    /**
     * 解析响应。
     *
     * @param body HTTP 响应体
     * @param expectedSceneId 请求场景
     * @param expectedSlotId 请求槽
     * @return 解析并校验后的结果
     * @throws IllegalArgumentException 响应格式、字段取值或身份校验失败
     */
    static NextIdResult parse(String body, String expectedSceneId,
            int expectedSlotId) {
        if (body == null) {
            throw new IllegalArgumentException("response body is empty");
        }
        Matcher matcher = RESPONSE_PATTERN.matcher(body);
        if (!matcher.matches()) {
            throw new IllegalArgumentException(
                    "invalid next-id response format: " + abbreviate(body));
        }
        String sceneId = unescape(matcher.group(1));
        int slotId = Integer.parseInt(matcher.group(2));
        long id = Long.parseLong(matcher.group(3));
        long generatedAtMillis = Long.parseLong(matcher.group(4));

        if (!sceneId.equals(expectedSceneId)) {
            throw new IllegalArgumentException(
                    "response sceneId mismatch, expected=" + expectedSceneId
                            + ", actual=" + sceneId);
        }
        if (slotId != expectedSlotId) {
            throw new IllegalArgumentException(
                    "response slotId mismatch, expected=" + expectedSlotId
                            + ", actual=" + slotId);
        }
        return new NextIdResult(sceneId, slotId, id, generatedAtMillis);
    }

    /** 截断异常消息中的响应体，避免异常日志放大异常响应。 */
    private static String abbreviate(String body) {
        String value = body.trim();
        return value.length() <= 128 ? value : value.substring(0, 128) + "...";
    }

    /** 还原 JSON 字符串中的基础转义，当前契约不支持任意嵌套结构。 */
    private static String unescape(String value) {
        if (value.indexOf('\\') < 0) {
            return value;
        }
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            if (current != '\\' || i + 1 >= value.length()) {
                result.append(current);
                continue;
            }
            char next = value.charAt(++i);
            switch (next) {
                case '"':
                case '\\':
                case '/':
                    result.append(next);
                    break;
                case 'b':
                    result.append('\b');
                    break;
                case 'f':
                    result.append('\f');
                    break;
                case 'n':
                    result.append('\n');
                    break;
                case 'r':
                    result.append('\r');
                    break;
                case 't':
                    result.append('\t');
                    break;
                case 'u':
                    if (i + 4 >= value.length()) {
                        throw new IllegalArgumentException(
                                "invalid unicode escape in sceneId");
                    }
                    String hex = value.substring(i + 1, i + 5);
                    result.append((char) Integer.parseInt(hex, 16));
                    i += 4;
                    break;
                default:
                    throw new IllegalArgumentException(
                            "invalid escape in sceneId: \\" + next);
            }
        }
        return result.toString();
    }
}
