package com.autox.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.support.AbstractIntegrationTest;
import com.autox.support.ListingTestFixtures;
import com.autox.user.UserRole;
import com.autox.user.UserStatus;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** M1: a statement of reasons for every restriction, and the reporters told twice. */
class StatementsIntegrationTest extends AbstractIntegrationTest {

    private JsonNode seller;
    private JsonNode reporter;
    private JsonNode admin;
    private String listing;

    @BeforeEach
    void setUp() throws Exception {
        seller = register(uniqueEmail("sor-seller"), UserRole.PROFESSIONNEL);
        reporter = register(uniqueEmail("sor-reporter"), UserRole.PARTICULIER);
        admin = admin();
        listing = publishedListing(seller);
    }

    @Nested
    @DisplayName("a listing")
    class Listings {

        @Test
        @DisplayName("refused on review: the seller gets the statement, by e-mail and in their account, with the moderator's words but never the internal note")
        void rejected() throws Exception {
            decide(listing, "reject", Map.of("reasonCode", "CONTACT_DETAILS_IN_TEXT",
                    "note", "Numéro dans la description, troisième fois.",
                    "sellerMessage", "Retirez le numéro de téléphone de la description."))
                    .andExpect(status().isOk());

            JsonNode mine = decisions(seller);
            assertThat(mine).hasSize(1);
            JsonNode statement = mine.get(0);
            assertThat(statement.get("restriction").asText()).isEqualTo("LISTING_REJECTED");
            assertThat(statement.get("subjectId").asText()).isEqualTo(listing);
            assertThat(statement.get("summary").asText()).contains("a été refusée").contains("Vos autres annonces");
            assertThat(statement.get("reasonLabel").asText()).isEqualTo("Coordonnées dans le titre ou la description");
            assertThat(statement.get("facts").asText()).isEqualTo("Retirez le numéro de téléphone de la description.");
            assertThat(statement.get("trigger").asText()).contains("de sa propre initiative")
                    .contains("prise par une personne");
            assertThat(statement.get("rule").asText()).contains("article 4").contains("vos coordonnées dans le texte");
            assertThat(statement.get("source").asText()).isEqualTo("OWN_INITIATIVE");
            assertThat(statement.get("automatedDecision").asBoolean()).isFalse();
            assertThat(statement.get("contestableUntil").asText()).isNotBlank();
            assertThat(statement.toString()).doesNotContain("troisième fois");

            Map<String, Object> mail = lastMail(email(seller), "STATEMENT_OF_REASONS");
            assertThat((String) mail.get("subject")).isEqualTo("Votre annonce a été refusée");
            assertThat((String) mail.get("body_text")).contains("Ce que nous avons fait").contains("Pourquoi")
                    .contains("Ce qui a conduit à cette décision").contains("La règle appliquée")
                    .contains("Contester la décision").contains("/mon-compte/decisions/" + statement.get("id").asText())
                    .contains("Retirez le numéro").doesNotContain("troisième fois");

            assertThat(jdbcTemplate.queryForObject("SELECT source FROM moderation_action WHERE action = 'REJECT'",
                    String.class)).isEqualTo("OWN_INITIATIVE");
        }

        @Test
        @DisplayName("taken down after reports: led to by the first report, reports closed, each reporter told; reinstating marks the statement reversed")
        void removedAfterReports() throws Exception {
            JsonNode second = register(uniqueEmail("sor-second"), UserRole.PARTICULIER);
            report(reporter, listing, "SCAM").andExpect(status().isNoContent());
            report(second, listing, "MISLEADING").andExpect(status().isNoContent());

            Map<String, Object> received = lastMail(email(reporter), "REPORT_RECEIVED");
            assertThat((String) received.get("subject")).isEqualTo("Nous avons bien reçu votre signalement");
            assertThat((String) received.get("body_text")).contains("(motif : Arnaque)").contains("48 heures");

            decide(listing, "remove", Map.of("reasonCode", "SUSPECTED_FRAUD")).andExpect(status().isOk());

            JsonNode statement = decisions(seller).get(0);
            assertThat(statement.get("restriction").asText()).isEqualTo("LISTING_REMOVED");
            assertThat(statement.get("source").asText()).isEqualTo("USER_NOTICE");
            assertThat(statement.get("noticeReceivedAt").asText()).isNotBlank();
            assertThat(statement.get("trigger").asText()).startsWith("Un signalement d’un utilisateur, reçu le ");
            assertThat(statement.has("facts")).isFalse();
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM listing_report WHERE resolution = 'REMOVED'",
                    Integer.class)).isEqualTo(2);
            for (JsonNode who : List.of(reporter, second)) {
                assertThat((String) lastMail(email(who), "REPORT_OUTCOME").get("body_text"))
                        .contains("nous avons retiré cette annonce").doesNotContain("Contester cette décision");
            }
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT source FROM moderation_action WHERE action = 'REMOVE'", String.class)).isEqualTo("USER_NOTICE");

