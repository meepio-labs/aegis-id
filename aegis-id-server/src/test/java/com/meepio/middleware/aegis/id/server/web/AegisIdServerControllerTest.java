package com.meepio.middleware.aegis.id.server.web;

import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.service.InMemoryAegisIdService;
import com.meepio.middleware.aegis.id.server.boot.AegisIdServerProperties;
import org.junit.Before;
import org.junit.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** REMOTE 数据面 Controller 测试。 */
public class AegisIdServerControllerTest {
    private MockMvc mockMvc;
    private AegisIdService service;

    @Before
    public void setUp() {
        AegisIdServerProperties properties = new AegisIdServerProperties();
        properties.setEnabled(true);
        properties.setToken("test-token");
        service = new InMemoryAegisIdService(new AegisIdSettings());
        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "test");
        service.createSlot("order", 3, 1L, 1L, "test");
        service.authorize("order", 3, "R-SERVER-001", 1000L,
                "test", "controller-test");
        mockMvc = MockMvcBuilders.standaloneSetup(
                new AegisIdServerController(service, properties)).build();
    }

    @Test
    public void shouldReturnNextIdAsString() throws Exception {
        mockMvc.perform(get("/api/v1/scenes/order/slots/3/next-id")
                        .header(AegisIdServerController.TOKEN_HEADER, "test-token")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sceneId").value("order"))
                .andExpect(jsonPath("$.slotId").value(3))
                .andExpect(jsonPath("$.id").value("108086391056891904"));
    }

    @Test
    public void shouldRejectMissingToken() throws Exception {
        mockMvc.perform(get("/api/v1/scenes/order/slots/3/next-id")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void shouldRejectWrongToken() throws Exception {
        mockMvc.perform(get("/api/v1/scenes/order/slots/3/next-id")
                        .header(AegisIdServerController.TOKEN_HEADER, "bad-token")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void shouldMapServiceExceptionToConflict() throws Exception {
        mockMvc.perform(get("/api/v1/scenes/not-exist/slots/3/next-id")
                        .header(AegisIdServerController.TOKEN_HEADER, "test-token")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict());
    }
}
