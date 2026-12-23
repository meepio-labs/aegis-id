package com.meepio.middleware.aegis.id.client;

import com.meepio.middleware.aegis.id.client.transport.HttpRequest;
import com.meepio.middleware.aegis.id.client.transport.HttpResponse;
import com.meepio.middleware.aegis.id.client.transport.HttpTransport;
import com.meepio.middleware.aegis.id.client.transport.HttpTransportException;
import com.meepio.middleware.aegis.id.registry.ServiceEndpointSelector;
import com.meepio.middleware.aegis.id.registry.ServiceInstanceInfo;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** REMOTE 客户端核心语义测试。 */
public class RemoteAegisIdClientTest {
    @Test
    public void shouldReturnIdAndSendCorrectRequest() {
        RecordingSelector selector = new RecordingSelector(instance(8081));
        RecordingTransport transport = new RecordingTransport(
                new HttpResponse(200, validBody("order", 3, 1000L)));
        RemoteAegisIdClient client = newClient(selector, transport, 1);

        NextIdResult result = client.nextIdWithMetadata("order", 3);

        assertEquals(1000L, result.getId());
        assertEquals("order", result.getSceneId());
        assertEquals(3, result.getSlotId());
        assertEquals(1760000000000L, result.getGeneratedAtMillis());
        assertEquals("1000", result.getIdText());
        assertEquals("GET", transport.lastRequest.getMethod());
        assertEquals("http://127.0.0.1:8081/api/v1/scenes/order/slots/3/next-id",
                transport.lastRequest.getUrl());
        assertEquals("test-token",
                transport.lastRequest.getHeaders()
                        .get(RemoteAegisIdClient.TOKEN_HEADER));
        assertTrue(selector.failedInstances.isEmpty());
    }

    @Test
    public void shouldRetryOnlyWhenRequestWasNotDelivered() {
        ServiceInstanceInfo first = instance(8081);
        ServiceInstanceInfo second = instance(8082);
        RecordingSelector selector = new RecordingSelector(first, second);
        RecordingTransport transport = new RecordingTransport(
                new HttpTransportException("connect failed", false),
                new HttpResponse(200, validBody("order", 3, 1001L)));
        RemoteAegisIdClient client = newClient(selector, transport, 2);

        assertEquals(1001L, client.nextId("order", 3));
        assertEquals(2, selector.selectCount);
        assertEquals(1, selector.failedInstances.size());
        assertEquals("instance-8081",
                selector.failedInstances.get(0).getInstanceId());
    }

    @Test
    public void shouldNotRetryWhenRequestMayHaveBeenDelivered() {
        RecordingSelector selector = new RecordingSelector(instance(8081));
        RecordingTransport transport = new RecordingTransport(
                new HttpTransportException("read timeout", true));
        RemoteAegisIdClient client = newClient(selector, transport, 3);

        try {
            client.nextId("order", 3);
            fail("ambiguous transport failure must not be retried");
        } catch (RemoteAegisIdClientException expected) {
            assertTrue(expected.isRequestDelivered());
            assertTrue(expected.getMessage().contains("read timeout"));
        }
        assertEquals(1, selector.selectCount);
    }

    @Test
    public void shouldNotRetryHttpUnauthorizedResponse() {
        RecordingSelector selector = new RecordingSelector(instance(8081));
        RecordingTransport transport = new RecordingTransport(
                new HttpResponse(401, "invalid server token"));
        RemoteAegisIdClient client = newClient(selector, transport, 3);

        try {
            client.nextId("order", 3);
            fail("unauthorized response must fail");
        } catch (RemoteAegisIdClientException expected) {
            assertEquals(401, expected.getHttpStatus());
            assertTrue(expected.getMessage().contains("invalid server token"));
        }
        assertEquals(1, selector.selectCount);
        // 401 是调用方配置问题，不应该临时摘除服务实例。
        assertTrue(selector.failedInstances.isEmpty());
    }

    @Test
    public void shouldMarkServerFailureWithoutRetry() {
        RecordingSelector selector = new RecordingSelector(instance(8081));
        RecordingTransport transport = new RecordingTransport(
                new HttpResponse(500, "internal error"));
        RemoteAegisIdClient client = newClient(selector, transport, 3);

        try {
            client.nextId("order", 3);
            fail("server error must fail");
        } catch (RemoteAegisIdClientException expected) {
            assertEquals(500, expected.getHttpStatus());
        }
        assertEquals(1, selector.selectCount);
        assertEquals(1, selector.failedInstances.size());
    }

