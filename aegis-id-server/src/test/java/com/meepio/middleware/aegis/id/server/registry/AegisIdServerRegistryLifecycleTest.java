package com.meepio.middleware.aegis.id.server.registry;

import com.meepio.middleware.aegis.id.registry.InMemoryServiceRegistryClient;
import com.meepio.middleware.aegis.id.registry.ServiceInstanceInfo;
import com.meepio.middleware.aegis.id.server.boot.AegisIdServerProperties;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 注册生命周期测试。 */
public class AegisIdServerRegistryLifecycleTest {
    @Test
    public void shouldRegisterAndDeregisterInstance() {
        InMemoryServiceRegistryClient client = new InMemoryServiceRegistryClient();
        AegisIdServerProperties properties = new AegisIdServerProperties();
        properties.getRegistry().setEnabled(true);
        properties.getRegistry().setInstanceId("instance-1");
        AegisIdServerRegistryLifecycle lifecycle =
                new AegisIdServerRegistryLifecycle(client, properties.getRegistry());

        lifecycle.start();
        assertTrue(lifecycle.isRunning());
        ServiceInstanceInfo registered = lifecycle.getInstance();
        assertNotNull(registered);
        assertEquals("instance-1", registered.getInstanceId());

        List<ServiceInstanceInfo> instances =
                client.getInstances("aegis-id-server");
        assertEquals(1, instances.size());
        assertEquals("instance-1", instances.get(0).getInstanceId());

        lifecycle.stop();
        try {
            client.getInstances("aegis-id-server");
            assertTrue(false);
        } catch (Exception expected) {
            assertTrue(expected.getMessage().contains("no instances"));
        }
    }
}
