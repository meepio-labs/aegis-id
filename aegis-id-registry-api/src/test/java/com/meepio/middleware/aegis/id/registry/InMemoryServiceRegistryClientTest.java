package com.meepio.middleware.aegis.id.registry;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 验证内存注册中心的基本协议。 */
public class InMemoryServiceRegistryClientTest {
    @Test
    public void shouldRegisterAndListInstances() {
        InMemoryServiceRegistryClient client = new InMemoryServiceRegistryClient();
        ServiceInstanceInfo first = instance("instance-1");
        ServiceInstanceInfo second = instance("instance-2");

        client.register(first);
        client.register(second);

        List<ServiceInstanceInfo> instances =
                client.getInstances("aegis-id-server");
        assertEquals(2, instances.size());
        assertEquals("instance-1", instances.get(0).getInstanceId());
        assertEquals("instance-2", instances.get(1).getInstanceId());
    }

    @Test
    public void shouldDeregisterInstance() {
        InMemoryServiceRegistryClient client = new InMemoryServiceRegistryClient();
        ServiceInstanceInfo instance = instance("instance-1");
        client.register(instance);
        client.deregister(instance);

        try {
            client.getInstances("aegis-id-server");
            fail("empty service must be rejected");
        } catch (ServiceRegistryException expected) {
            assertTrue(expected.getMessage().contains("no instances"));
        }
    }

    @Test
    public void shouldRejectBlankServiceName() {
        InMemoryServiceRegistryClient client = new InMemoryServiceRegistryClient();
        try {
            client.getInstances("");
            fail("blank serviceName must be rejected");
        } catch (ServiceRegistryException expected) {
            assertTrue(expected.getMessage().contains("serviceName"));
        }
    }

    private ServiceInstanceInfo instance(String instanceId) {
        return ServiceInstanceInfo.builder()
                .serviceName("aegis-id-server")
                .instanceId(instanceId)
                .host("127.0.0.1")
                .port(8080)
                .protocol("HTTP")
                .version("1.0.0")
                .build();
    }
}