    @Test
    public void shouldRejectResponseIdentityMismatch() {
        RecordingSelector selector = new RecordingSelector(instance(8081));
        RecordingTransport transport = new RecordingTransport(
                new HttpResponse(200, validBody("payment", 3, 1002L)));
        RemoteAegisIdClient client = newClient(selector, transport, 1);

        try {
            client.nextId("order", 3);
            fail("scene mismatch must fail");
        } catch (RemoteAegisIdClientException expected) {
            assertTrue(expected.getMessage().contains("sceneId mismatch"));
        }
        assertEquals(1, selector.failedInstances.size());
    }

    @Test
    public void shouldRejectUnsupportedProtocolBeforeRequest() {
        ServiceInstanceInfo grpcInstance = ServiceInstanceInfo.builder()
                .serviceName("aegis-id-server")
                .instanceId("grpc-1")
                .host("127.0.0.1")
                .port(8081)
                .protocol("GRPC")
                .build();
        RecordingSelector selector = new RecordingSelector(grpcInstance);
        RecordingTransport transport = new RecordingTransport();
        RemoteAegisIdClient client = newClient(selector, transport, 1);

        try {
            client.nextId("order", 3);
            fail("grpc is not implemented");
        } catch (RemoteAegisIdClientException expected) {
            assertFalse(expected.isRequestDelivered());
        }
        assertNull(transport.lastRequest);
    }

    private static RemoteAegisIdClient newClient(RecordingSelector selector,
            RecordingTransport transport, int maxAttempts) {
        return new RemoteAegisIdClient(selector, transport,
                "aegis-id-server", "test-token", 500, 500, maxAttempts);
    }

    private static String validBody(String sceneId, int slotId, long id) {
        return "{\"sceneId\":\"" + sceneId + "\",\"slotId\":" + slotId
                + ",\"id\":\"" + id + "\",\"generatedAtMillis\":1760000000000}";
    }

    private static ServiceInstanceInfo instance(int port) {
        return ServiceInstanceInfo.builder()
                .serviceName("aegis-id-server")
                .instanceId("instance-" + port)
                .host("127.0.0.1")
                .port(port)
                .protocol("HTTP")
                .version("1.0.0")
                .build();
    }

    /** 按注册顺序选择实例，并记录失败标记。 */
    private static final class RecordingSelector implements ServiceEndpointSelector {
        private final List<ServiceInstanceInfo> instances;
        private final List<ServiceInstanceInfo> failedInstances =
                new ArrayList<ServiceInstanceInfo>();
        private int selectCount;

        private RecordingSelector(ServiceInstanceInfo... instances) {
            this.instances = new ArrayList<ServiceInstanceInfo>();
            for (ServiceInstanceInfo instance : instances) {
                this.instances.add(instance);
            }
        }

        @Override
        public ServiceInstanceInfo select(String serviceName) {
            if (instances.isEmpty()) {
                throw new IllegalStateException("no instance");
            }
            selectCount++;
            return instances.get((selectCount - 1) % instances.size());
        }

        @Override
        public void markFailure(ServiceInstanceInfo instance, Throwable error) {
            failedInstances.add(instance);
        }
    }

    /** 按脚本返回响应或异常。 */
    private static final class RecordingTransport implements HttpTransport {
        private final List<Object> script = new ArrayList<Object>();
        private HttpRequest lastRequest;

        private RecordingTransport(Object... results) {
            for (Object result : results) {
                script.add(result);
            }
        }

        @Override
        public HttpResponse execute(HttpRequest request) {
            if (script.isEmpty()) {
                throw new IllegalStateException("transport script is empty");
            }
            lastRequest = request;
            Object result = script.remove(0);
            if (result instanceof HttpResponse) {
                return (HttpResponse) result;
            }
            if (result instanceof HttpTransportException) {
                HttpTransportException error = (HttpTransportException) result;
                if (error.getCause() == null) {
                    throw error;
                }
            }
            if (result instanceof RuntimeException) {
                throw (RuntimeException) result;
            }
            throw new IllegalStateException("unsupported script result");
        }
    }
}
