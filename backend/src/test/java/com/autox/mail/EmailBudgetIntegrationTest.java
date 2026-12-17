package com.autox.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.support.AbstractIntegrationTest;
import com.autox.user.UserRole;
import com.autox.user.UserStatus;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

/** Decision D8: the last 24 hours' e-mails against Brevo's 300 a day, an alert at 80 %. */
class EmailBudgetIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private EmailBudget budget;

    private String adminEmail;

    @BeforeEach
    void setUp() {
        cleaner.truncateTransactionalTables();
        adminEmail = uniqueEmail("budget-admin");
        createUser(adminEmail, UserRole.ADMIN, UserStatus.ACTIVE);
    }

    @Test
    @DisplayName("one alert to the administrators at 240 sent in 24 hours, and no other for a day")
    void alert() {
        sent(239, Duration.ofHours(2));
        sent(50, Duration.ofHours(30)); // yesterday's: outside the window
        assertThat(budget.check(Instant.now())).isZero();

        sent(1, Duration.ofMinutes(5));
        assertThat(budget.check(Instant.now())).isOne();
        assertThat(jdbcTemplate.queryForObject("""
                SELECT recipient FROM outbox_email WHERE email_type = 'EMAIL_BUDGET_ALERT'""", String.class))
                .isEqualTo(adminEmail);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT body_text FROM outbox_email WHERE email_type = 'EMAIL_BUDGET_ALERT'""", String.class))
                .contains("240").contains("300");

        sent(10, Duration.ofMinutes(1));
        assertThat(budget.check(Instant.now())).isZero();
    }

    @Test
    @DisplayName("the admin dashboard reads the count, for administrators only")
    void usage() throws Exception {
        sent(12, Duration.ofHours(1));
        JsonNode admin = json(mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", adminEmail, "password", "correct-horse-battery"))))
                .andExpect(status().isOk()).andReturn());
        mockMvc.perform(get("/api/v1/admin/stats/email-budget").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentLast24Hours").value(12))
                .andExpect(jsonPath("$.dailyLimit").value(300))
                .andExpect(jsonPath("$.alertAt").value(240));
        JsonNode user = register(uniqueEmail("budget-user"), UserRole.PARTICULIER);
        mockMvc.perform(get("/api/v1/admin/stats/email-budget").header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(status().isForbidden());
    }

    private void sent(int count, Duration ago) {
        for (int i = 0; i < count; i++) {
            jdbcTemplate.update("""
                    INSERT INTO outbox_email (id, recipient, subject, email_type, status, created_at, sent_at)
                    VALUES (?, 'quelqu.un@exemple.fr', 'Objet', 'PASSWORD_RESET', 'SENT', now() - ?::interval,
                            now() - ?::interval)""",
                    UUID.randomUUID(), ago.toSeconds() + " seconds", ago.toSeconds() + " seconds");
        }
    }
}
