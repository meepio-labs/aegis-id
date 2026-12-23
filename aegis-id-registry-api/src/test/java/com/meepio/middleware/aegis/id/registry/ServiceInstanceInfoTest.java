package com.meepio.middleware.aegis.id.registry;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 验证实例模型的最小合法性。 */
public class ServiceInstanceInfoTest {
    @Test
    public void shouldBuildValidInstance() {
        ServiceInstanceInfo instance = ServiceInstanceInfo.builder()
                .serviceName("aegis-id-server")
                .instanceId("instance-1")
                .host("127.0.0.1")
                .port(8080)
                .protocol("HTTP")
                .version("1.0.0")
                .region("cn")
                .zone("zone-a")
                .weight(100)
                .healthy(true)
                .build();

        assertEquals("aegis-id-server", instance.getServiceName());
        assertEquals("instance-1", instance.getInstanceId());
        assertEquals("127.0.0.1", instance.getHost());
        assertEquals(8080, instance.getPort());
        assertEquals("HTTP", instance.getProtocol());
        assertEquals("1.0.0", instance.getVersion());
        assertEquals("cn", instance.getRegion());
        assertEquals("zone-a", instance.getZone());
        assertEquals(100, instance.getWeight());
        assertTrue(instance.isHealthy());
    }

    @Test
    public void shouldRejectBlankServiceName() {
        try {
            ServiceInstanceInfo.builder()
                    .serviceName("")
                    .instanceId("instance-1")
                    .host("127.0.0.1")
                    .port(8080)
                    .build();
            fail("blank serviceName must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("serviceName"));
        }
    }
}