            mockMvc.perform(post("/api/v1/admin/listings/" + listing + "/reinstate").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                    .andExpect(status().isOk());
            assertThat(decisions(seller).get(0).get("reversedAt").asText()).isNotBlank();
        }

        @Test
        @DisplayName("reports dismissed: every reporter is told nothing was found, the seller gets nothing")
        void dismissed() throws Exception {
            report(reporter, listing, "MISLEADING").andExpect(status().isNoContent());
            String reportId = jdbcTemplate.queryForObject("SELECT id::text FROM listing_report", String.class);

            mockMvc.perform(post("/api/v1/admin/listing-reports/" + reportId + "/dismiss")
                            .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                    .andExpect(status().isNoContent());

            assertThat((String) lastMail(email(reporter), "REPORT_OUTCOME").get("body_text"))
                    .contains("pas constaté d’infraction").contains("l’annonce reste en ligne");
            assertThat(decisions(seller)).isEmpty();
        }

        @Test
        @DisplayName("taken down from the reports queue: the same statement, the report's reason")
        void fromReportsQueue() throws Exception {
            report(reporter, listing, "SCAM").andExpect(status().isNoContent());
            String reportId = jdbcTemplate.queryForObject("SELECT id::text FROM listing_report", String.class);

            mockMvc.perform(post("/api/v1/admin/listing-reports/" + reportId + "/remove")
                            .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                    .andExpect(status().isNoContent());

            JsonNode statement = decisions(seller).get(0);
            assertThat(statement.get("reasonCode").asText()).isEqualTo("SUSPECTED_FRAUD");
            assertThat(statement.get("source").asText()).isEqualTo("USER_NOTICE");
            assertThat(lastMail(email(reporter), "REPORT_OUTCOME")).isNotNull();
        }
    }

    @Test
    @DisplayName("a message hidden: its sender gets the statement, its reporter the acknowledgement and the outcome")
    void messageHidden() throws Exception {
        String conversation = json(mockMvc.perform(post("/api/v1/listings/" + listing + "/conversation")
                        .header(HttpHeaders.AUTHORIZATION, bearer(reporter))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"Bonjour, toujours disponible ?\"}"))
                .andExpect(status().isOk()).andReturn()).get("id").asText();
        mockMvc.perform(post("/api/v1/conversations/" + conversation + "/messages").header(HttpHeaders.AUTHORIZATION, bearer(seller))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"Payez par coupon PCS.\"}"))
                .andExpect(status().isOk());
        String message = jdbcTemplate.queryForObject("SELECT id::text FROM message WHERE body LIKE 'Payez%'", String.class);
        mockMvc.perform(post("/api/v1/messages/" + message + "/report").header(HttpHeaders.AUTHORIZATION, bearer(reporter))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"SCAM\"}"))
                .andExpect(status().is2xxSuccessful());
        assertThat((String) lastMail(email(reporter), "REPORT_RECEIVED").get("body_text"))
                .contains("un message reçu dans la conversation à propos de");

        String reportId = jdbcTemplate.queryForObject("SELECT id::text FROM message_report", String.class);
        mockMvc.perform(post("/api/v1/admin/message-reports/" + reportId + "/hide").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNoContent());

        JsonNode statement = decisions(seller).get(0);
        assertThat(statement.get("restriction").asText()).isEqualTo("MESSAGE_HIDDEN");
        assertThat(statement.get("subjectId").asText()).isEqualTo(message);
        assertThat(statement.get("reasonLabel").asText()).isEqualTo("Arnaque ou demande de paiement suspecte");
        assertThat(statement.get("summary").asText()).contains("Votre message du ").contains("a été masqué");
        assertThat(statement.get("source").asText()).isEqualTo("USER_NOTICE");
        assertThat((String) lastMail(email(reporter), "REPORT_OUTCOME").get("body_text"))
                .contains("nous avons masqué ce message");
        assertThat(decisions(reporter)).isEmpty();
    }

    @Test
    @DisplayName("an account suspended and a dealer page hidden: the administrator's reason is the facts; lifting them marks them reversed")
    void accountAndDealerPage() throws Exception {
        String sellerId = seller.at("/user/id").asText();
        adminPost("/api/v1/admin/users/" + sellerId + "/dealer-page/hide", Map.of("reason", "Logo d’une autre marque."));
        adminPost("/api/v1/admin/users/" + sellerId + "/suspend", Map.of("reason", "Annonces frauduleuses répétées."));

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT restriction, facts, rule_text, reversed_at FROM statement_of_reasons ORDER BY decided_at");
        assertThat(rows).extracting(row -> row.get("restriction")).containsExactly("DEALER_PAGE_HIDDEN", "ACCOUNT_SUSPENDED");
        assertThat(rows.get(1).get("facts")).isEqualTo("Annonces frauduleuses répétées.");
        assertThat((String) rows.get(1).get("rule_text")).contains("article 5");
        assertThat((String) lastMail(email(seller), "STATEMENT_OF_REASONS").get("subject"))
                .isEqualTo("Votre compte AutoX est suspendu");

        adminPost("/api/v1/admin/users/" + sellerId + "/reactivate", Map.of());
        adminPost("/api/v1/admin/users/" + sellerId + "/dealer-page/show", Map.of());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM statement_of_reasons WHERE reversed_at IS NULL", Integer.class)).isZero();
    }

    @Test
    @DisplayName("a person reads only their own statements; others get 404")
    void ownOnly() throws Exception {
        decide(listing, "reject", Map.of("reasonCode", "DUPLICATE")).andExpect(status().isOk());
        String id = decisions(seller).get(0).get("id").asText();

        mockMvc.perform(get("/api/v1/me/decisions/" + id).header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.restriction").value("LISTING_REJECTED"));
        mockMvc.perform(get("/api/v1/me/decisions/" + id).header(HttpHeaders.AUTHORIZATION, bearer(reporter)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/me/decisions")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("exportable in the EU transparency database's format, without the title or the moderator's words")
    void transparencyExport() throws Exception {
        report(reporter, listing, "SCAM").andExpect(status().isNoContent());
        decide(listing, "remove", Map.of("reasonCode", "SUSPECTED_FRAUD", "sellerMessage", "Photos copiées."))
                .andExpect(status().isOk());
        String today = java.time.LocalDate.now(java.time.ZoneId.of("Europe/Paris")).toString();

        JsonNode export = json(mockMvc.perform(get("/api/v1/admin/decisions/transparency-export")
                        .param("from", today).param("to", today).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk()).andReturn());
        assertThat(export).hasSize(1);
        JsonNode row = export.get(0);
        assertThat(row.at("/decision_visibility/0").asText()).isEqualTo("DECISION_VISIBILITY_CONTENT_REMOVED");
        assertThat(row.get("decision_ground").asText()).isEqualTo("DECISION_GROUND_INCOMPATIBLE_CONTENT");
        assertThat(row.get("category").asText()).isEqualTo("STATEMENT_CATEGORY_SCAMS_AND_FRAUD");
        assertThat(row.get("source_type").asText()).isEqualTo("SOURCE_ARTICLE_16");
        assertThat(row.get("automated_decision").asText()).isEqualTo("AUTOMATED_DECISION_NOT_AUTOMATED");
        assertThat(row.get("application_date").asText()).isEqualTo(today);
        String title = jdbcTemplate.queryForObject("SELECT title FROM listing WHERE id = ?::uuid", String.class, listing);
        assertThat(row.toString()).doesNotContain(title).doesNotContain("Photos copiées");

        mockMvc.perform(get("/api/v1/admin/decisions/transparency-export").param("from", today).param("to", today)
                        .header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                .andExpect(status().isForbidden());
    }

    // ---- helpers ----------------------------------------------------------------------------

    private ResultActions decide(String listingId, String action, Map<String, String> body) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/listings/" + listingId + "/" + action)
                .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)));
    }

    private ResultActions report(JsonNode who, String listingId, String reason) throws Exception {
        return mockMvc.perform(post("/api/v1/listings/" + listingId + "/report").header(HttpHeaders.AUTHORIZATION, bearer(who))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + reason + "\",\"goodFaith\":true}"));
    }

    private void adminPost(String path, Map<String, String> body) throws Exception {
        mockMvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().is2xxSuccessful());
    }

    private JsonNode decisions(JsonNode who) throws Exception {
        return json(mockMvc.perform(get("/api/v1/me/decisions").header(HttpHeaders.AUTHORIZATION, bearer(who)))
                .andExpect(status().isOk()).andReturn());
    }

    private String email(JsonNode who) {
        return jdbcTemplate.queryForObject("SELECT email FROM app_user WHERE id = ?::uuid", String.class,
                who.at("/user/id").asText());
    }

    private Map<String, Object> lastMail(String recipient, String type) {
        return jdbcTemplate.queryForMap("""
                SELECT subject, body_text, body_html FROM outbox_email
                 WHERE recipient = ? AND email_type = ? ORDER BY created_at DESC LIMIT 1""", recipient, type);
    }

    private JsonNode admin() throws Exception {
        String email = uniqueEmail("sor-admin");
        createUser(email, UserRole.ADMIN, UserStatus.ACTIVE);
        return json(mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", "correct-horse-battery"))))
                .andExpect(status().isOk()).andReturn());
    }

    private String publishedListing(JsonNode owner) throws Exception {
        String id = json(mockMvc.perform(post("/api/v1/listings").header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ListingTestFixtures.freeTextListingPayload())))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        attachReadyPhoto(id);
        mockMvc.perform(post("/api/v1/listings/" + id + "/publish").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().is2xxSuccessful());
        return id;
    }
}
