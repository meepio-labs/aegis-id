package com.meepio.middleware.aegis.id.grpc.server;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.grpc.proto.AegisIdDataServiceGrpc;
import com.meepio.middleware.aegis.id.grpc.proto.NextIdRequest;
import com.meepio.middleware.aegis.id.grpc.proto.NextIdResponse;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;

import java.util.Objects;

/**
 * Aegis ID gRPC 数据面服务实现。
 *
 * <p>该类只暴露取号能力，不暴露创建场景、授权、冻结、epoch 提升等控制面动作。
 * 它复用宿主应用中的 {@link AegisIdService}，不创建新的权威状态。</p>
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>校验 sceneId 与 slotId；</li>
 *   <li>调用本地 AegisIdService.nextId；</li>
 *   <li>把 64 位 ID 转为字符串返回，避免跨语言精度丢失；</li>
 *   <li>把业务异常映射为明确的 gRPC Status。</li>
 * </ol>
 */
public final class AegisIdGrpcDataService
        extends AegisIdDataServiceGrpc.AegisIdDataServiceImplBase {

    /** 本地发号服务，由宿主应用装配。 */
    private final AegisIdService service;

    public AegisIdGrpcDataService(AegisIdService service) {
        this.service = Objects.requireNonNull(service, "service must not be null");
    }

    @Override
    public void nextId(NextIdRequest request,
            StreamObserver<NextIdResponse> responseObserver) {
        try {
            String sceneId = requireScene(request.getSceneId());
            int slotId = requireSlot(request.getSlotId());
            long id = service.nextId(sceneId, slotId);
            NextIdResponse response = NextIdResponse.newBuilder()
                    .setSceneId(sceneId)
                    .setSlotId(slotId)
                    .setId(Long.toString(id))
                    .setGeneratedAtMillis(System.currentTimeMillis())
                    .build();
            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (IllegalArgumentException error) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription(error.getMessage())
                    .asException());
        } catch (AegisIdException error) {
            responseObserver.onError(Status.FAILED_PRECONDITION
                    .withDescription(error.getMessage())
                    .asException());
        } catch (RuntimeException error) {
            responseObserver.onError(Status.INTERNAL
                    .withDescription("aegis id service failed: "
                            + error.getMessage())
                    .asException());
        }
    }

    private static String requireScene(String sceneId) {
        if (sceneId == null || sceneId.trim().isEmpty()) {
            throw new IllegalArgumentException("sceneId must not be blank");
        }
        return sceneId;
    }

    private static int requireSlot(int slotId) {
        if (slotId < 0 || slotId > 255) {
            throw new IllegalArgumentException(
                    "slotId must be between 0 and 255, actual=" + slotId);
        }
        return slotId;
    }
}
