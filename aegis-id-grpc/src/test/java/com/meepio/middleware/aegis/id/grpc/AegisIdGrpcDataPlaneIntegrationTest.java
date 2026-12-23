package com.meepio.middleware.aegis.id.grpc;

import com.meepio.middleware.aegis.id.client.NextIdResult;
import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.grpc.client.AegisIdGrpcClient;
import com.meepio.middleware.aegis.id.grpc.client.AegisIdGrpcClientException;
import com.meepio.middleware.aegis.id.grpc.proto.AegisIdDataServiceGrpc;
import com.meepio.middleware.aegis.id.grpc.proto.NextIdRequest;
import com.meepio.middleware.aegis.id.grpc.server.AegisIdGrpcDataService;
import com.meepio.middleware.aegis.id.grpc.server.AegisIdGrpcTokenInterceptor;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.MetadataUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * gRPC 数据面端到端测试。
 *
 * <p>覆盖四类协议语义：</p>
 * <ol>
 *   <li>正常调用返回 ID 与元数据；</li>
 *   <li>Token 错误时返回 UNAUTHENTICATED；</li>
 *   <li>非法参数返回 INVALID_ARGUMENT；</li>
 *   <li>业务异常返回 FAILED_PRECONDITION。</li>
 * </ol>
 */
public class AegisIdGrpcDataPlaneIntegrationTest {
    private static final String TOKEN = "test-server-token";

    private String serverName;
    private Server server;
    private ManagedChannel channel;
    private AegisIdService service;

    @Before
    public void setUp() throws IOException {
        serverName = "aegis-grpc-" + UUID.randomUUID();
        service = mock(AegisIdService.class);
        server = InProcessServerBuilder.forName(serverName)
                .addService(ServerInterceptors.intercept(
                        new AegisIdGrpcDataService(service),
                        new AegisIdGrpcTokenInterceptor(TOKEN)))
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(serverName).build();
    }

    @After
    public void tearDown() {
        if (channel != null) {
            channel.shutdownNow();
        }
        if (server != null) {
            server.shutdownNow();
        }
    }

    @Test
    public void shouldReturnNextIdWithMetadata() {
        when(service.nextId("order", 7)).thenReturn(42L);

        AegisIdGrpcClient client = newClient(TOKEN);
        NextIdResult result = client.nextIdWithMetadata("order", 7);

        assertEquals("order", result.getSceneId());
        assertEquals(7, result.getSlotId());
        assertEquals(42L, result.getId());
        assertEquals("42", result.getIdText());
        assertTrue(result.getGeneratedAtMillis() > 0);
    }

    @Test
    public void shouldRejectWrongTokenAsUnauthenticated() {
        AegisIdGrpcClient client = newClient("wrong-token");

        try {
            client.nextId("order", 7);
            fail("wrong token must be rejected");
        } catch (AegisIdGrpcClientException expected) {
            assertEquals(Status.Code.UNAUTHENTICATED, expected.getCode());
            assertTrue(expected.isRequestDelivered());
        }
    }

    @Test
    public void shouldRejectInvalidSlotAsInvalidArgument() {
        AegisIdDataServiceGrpc.AegisIdDataServiceBlockingStub stub =
                newStubWithToken(TOKEN);

        try {
            stub.nextId(NextIdRequest.newBuilder()
                    .setSceneId("order")
                    .setSlotId(-1)
                    .build());
            fail("invalid slot must be rejected");
        } catch (StatusRuntimeException expected) {
            assertEquals(Status.Code.INVALID_ARGUMENT,
                    expected.getStatus().getCode());
        }
    }

    @Test
    public void shouldMapAegisExceptionToFailedPrecondition() {
        when(service.nextId("order", 7))
                .thenThrow(new AegisIdException("slot is frozen"));
        AegisIdGrpcClient client = newClient(TOKEN);

        try {
            client.nextId("order", 7);
            fail("frozen slot must be rejected");
        } catch (AegisIdGrpcClientException expected) {
            assertEquals(Status.Code.FAILED_PRECONDITION, expected.getCode());
            assertNotNull(expected.getMessage());
        }
    }

    private AegisIdGrpcClient newClient(String token) {
        return new AegisIdGrpcClient(channel, token, 1000L);
    }

    private AegisIdDataServiceGrpc.AegisIdDataServiceBlockingStub newStubWithToken(
            String token) {
        Metadata metadata = new Metadata();
        metadata.put(AegisIdGrpcTokenInterceptor.TOKEN_KEY, token);
        return AegisIdDataServiceGrpc.newBlockingStub(channel)
                .withInterceptors(
                        MetadataUtils.newAttachHeadersInterceptor(metadata));
    }
}
