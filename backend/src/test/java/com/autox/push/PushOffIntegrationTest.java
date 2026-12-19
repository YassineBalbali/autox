package com.autox.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.support.AbstractIntegrationTest;
import com.autox.user.UserRole;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.transaction.support.TransactionTemplate;

/** With {@code AUTOX_PUSH_ENABLED} off, the default: push says so, answers 404 and queues nothing. */
class PushOffIntegrationTest extends AbstractIntegrationTest {

    @Autowired MessagePushNotifier notifier;
    @Autowired TransactionTemplate transactions;

    @Test
    @DisplayName("the capabilities say unavailable; the devices and settings are 404; nothing is queued")
    void off() throws Exception {
        mockMvc.perform(get("/api/v1/push/capabilities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
        JsonNode user = register(uniqueEmail("push-off"), UserRole.PARTICULIER);
        mockMvc.perform(put("/api/v1/me/devices").header(HttpHeaders.AUTHORIZATION, bearer(user))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"t\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/me/devices/remove").header(HttpHeaders.AUTHORIZATION, bearer(user))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"t\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/me/notifications").header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(status().isNotFound());

        // A phone left from when the switch was on gets nothing.
        java.util.UUID id = java.util.UUID.fromString(user.get("user").get("id").asText());
        jdbcTemplate.update("INSERT INTO push_device (id, user_id, token) VALUES (gen_random_uuid(), ?, 'left-over')", id);
        transactions.executeWithoutResult(status -> notifier.messageSent(java.util.UUID.randomUUID(), id, "Peugeot 208"));
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_push", Integer.class)).isZero();
    }
}
