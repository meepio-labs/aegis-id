package com.meepio.middleware.aegis.id.redis.jedis;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import org.junit.Test;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.UnifiedJedis;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class JedisRedisScriptExecutorTest {

    @Test
    public void shouldPassScriptKeysAndArgsToJedis() {
        JedisPool pool = mock(JedisPool.class);
        Jedis jedis = mock(Jedis.class);
        List<String> keys = Arrays.asList("key1", "key2");
        List<String> args = Arrays.asList("arg1", "arg2");
        List<Object> expected = Arrays.asList("result1", "result2");

        when(pool.getResource()).thenReturn(jedis);
        when(jedis.eval("script", keys, args)).thenReturn(expected);

        RedisScriptExecutor executor = new JedisRedisScriptExecutor(pool);
        List<?> actual = executor.eval("script", keys, args);

        assertSame(expected, actual);
        verify(jedis).close();
    }

    @Test
    public void shouldWrapSingleValueAsList() {
        JedisPool pool = mock(JedisPool.class);
        Jedis jedis = mock(Jedis.class);

        when(pool.getResource()).thenReturn(jedis);
        when(jedis.eval("script", Arrays.asList("key1"), Arrays.asList("arg1")))
                .thenReturn("single");

        List<?> actual = new JedisRedisScriptExecutor(pool)
                .eval("script", Arrays.asList("key1"), Arrays.asList("arg1"));

        assertEquals(Arrays.asList("single"), actual);
        verify(jedis).close();
    }

    @Test
    public void shouldRejectInvalidInput() {
        JedisPool pool = mock(JedisPool.class);
        JedisRedisScriptExecutor executor = new JedisRedisScriptExecutor(pool);

        try {
            executor.eval("", Arrays.asList("key"), Arrays.asList("arg"));
            fail("expected AegisIdException");
        } catch (AegisIdException expected) {
            assertEquals("redis script must not be empty", expected.getMessage());
        }
    }

    /**
     * Cluster 场景应直接调用 UnifiedJedis，由客户端按 hash tag 路由。
     */
    @Test
    public void shouldPassScriptToUnifiedJedisForCluster() {
        UnifiedJedis client = mock(UnifiedJedis.class);
        List<String> keys = Arrays.asList("{order#3}:state", "{order#3}:alloc");
        List<String> args = Arrays.asList("order", "3");
        List<Object> expected = Arrays.asList("OK");

        when(client.eval("script", keys, args)).thenReturn(expected);

        List<?> actual = new JedisRedisScriptExecutor(client)
                .eval("script", keys, args);

        assertSame(expected, actual);
    }
}
