package com.meepio.middleware.aegis.id.server.web;

import com.meepio.middleware.aegis.id.boot.AegisIdProperties;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.service.InMemoryAegisIdService;
import org.junit.Before;
import org.junit.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 内置 K8s 探针测试。 */
public class AegisIdServerProbeControllerTest {
    private AegisIdService service;
    private AegisIdProperties properties;

    @Before
    public void setUp() {
        service = new InMemoryAegisIdService(new AegisIdSettings());
        properties = new AegisIdProperties();
        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "test");
        service.createSlot("order", 3, 1L, 1L, "test");
    }

    @Test
    public void shouldAlwaysReportLivenessUp() throws Exception {
        mockMvc().perform(get("/actuator/health/liveness")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    public void shouldReportReadinessUpWhenNoTargetConfigured() throws Exception {
        mockMvc().perform(get("/actuator/health/readiness")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.targetConfigured").value(false));
    }

    @Test
    public void shouldReportReadinessUpForNormalTarget() throws Exception {
        properties.getHealth().setSceneId("order");
        properties.getHealth().setSlotId(3);

        mockMvc().perform(get("/actuator/health/readiness")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.sceneId").value("order"))
                .andExpect(jsonPath("$.slotId").value(3));
    }

    @Test
    public void shouldRemoveTrafficWhenTargetMissing() throws Exception {
        properties.getHealth().setSceneId("not-exist");
        properties.getHealth().setSlotId(3);

        mockMvc().perform(get("/actuator/health/readiness")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("OUT_OF_SERVICE"))
                .andExpect(jsonPath("$.reason").value("SCENE_NOT_FOUND"));
    }

    @Test
    public void shouldRemoveTrafficWhenSlotFrozen() throws Exception {
        properties.getHealth().setSceneId("order");
        properties.getHealth().setSlotId(3);
        service.freezeSlot("order", 3);

        mockMvc().perform(get("/actuator/health/readiness")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("OUT_OF_SERVICE"))
                .andExpect(jsonPath("$.reason").value("ID_ISSUANCE_STOPPED"));
    }

    private MockMvc mockMvc() {
        return MockMvcBuilders.standaloneSetup(
                new AegisIdServerProbeController(service, properties)).build();
    }
}
