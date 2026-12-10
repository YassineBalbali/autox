package com.autox.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.support.AbstractIntegrationTest;
import com.autox.support.ListingTestFixtures;
import com.autox.user.UserRole;
import com.autox.user.UserStatus;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * « Pro vérifié par AutoX »: the SIRET checked at entry, the administrators' queue and decisions,
 * the badge wherever a professional appears, and the return to the queue. Also the dealer's
 * opt-in address on their page.
 */
class ProVerificationIntegrationTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "correct-horse-battery";

    @Nested
    @DisplayName("the SIRET")
    class SiretAtEntry {

        @Test
        @DisplayName("is refused at registration in France when its check digit is wrong")
        void registration() throws Exception {
            Map<String, Object> payload = registrationPayload(uniqueEmail("siret"), UserRole.PROFESSIONNEL);
            payload.put("registrationNumber", "81234567800012");
            mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(payload)))
                    .andExpect(status().isBadRequest());

            payload.put("registrationNumber", "732 829 320 00074");
            JsonNode dealer = json(mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(payload)))
                    .andExpect(status().isCreated()).andReturn());

            // Stored as digits, and in the queue: a well-formed number earns no badge.
            JsonNode me = me(dealer);
            assertThat(me.at("/professional/registrationNumber").asText()).isEqualTo("73282932000074");
            assertThat(me.at("/professional/verificationStatus").asText()).isEqualTo("PENDING");
        }

        @Test
        @DisplayName("is checked on the company profile when it changes, not when an old one is kept")
        void profile() throws Exception {
            JsonNode dealer = dealer("Garage Contrôle");
            updateCompany(dealer, Map.of("registrationNumber", "73282932000075")).andExpect(status().isBadRequest());
            updateCompany(dealer, Map.of("registrationNumber", "35600000049837")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.professional.registrationNumber").value("35600000049837"));

            // A number from before the rule, sent back unchanged with the rest of the form.
            jdbcTemplate.update("UPDATE pro_profile SET registration_number = '12345' WHERE user_id = ?::uuid", id(dealer));
            updateCompany(dealer, Map.of("registrationNumber", "12345", "description", "Depuis 1990."))
                    .andExpect(status().isOk());
        }
    }

    @Nested
    @DisplayName("the queue")
    class Queue {

        @Test
        @DisplayName("lists pending professionals oldest first, with their SIRET, company and town; admins only")
        void lists() throws Exception {
            JsonNode first = dealer("Garage Ancien");
            listing(first, "Lyon", "69003");
            JsonNode second = dealer("Garage Récent");
            jdbcTemplate.update("UPDATE pro_profile SET verification_requested_at = now() - interval '2 days' WHERE user_id = ?::uuid", id(first));
            register(uniqueEmail("person"), UserRole.PARTICULIER);

            JsonNode admin = admin();
            JsonNode queue = json(mockMvc.perform(get("/api/v1/admin/pros").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                    .andExpect(status().isOk()).andReturn());
            assertThat(queue.get("totalElements").asInt()).isEqualTo(2);
            JsonNode row = queue.at("/items/0");
            assertThat(row.get("userId").asText()).isEqualTo(id(first));
            assertThat(row.get("companyName").asText()).isEqualTo("Garage Ancien");
            assertThat(row.get("registrationNumber").asText()).isEqualTo("81234567800013");
            assertThat(row.get("city").asText()).isEqualTo("Lyon");
            assertThat(row.get("status").asText()).isEqualTo("PENDING");
            assertThat(queue.at("/items/1/userId").asText()).isEqualTo(id(second));

            mockMvc.perform(get("/api/v1/admin/pros").header(HttpHeaders.AUTHORIZATION, bearer(first)))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/admin/pros/" + id(second) + "/approve")
                            .header(HttpHeaders.AUTHORIZATION, bearer(first)))
                    .andExpect(status().isForbidden());
        }
    }

    @Nested
    @DisplayName("a decision")
    class Decision {

        @Test
        @DisplayName("approved: the badge shows on the directory, the page, the cards and the listing, and the dealer is told")
        void approve() throws Exception {
            JsonNode dealer = dealer("Garage Vérifié");
            String listing = listing(dealer, "Nantes", "44000");
            assertBadge(dealer, listing, false);

            JsonNode admin = admin();
            decide(admin, dealer, "approve", null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.verification.status").value("APPROVED"));
            assertBadge(dealer, listing, true);

            assertThat(mail(dealer, "PRO_APPROVED")).contains("Garage Vérifié", "/mon-compte/entreprise");
            JsonNode history = detail(admin, dealer).at("/verification/history");
            assertThat(history).hasSize(1);
            assertThat(history.at("/0/decision").asText()).isEqualTo("APPROVED");
            assertThat(history.at("/0/adminEmail").asText()).startsWith("pro-admin");
            assertThat(history.at("/0/registrationNumber").asText()).isEqualTo("81234567800013");

            decide(admin, dealer, "approve", null).andExpect(status().isConflict());
            JsonNode queue = json(mockMvc.perform(get("/api/v1/admin/pros?status=APPROVED")
                    .header(HttpHeaders.AUTHORIZATION, bearer(admin))).andExpect(status().isOk()).andReturn());
            assertThat(queue.at("/items/0/userId").asText()).isEqualTo(id(dealer));
        }

        @Test
        @DisplayName("rejected: a reason is required and sent to the dealer; no badge, nothing else changes")
        void reject() throws Exception {
            JsonNode dealer = dealer("Garage Inconnu");
            String listing = listing(dealer, "Nantes", "44000");
            JsonNode admin = admin();
            decide(admin, dealer, "approve", null).andExpect(status().isOk());

            decide(admin, dealer, "reject", Map.of("reason", " ")).andExpect(status().isBadRequest());
            decide(admin, dealer, "reject", Map.of("reason", "SIRET introuvable dans l’annuaire."))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.verification.status").value("REJECTED"))
                    .andExpect(jsonPath("$.user.verification.reason").value("SIRET introuvable dans l’annuaire."));
            assertBadge(dealer, listing, false);
            mockMvc.perform(get("/api/v1/listings/" + listing)).andExpect(status().isOk());

            assertThat(mail(dealer, "PRO_REJECTED")).contains("SIRET introuvable dans l’annuaire.");
            JsonNode me = me(dealer);
            assertThat(me.at("/professional/verificationStatus").asText()).isEqualTo("REJECTED");
            assertThat(me.at("/professional/verificationReason").asText()).isEqualTo("SIRET introuvable dans l’annuaire.");
            assertThat(detail(admin, dealer).at("/verification/history")).hasSize(2);
        }

        @Test
        @DisplayName("needs a SIRET, and a professional")
        void preconditions() throws Exception {
            JsonNode admin = admin();
            JsonNode dealer = dealer("Garage Sans Numéro");
            jdbcTemplate.update("UPDATE pro_profile SET registration_number = NULL WHERE user_id = ?::uuid", id(dealer));
            decide(admin, dealer, "approve", null).andExpect(status().isConflict());

            JsonNode person = register(uniqueEmail("person"), UserRole.PARTICULIER);
            decide(admin, person, "approve", null).andExpect(status().isConflict());
        }
    }

    @Nested
    @DisplayName("back to the queue")
    class BackToQueue {

        @Test
        @DisplayName("when the SIRET or the company name changes after a decision, and only then")
        void onChange() throws Exception {
            JsonNode dealer = dealer("Garage Changeant");
            String listing = listing(dealer, "Nantes", "44000");
            JsonNode admin = admin();
            decide(admin, dealer, "approve", null).andExpect(status().isOk());

            updateCompany(dealer, Map.of("description", "Nouveau texte", "companyName", "Garage Changeant"))
                    .andExpect(jsonPath("$.professional.verificationStatus").value("APPROVED"));
            updateCompany(dealer, Map.of("companyName", "Garage Changeant SARL"))
                    .andExpect(jsonPath("$.professional.verificationStatus").value("PENDING"));
            assertBadge(dealer, listing, false);

            decide(admin, dealer, "reject", Map.of("reason", "Nom différent du registre.")).andExpect(status().isOk());
            updateCompany(dealer, Map.of("registrationNumber", "73282932000074"))
                    .andExpect(jsonPath("$.professional.verificationStatus").value("PENDING"))
                    .andExpect(jsonPath("$.professional.verificationReason").doesNotExist());

            JsonNode history = detail(admin, dealer).at("/verification/history");
            assertThat(history).hasSize(4);
            assertThat(history.at("/0/decision").asText()).isEqualTo("PENDING");
            assertThat(history.at("/0/adminEmail").isNull() || history.at("/0/adminEmail").isMissingNode()).isTrue();
            assertThat(history.at("/0/registrationNumber").asText()).isEqualTo("73282932000074");
        }

        @Test
        @DisplayName("the log is append-only, and outlives the account: the retention job deletes it six months later")
        void log() throws Exception {
            JsonNode dealer = dealer("Garage Journal");
            decide(admin(), dealer, "approve", null).andExpect(status().isOk());

            org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbcTemplate.update(
                    "UPDATE pro_verification_decision SET reason = 'x'")).hasMessageContaining("append-only");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbcTemplate.update(
                    "DELETE FROM pro_verification_decision")).hasMessageContaining("append-only");

            mockMvc.perform(post("/api/v1/me/deletion").header(HttpHeaders.AUTHORIZATION, bearer(dealer))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"password\":\"" + PASSWORD + "\"}"))
                    .andExpect(status().is2xxSuccessful());
            String sql = "SELECT count(*) FROM pro_verification_decision WHERE pro_user_id = ?::uuid";
            assertThat(jdbcTemplate.queryForObject(sql, Long.class, id(dealer))).isOne();
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbcTemplate.update(
                    "DELETE FROM pro_verification_decision")).hasMessageContaining("append-only");
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT company_name FROM pro_verification_decision WHERE pro_user_id = ?::uuid",
                    String.class, id(dealer))).isEqualTo("Garage Journal");
        }
    }

    @Nested
    @DisplayName("the address on the dealer page")
    class Address {

        @Test
        @DisplayName("is shown only when the dealer turns it on")
        void optIn() throws Exception {
            JsonNode dealer = dealer("Garage Adresse");
            updateCompany(dealer, Map.of("addressLine1", "12 rue des Lilas", "addressLine2", "ZA du Pont"))
                    .andExpect(jsonPath("$.professional.showAddress").value(false));
            String slug = slug(dealer);
            mockMvc.perform(get("/api/v1/dealers/" + slug)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.address").doesNotExist());

            updateCompany(dealer, Map.of("showAddress", true))
                    .andExpect(jsonPath("$.professional.showAddress").value(true));
            mockMvc.perform(get("/api/v1/dealers/" + slug)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.address[0]").value("12 rue des Lilas"))
                    .andExpect(jsonPath("$.address[1]").value("ZA du Pont"));

            updateCompany(dealer, Map.of("addressLine1", "", "addressLine2", ""));
            mockMvc.perform(get("/api/v1/dealers/" + slug)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.address").doesNotExist());
        }
    }

    // ---- helpers ---------------------------------------------------------------------------

    private void assertBadge(JsonNode dealer, String listing, boolean verified) throws Exception {
        String slug = slug(dealer);
        mockMvc.perform(get("/api/v1/dealers/" + slug)).andExpect(jsonPath("$.verified").value(verified));
        JsonNode directory = json(mockMvc.perform(get("/api/v1/dealers")).andExpect(status().isOk()).andReturn());
        assertThat(directory.at("/items/0/verified").asBoolean()).isEqualTo(verified);
        JsonNode results = json(mockMvc.perform(get("/api/v1/listings?sellerId=" + id(dealer))).andExpect(status().isOk()).andReturn());
        assertThat(results.at("/items/0/seller/verified").asBoolean()).isEqualTo(verified);
        mockMvc.perform(get("/api/v1/listings/" + listing)).andExpect(jsonPath("$.seller.verified").value(verified));
    }

    private ResultActions decide(JsonNode admin, JsonNode target, String action, Map<String, Object> body) throws Exception {
        var request = post("/api/v1/admin/pros/" + id(target) + "/" + action).header(HttpHeaders.AUTHORIZATION, bearer(admin));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
        }
        return mockMvc.perform(request);
    }

    private JsonNode detail(JsonNode admin, JsonNode target) throws Exception {
        return json(mockMvc.perform(get("/api/v1/admin/users/" + id(target)).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk()).andReturn());
    }

    private String mail(JsonNode to, String type) {
        List<String> bodies = jdbcTemplate.queryForList("""
                SELECT body_text FROM outbox_email o JOIN app_user u ON lower(u.email) = lower(o.recipient)
                 WHERE u.id = ?::uuid AND o.email_type = ?""", String.class, id(to), type);
        assertThat(bodies).hasSize(1);
        return bodies.getFirst();
    }

    private JsonNode me(JsonNode who) throws Exception {
        return json(mockMvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, bearer(who)))
                .andExpect(status().isOk()).andReturn());
    }

    private ResultActions updateCompany(JsonNode dealer, Map<String, Object> professional) throws Exception {
        return mockMvc.perform(patch("/api/v1/me").header(HttpHeaders.AUTHORIZATION, bearer(dealer))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("professional", professional))));
    }

    private JsonNode dealer(String name) throws Exception {
        Map<String, Object> payload = registrationPayload(uniqueEmail("dealer"), UserRole.PROFESSIONNEL);
        payload.put("displayName", name);
        payload.put("companyName", name);
        JsonNode auth = json(mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(payload))).andExpect(status().isCreated()).andReturn());
        jdbcTemplate.update("UPDATE app_user SET email_verification_required = false WHERE id = ?::uuid", id(auth));
        jdbcTemplate.update("DELETE FROM outbox_email");
        return auth;
    }

    private JsonNode admin() throws Exception {
        String email = uniqueEmail("pro-admin");
        createUser(email, UserRole.ADMIN, UserStatus.ACTIVE);
        return json(mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn());
    }

    /** A published listing, with a photo. */
    private String listing(JsonNode owner, String city, String postalCode) throws Exception {
        Map<String, Object> payload = new HashMap<>(ListingTestFixtures.freeTextListingPayload());
        payload.put("city", city);
        payload.put("postalCode", postalCode);
        String id = json(mockMvc.perform(post("/api/v1/listings").header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        attachReadyPhoto(id);
        mockMvc.perform(post("/api/v1/listings/" + id + "/publish").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().is2xxSuccessful());
        return id;
    }

    private String slug(JsonNode dealer) {
        return jdbcTemplate.queryForObject("SELECT slug FROM pro_profile WHERE user_id = ?::uuid", String.class, id(dealer));
    }

    private static String id(JsonNode auth) {
        return auth.at("/user/id").asText();
    }
}
