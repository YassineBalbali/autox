package com.autox.favourite;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.support.AbstractIntegrationTest;
import com.autox.user.UserRole;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

/** With the switch off (the default): favourites stay on each device. */
class FavouritesOffIntegrationTest extends AbstractIntegrationTest {

    @Test
    @DisplayName("the capabilities say so, and the account's favourites and switches are 404")
    void off() throws Exception {
        mockMvc.perform(get("/api/v1/favourites/capabilities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
        JsonNode user = register(uniqueEmail("fav-off"), UserRole.PARTICULIER);
        mockMvc.perform(get("/api/v1/me/favourites").header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/v1/me/favourites/" + UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/me/notifications").header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(status().isNotFound());
    }
}
