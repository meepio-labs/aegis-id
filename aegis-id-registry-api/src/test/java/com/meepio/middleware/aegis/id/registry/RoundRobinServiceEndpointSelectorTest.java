package com.meepio.middleware.aegis.id.registry;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 验证轮询选择和失败隔离。 */
public class RoundRobinServiceEndpointSelectorTest {
    @Test
    public void shouldSelectInstancesInRoundRobinOrder() {
        InMemoryServiceRegistryClient client = new InMemoryServiceRegistryClient();
        client.register(instance("instance-1"));
        client.register(instance("instance-2"));
        RoundRobinServiceEndpointSelector selector =
                new RoundRobinServiceEndpointSelector(client);

        assertEquals("instance-1",
                selector.select("aegis-id-server").getInstanceId());
        assertEquals("instance-2",
                selector.select("aegis-id-server").getInstanceId());
        assertEquals("instance-1",
                selector.select("aegis-id-server").getInstanceId());
    }

    @Test
    public void shouldRejectWhenNoHealthyInstance() {
        InMemoryServiceRegistryClient client = new InMemoryServiceRegistryClient();
        client.register(ServiceInstanceInfo.builder()
                .serviceName("aegis-id-server")
                .instanceId("instance-1")
                .host("127.0.0.1")
                .port(8080)
                .healthy(false)
                .build());
        RoundRobinServiceEndpointSelector selector =
                new RoundRobinServiceEndpointSelector(client);

        try {
            selector.select("aegis-id-server");
            fail("unhealthy instance must not be selected");
        } catch (ServiceRegistryException expected) {
            assertTrue(expected.getMessage().contains("no healthy instances"));
        }
    }

    @Test
    public void shouldMarkFailureAndTemporarilySkipInstance() {
        InMemoryServiceRegistryClient client = new InMemoryServiceRegistryClient();
        ServiceInstanceInfo first = instance("instance-1");
        ServiceInstanceInfo second = instance("instance-2");
        client.register(first);
        client.register(second);
        RoundRobinServiceEndpointSelector selector =
                new RoundRobinServiceEndpointSelector(client, 60_000L);

        selector.markFailure(first, new RuntimeException("timeout"));
        assertEquals("instance-2",
                selector.select("aegis-id-server").getInstanceId());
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
