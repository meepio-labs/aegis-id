package com.meepio.middleware.aegis.id.redis.redisson;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import org.junit.Test;
import org.redisson.api.RScript;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
public class RedissonRedisScriptExecutorTest {

    @Test
    public void shouldPassScriptKeysAndArgsToRedisson() {
        RScript script = mock(RScript.class);
        List<Object> expected = Arrays.asList("result");
        List<Object> keys = Collections.singletonList((Object) "key");
        List<String> sourceKeys = Collections.singletonList("key");
        Object[] args = new Object[] {"arg"};

        when(script.eval(RScript.Mode.READ_WRITE, "script",
                RScript.ReturnType.MULTI, keys, args)).thenReturn(expected);

        RedisScriptExecutor executor = new RedissonRedisScriptExecutor(script);
        List<?> actual = executor.eval("script", sourceKeys, Arrays.asList("arg"));

        assertSame(expected, actual);
        verify(script).eval(RScript.Mode.READ_WRITE, "script",
                RScript.ReturnType.MULTI, keys, args);
    }

    @Test
    public void shouldRejectEmptyScript() {
        RScript script = mock(RScript.class);
        try {
            new RedissonRedisScriptExecutor(script)
                    .eval(" ", Arrays.asList("key"), Arrays.asList("arg"));
            fail("expected AegisIdException");
        } catch (AegisIdException expected) {
            assertEquals("redis script must not be empty", expected.getMessage());
        }
    }
}
