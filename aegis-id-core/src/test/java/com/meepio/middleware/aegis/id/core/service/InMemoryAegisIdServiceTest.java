package com.meepio.middleware.aegis.id.core.service;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.RangeGrantStatus;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneQuery;
import com.meepio.middleware.aegis.id.core.model.SceneStatus;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class InMemoryAegisIdServiceTest {

    @Test
    public void shouldListScenesWithFiltersAndStablePagination() {
        InMemoryAegisIdService service = new InMemoryAegisIdService(new AegisIdSettings());
        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "order-app");
        service.createScene("payment", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "payment-app");

        java.util.List<Scene> all = service.listScenes(
                new SceneQuery(10, 0, null, SceneStatus.ACTIVE, null));
        java.util.List<Scene> secondPage = service.listScenes(
                new SceneQuery(1, 1, null, SceneStatus.ACTIVE, null));
        java.util.List<Scene> filtered = service.listScenes(
                new SceneQuery(10, 0, null, null, "payment-app"));

        assertEquals(2, all.size());
        assertEquals("order", all.get(0).getSceneId());
        assertEquals("payment", all.get(1).getSceneId());
        assertEquals(1, secondPage.size());
        assertEquals("payment", secondPage.get(0).getSceneId());
        assertEquals(1, filtered.size());
        assertEquals("payment", filtered.get(0).getSceneId());
    }

    @Test
    public void shouldListSlotsInSlotIdOrderAndRejectUnknownScene() {
        InMemoryAegisIdService service = new InMemoryAegisIdService(new AegisIdSettings());
        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "order-app");
        service.createSlot("order", 5, 1L, 1L, "owner-5");
        service.createSlot("order", 1, 1L, 1L, "owner-1");

        java.util.List<SlotState> slots = service.listSlots("order");

        assertEquals(2, slots.size());
        assertEquals(1, slots.get(0).getSlotId());
        assertEquals(5, slots.get(1).getSlotId());

        try {
            service.listSlots("missing");
            fail("unknown scene must not be treated as an empty slot list");
        } catch (AegisIdException expected) {
            // 管理后台需要区分“场景不存在”和“场景存在但没有槽”。
        }
    }

    @Test
    public void shouldCreateSceneAuthorizeAndAllocate() {
        AegisIdSettings settings = new AegisIdSettings();
        InMemoryAegisIdService service = new InMemoryAegisIdService(settings);

        Scene scene = service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("order", 3, 1L, 1L, "owner");
        RangeGrant grant = service.authorize("order", 3, "R-001", 1000L,
                "owner", "fp-001");
        AllocObservation observation = service.allocate("order", 3, "A-001", 100, "jvm-1");
        long id = service.nextId("order", 3);
        SlotState latestSlot = service.getSlotState("order", 3);

        assertEquals(SceneStatus.ACTIVE, scene.getStatus());
        assertEquals(SlotRuntimeState.NORMAL, latestSlot.getRuntimeState());
        assertEquals(0L, grant.getStart());
        assertEquals(1000L, grant.getEnd());
        assertEquals(0L, observation.getStart());
        assertEquals(100L, observation.getEnd());
        assertEquals(101L, latestSlot.getCurrentSeq());
        assertEquals(IdLayout.V1_SLOT8_SEQ55.encode(3, 100L), id);
    }

    @Test
    public void shouldRejectDuplicateRangeIdAndAllocId() {
        InMemoryAegisIdService service = new InMemoryAegisIdService(new AegisIdSettings());
        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("order", 3, 1L, 1L, "owner");
        service.authorize("order", 3, "R-001", 1000L, "owner", "fp-001");
        service.allocate("order", 3, "A-001", 100, "jvm-1");

        try {
            service.authorize("order", 3, "R-001", 1000L, "owner", "fp-002");
            fail("duplicate rangeId should be rejected");
        } catch (AegisIdException expected) {
        }
        try {
            service.allocate("order", 3, "A-001", 100, "jvm-2");
            fail("duplicate allocId should be rejected");
        } catch (AegisIdException expected) {
        }
    }

    @Test
    public void shouldFreezeAndRejectAllocation() {
        InMemoryAegisIdService service = new InMemoryAegisIdService(new AegisIdSettings());
        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("order", 3, 1L, 1L, "owner");
        service.authorize("order", 3, "R-001", 1000L, "owner", "fp-001");
        service.freezeSlot("order", 3);

        try {
            service.allocate("order", 3, "A-001", 100, "jvm-1");
            fail("frozen slot should reject allocation");
        } catch (AegisIdException expected) {
        }
        try {
            service.nextId("order", 3);
            fail("frozen slot should reject nextId");
        } catch (AegisIdException expected) {
        }
    }

    @Test
    public void shouldPromoteEpochToDbOnlyAndSkipUncertainTail() {
        InMemoryAegisIdService service = new InMemoryAegisIdService(new AegisIdSettings());
        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("order", 3, 1L, 1L, "owner");
        service.authorize("order", 3, "R-001", 1000L, "owner", "fp-001");
        service.freezeSlot("order", 3);

        SlotState promoted = service.promoteEpochToDbOnly("order", 3,
                1L, 1800L, "operator", "redis rollback");

        assertEquals(2L, promoted.getEpoch());
        assertEquals(2L, promoted.getRouteVersion());
        assertEquals(1800L, promoted.getAuthorizedEnd());
        assertEquals(SlotRuntimeState.DB_ONLY, promoted.getRuntimeState());
        assertEquals(RangeGrantStatus.ABANDONED,
                service.getRangeGrant("R-001").getStatus());

        RangeGrant next = service.authorize("order", 3, "R-002", 100L,
                "owner", "fp-002");
        assertEquals(2L, next.getEpoch());
        assertEquals(1800L, next.getStart());
        assertEquals(1900L, next.getEnd());

        try {
            service.authorize("order", 3, "R-001", 1000L, "owner", "fp-001");
            fail("old epoch range replay should be rejected");
        } catch (AegisIdException expected) {
            // 旧代授权已经废弃，不能用旧 rangeId 重新进入可安装状态。
        }
    }

    @Test
    public void shouldRejectEpochPromotionFromNormalOrStaleEpoch() {
        InMemoryAegisIdService service = new InMemoryAegisIdService(new AegisIdSettings());
        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("order", 3, 1L, 1L, "owner");

        try {
            service.promoteEpochToDbOnly("order", 3, 1L, 100L,
                    "operator", "without isolation");
            fail("promotion from NORMAL should be rejected");
        } catch (AegisIdException expected) {
            // 必须先冻结或标记 SUSPECT，证明旧入口已进入隔离流程。
        }

        service.freezeSlot("order", 3);
        service.promoteEpochToDbOnly("order", 3, 1L, 100L,
                "operator", "first promotion");
        try {
            service.promoteEpochToDbOnly("order", 3, 1L, 200L,
                    "operator", "stale retry");
            fail("stale epoch should be rejected");
        } catch (AegisIdException expected) {
            // 重复提交不能二次推进，只能查询当前 DB_ONLY 状态。
        }
    }
}
