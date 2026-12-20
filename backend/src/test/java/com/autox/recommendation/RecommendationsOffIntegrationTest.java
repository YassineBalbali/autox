package com.autox.recommendation;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/** AUTOX_RECOMMENDATIONS_ENABLED off, the default: the capabilities say so and the rest is 404. */
class RecommendationsOffIntegrationTest extends AbstractIntegrationTest {

    @Test
    @DisplayName("off: unavailable, and the recommendations and the click counter are 404")
    void off() throws Exception {
        mockMvc.perform(get("/api/v1/listings/recommendations/capabilities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
        mockMvc.perform(post("/api/v1/listings/recommendations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"favourites\":[],\"viewed\":[]}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/listings/recommendations/clicks").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"surface\":\"FOR_YOU\"}"))
                .andExpect(status().isNotFound());
    }
}
