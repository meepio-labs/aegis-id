package com.meepio.middleware.aegis.id.grpc.client;

import com.meepio.middleware.aegis.id.client.AegisIdClient;
import com.meepio.middleware.aegis.id.client.NextIdResult;
import com.meepio.middleware.aegis.id.grpc.proto.AegisIdDataServiceGrpc;
import com.meepio.middleware.aegis.id.grpc.proto.NextIdRequest;
import com.meepio.middleware.aegis.id.grpc.proto.NextIdResponse;
import com.meepio.middleware.aegis.id.grpc.server.AegisIdGrpcTokenInterceptor;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Aegis ID gRPC 客户端。
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>本地校验 sceneId / slotId，避免发送明显非法请求；</li>
 *   <li>把 Token 放入 gRPC Metadata；</li>
 *   <li>调用 AegisIdDataService.NextId；</li>
 *   <li>校验响应中的 sceneId / slotId / id 字符串；</li>
 *   <li>转换为业务 SDK 的 NextIdResult。</li>
 * </ol>
 *
 * <p>安全边界：NextId 不是幂等接口。客户端收到任何 gRPC 错误都不自动重试；
 * 调用方若要补偿，必须自行定义幂等键并接受可能重复的业务语义。</p>
 */
public final class AegisIdGrpcClient implements AegisIdClient {
    /** gRPC Channel，由自动装配或宿主应用提供。 */
    private final ManagedChannel channel;

    /** 数据面 Token。 */
    private final String token;

    /** 单次调用 Deadline，单位毫秒。 */
    private final long deadlineMillis;

    public AegisIdGrpcClient(ManagedChannel channel, String token,
            long deadlineMillis) {
        this.channel = Objects.requireNonNull(channel, "channel must not be null");
        if (token == null || token.trim().isEmpty()) {
            throw new IllegalArgumentException("token must not be blank");
        }
        if (deadlineMillis <= 0) {
            throw new IllegalArgumentException("deadlineMillis must be positive");
        }
        this.token = token;
        this.deadlineMillis = deadlineMillis;
    }

    @Override
    public long nextId(String sceneId, int slotId) {
        return nextIdWithMetadata(sceneId, slotId).getId();
    }

    @Override
    public NextIdResult nextIdWithMetadata(String sceneId, int slotId) {
        validateArguments(sceneId, slotId);

        Metadata metadata = new Metadata();
        metadata.put(AegisIdGrpcTokenInterceptor.TOKEN_KEY, token);
        AegisIdDataServiceGrpc.AegisIdDataServiceBlockingStub stub =
                AegisIdDataServiceGrpc.newBlockingStub(channel)
                        .withInterceptors(
                                MetadataUtils.newAttachHeadersInterceptor(metadata))
                        .withDeadlineAfter(deadlineMillis, TimeUnit.MILLISECONDS);
        NextIdRequest request = NextIdRequest.newBuilder()
                .setSceneId(sceneId)
                .setSlotId(slotId)
                .build();
        try {
            NextIdResponse response = stub.nextId(request);
            return parseResponse(response, sceneId, slotId);
        } catch (StatusRuntimeException error) {
            Status.Code code = error.getStatus().getCode();
            throw new AegisIdGrpcClientException(
                    "grpc next-id failed, status=" + code
                            + ", description=" + error.getStatus().getDescription(),
                    code, true, error);
        }
    }

    private static void validateArguments(String sceneId, int slotId) {
        if (sceneId == null || sceneId.trim().isEmpty()) {
            throw new IllegalArgumentException("sceneId must not be blank");
        }
        if (slotId < 0 || slotId > 255) {
            throw new IllegalArgumentException(
                    "slotId must be between 0 and 255, actual=" + slotId);
        }
    }

    private static NextIdResult parseResponse(NextIdResponse response,
            String expectedSceneId, int expectedSlotId) {
        if (response == null) {
            throw new AegisIdGrpcClientException(
                    "grpc next-id response is null", Status.Code.INTERNAL, true);
        }
        if (!expectedSceneId.equals(response.getSceneId())) {
            throw new AegisIdGrpcClientException(
                    "grpc next-id scene mismatch, expected=" + expectedSceneId
                            + ", actual=" + response.getSceneId(),
                    Status.Code.INVALID_ARGUMENT, true);
        }
        if (expectedSlotId != response.getSlotId()) {
            throw new AegisIdGrpcClientException(
                    "grpc next-id slot mismatch, expected=" + expectedSlotId
                            + ", actual=" + response.getSlotId(),
                    Status.Code.INVALID_ARGUMENT, true);
        }
        try {
            long id = Long.parseLong(response.getId());
            return new NextIdResult(response.getSceneId(), response.getSlotId(),
                    id, response.getGeneratedAtMillis());
        } catch (RuntimeException error) {
            throw new AegisIdGrpcClientException(
                    "grpc next-id id is not a valid 64-bit decimal string: "
                            + response.getId(),
                    Status.Code.INVALID_ARGUMENT, true, error);
        }
    }
}
