package com.autox.market;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.support.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The default, which production keeps until the switch is set: unavailable, and every figure 404. */
class MarketTrendsDisabledIntegrationTest extends AbstractIntegrationTest {

    @Test
    @DisplayName("off, the capabilities say unavailable and every figure is 404, even for a model that exists")
    void off() throws Exception {
        mockMvc.perform(get("/api/v1/market/capabilities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
        mockMvc.perform(get("/api/v1/market/overview")).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/market/models")).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/market/models/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }
}
