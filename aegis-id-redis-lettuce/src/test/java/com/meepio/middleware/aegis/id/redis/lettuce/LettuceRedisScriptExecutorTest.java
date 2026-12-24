package com.meepio.middleware.aegis.id.redis.lettuce;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.api.sync.RedisCommands;
import io.lettuce.core.api.sync.RedisScriptingCommands;
import org.junit.Test;
import org.mockito.AdditionalMatchers;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
public class LettuceRedisScriptExecutorTest {

    @Test
    public void shouldPassScriptKeysAndArgsToLettuce() {
        RedisCommands<String, String> commands = mock(RedisCommands.class);
        List<Object> expected = Arrays.asList("result");

        when(commands.eval(eq("script"), eq(ScriptOutputType.MULTI),
                any(String[].class), any(String[].class))).thenReturn(expected);

        RedisScriptExecutor executor = new LettuceRedisScriptExecutor(commands);
        List<?> actual = executor.eval("script",
                Arrays.asList("key1", "key2"), Arrays.asList("arg1", "arg2"));

        assertSame(expected, actual);
        // Lettuce 的 eval 同时包含 keys 数组和 values 变参数组。
        // 使用 aryEq 保持 Mockito 参数匹配语义正确，同时断言两个数组的完整内容。
        verify(commands).eval(eq("script"), eq(ScriptOutputType.MULTI),
                AdditionalMatchers.aryEq(new String[] {"key1", "key2"}),
                AdditionalMatchers.aryEq(new String[] {"arg1", "arg2"}));
    }

    @Test
    public void shouldRejectNullKeys() {
        RedisCommands<String, String> commands = mock(RedisCommands.class);
        try {
            new LettuceRedisScriptExecutor(commands)
                    .eval("script", null, Arrays.asList("arg"));
            fail("expected AegisIdException");
        } catch (AegisIdException expected) {
            assertEquals("redis keys and args must not be null", expected.getMessage());
        }
    }

    /**
     * Cluster 命令对象同样实现 RedisScriptingCommands，执行器无需感知拓扑。
     */
    @Test
    public void shouldAcceptClusterScriptingCommands() {
        RedisScriptingCommands<String, String> commands =
                mock(RedisScriptingCommands.class);
        List<Object> expected = Arrays.asList("OK");

        when(commands.eval(eq("script"), eq(ScriptOutputType.MULTI),
                any(String[].class), any(String[].class))).thenReturn(expected);

        List<?> actual = new LettuceRedisScriptExecutor(commands)
                .eval("script", Arrays.asList("{order#3}:state"),
                        Arrays.asList("order"));

        assertSame(expected, actual);
    }
}
