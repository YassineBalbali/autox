package com.autox.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.privacy.DataRetentionSweeper;
import com.autox.support.AbstractIntegrationTest;
import com.autox.support.ListingTestFixtures;
import com.autox.user.UserRole;
import com.autox.user.UserStatus;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** M2: notices from anyone, the extended reasons, and appeals decided by another moderator. */
class NoticesAndAppealsIntegrationTest extends AbstractIntegrationTest {

    private static final Pattern TOKEN = Pattern.compile("jeton=([A-Za-z0-9_-]+)");

    @Autowired DataRetentionSweeper retention;

    private JsonNode seller;
    private JsonNode moderator;
    private String listing;

    @BeforeEach
    void setUp() throws Exception {
        seller = register(uniqueEmail("m2-seller"), UserRole.PROFESSIONNEL);
        moderator = admin("m2-admin");
        listing = publishedListing(seller);
    }

    @Nested
    @DisplayName("a notice from someone not signed in")
    class Notices {

        @Test
        @DisplayName("waits for its address to be confirmed, then reaches the queue with the name and address, and its author is acknowledged")
        void confirmed() throws Exception {
            notice(Map.of("name", "Claire Petit", "email", "Claire.Petit@Exemple.fr", "reason", "STOLEN_VEHICLE",
                    "note", "Ma voiture, volée en mars : même rayure sur l’aile.", "goodFaith", true))
                    .andExpect(status().isAccepted());
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM listing_report", Integer.class)).isZero();
            Map<String, Object> mail = lastMail("claire.petit@exemple.fr", "NOTICE_CONFIRMATION");
            assertThat((String) mail.get("subject")).isEqualTo("Confirmez votre signalement");
            String token = token(mail);

            JsonNode confirmed = json(confirm(token).andExpect(status().isOk()).andReturn());
            assertThat(confirmed.get("listingId").asText()).isEqualTo(listing);
            Map<String, Object> row = jdbcTemplate.queryForMap(
                    "SELECT reporter_id, reporter_name, reporter_email, reason, good_faith FROM listing_report");
            assertThat(row.get("reporter_id")).isNull();
            assertThat(row).containsEntry("reporter_name", "Claire Petit")
                    .containsEntry("reporter_email", "claire.petit@exemple.fr")
                    .containsEntry("reason", "STOLEN_VEHICLE").containsEntry("good_faith", true);
            assertThat((String) lastMail("claire.petit@exemple.fr", "REPORT_RECEIVED").get("body_text"))
                    .contains("(motif : Véhicule volé)");
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM pending_notice", Integer.class)).isZero();

            confirm(token).andExpect(status().isNotFound());
            mockMvc.perform(get("/api/v1/admin/listing-reports").header(HttpHeaders.AUTHORIZATION, bearer(moderator)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].notifierName").value("Claire Petit"))
                    .andExpect(jsonPath("$.items[0].notifierEmail").value("claire.petit@exemple.fr"))
                    .andExpect(jsonPath("$.items[0].goodFaith").value(true))
                    .andExpect(jsonPath("$.items[0].reporter").doesNotExist());
        }

        @Test
        @DisplayName("needs a name, an address, the good-faith statement, and an explanation for illegal content")
        void validated() throws Exception {
            Map<String, Object> good = Map.of("name", "Luc", "email", "luc@exemple.fr", "reason", "ILLEGAL_CONTENT",
                    "note", "Plaques d’un autre véhicule.", "goodFaith", true);
            notice(with(good, "goodFaith", false)).andExpect(status().isBadRequest());
            notice(with(good, "email", "pas-une-adresse")).andExpect(status().isBadRequest());
            notice(with(good, "name", " ")).andExpect(status().isBadRequest());
            notice(with(good, "note", " ")).andExpect(status().isBadRequest());
            notice(good).andExpect(status().isAccepted());
            notice(with(good, "reason", "COUNTERFEIT")).andExpect(status().isAccepted());
            mockMvc.perform(post("/api/v1/listings/" + java.util.UUID.randomUUID() + "/notice")
                            .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(good)))
                    .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("signed in, the same rules: the good-faith statement, and an explanation for illegal content")
        void signedIn() throws Exception {
            JsonNode visitor = register(uniqueEmail("m2-visitor"), UserRole.PARTICULIER);
            report(visitor, Map.of("reason", "ILLEGAL_CONTENT", "goodFaith", true)).andExpect(status().isBadRequest());
            report(visitor, Map.of("reason", "SCAM")).andExpect(status().isBadRequest());
            report(visitor, Map.of("reason", "COUNTERFEIT", "goodFaith", true)).andExpect(status().isNoContent());
            assertThat(jdbcTemplate.queryForObject("SELECT good_faith FROM listing_report", Boolean.class)).isTrue();
        }
    }

    @Nested
    @DisplayName("a seller's appeal")
    class SellerAppeals {

        @Test
        @DisplayName("is decided by another moderator; reversed, the listing is back and the seller is told why")
        void reversedByAnother() throws Exception {
            decide(moderator, listing, "reject", Map.of("reasonCode", "DUPLICATE")).andExpect(status().isOk());
            String statement = decisions(seller).get(0).get("id").asText();

            contest(seller, statement, "Ce n’est pas un doublon : deux véhicules identiques, deux VIN.")
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
            contest(seller, statement, "Encore.").andExpect(status().isConflict());
            assertThat(decisions(seller).get(0).at("/appeal/status").asText()).isEqualTo("PENDING");

            JsonNode open = appeals(moderator);
            assertThat(open.get("totalElements").asInt()).isEqualTo(1);
            JsonNode item = open.at("/items/0");
            assertThat(item.get("kind").asText()).isEqualTo("DECISION");
            assertThat(item.get("decidedByYou").asBoolean()).isTrue();
            assertThat(item.get("reason").asText()).isEqualTo("Annonce en double");
            String appeal = item.get("id").asText();

            JsonNode other = admin("m2-other");
            assertThat(appeals(other).at("/items/0/anotherModeratorMustDecide").asBoolean()).isFalse();
            decideAppeal(moderator, appeal, "REVERSE", "Je me suis trompé.").andExpect(status().isConflict());
            decideAppeal(other, appeal, "REVERSE", "Deux véhicules distincts : les VIN diffèrent.")
                    .andExpect(status().isNoContent());
            decideAppeal(other, appeal, "UPHOLD", "Non.").andExpect(status().isConflict());

            assertThat(jdbcTemplate.queryForObject("SELECT status FROM listing WHERE id = ?::uuid", String.class, listing))
                    .isEqualTo("ACTIVE");
            JsonNode mine = decisions(seller).get(0);
            assertThat(mine.get("reversedAt").asText()).isNotBlank();
            assertThat(mine.at("/appeal/status").asText()).isEqualTo("REVERSED");
            assertThat(mine.at("/appeal/reasons").asText()).isEqualTo("Deux véhicules distincts : les VIN diffèrent.");
            Map<String, Object> mail = lastMail(email(seller), "APPEAL_DECIDED");
            assertThat((String) mail.get("subject")).isEqualTo("Votre contestation : notre décision");
            assertThat((String) mail.get("body_text")).contains("nous annulons cette décision")
                    .contains("Deux véhicules distincts").contains("article 21");
            assertThat(jdbcTemplate.queryForObject("SELECT same_moderator FROM moderation_appeal", Boolean.class)).isFalse();
        }

        @Test
        @DisplayName("with a single moderator, they decide it themselves, and that is recorded; upheld, the listing stays down")
        void upheldBySoleModerator() throws Exception {
            decide(moderator, listing, "remove", Map.of("reasonCode", "SUSPECTED_FRAUD")).andExpect(status().isOk());
            String statement = decisions(seller).get(0).get("id").asText();
            contest(seller, statement, "Je n’ai rien fait de mal.").andExpect(status().isOk());
            String appeal = appeals(moderator).at("/items/0/id").asText();

            decideAppeal(moderator, appeal, "UPHOLD", "Le paiement demandé par mandat est contraire à l’article 4.")
                    .andExpect(status().isNoContent());

            assertThat(jdbcTemplate.queryForObject("SELECT status FROM listing WHERE id = ?::uuid", String.class, listing))
                    .isEqualTo("REMOVED");
            assertThat(jdbcTemplate.queryForObject("SELECT same_moderator FROM moderation_appeal", Boolean.class)).isTrue();
            assertThat(decisions(seller).get(0).at("/appeal/status").asText()).isEqualTo("UPHELD");
            assertThat((String) lastMail(email(seller), "APPEAL_DECIDED").get("body_text"))
                    .contains("nous maintenons cette décision");
        }

        @Test
        @DisplayName("not after six months, not once undone, not someone else's")
        void refused() throws Exception {
            decide(moderator, listing, "reject", Map.of("reasonCode", "DUPLICATE")).andExpect(status().isOk());
            String statement = decisions(seller).get(0).get("id").asText();
            JsonNode stranger = register(uniqueEmail("m2-stranger"), UserRole.PARTICULIER);
            contest(stranger, statement, "Pas le mien.").andExpect(status().isNotFound());
            contest(seller, statement, " ").andExpect(status().isBadRequest());

            jdbcTemplate.update("UPDATE statement_of_reasons SET decided_at = now() - interval '7 months'");
            contest(seller, statement, "Trop tard ?").andExpect(status().isConflict());

            jdbcTemplate.update("UPDATE statement_of_reasons SET decided_at = now(), reversed_at = now()");
            contest(seller, statement, "Déjà annulée.").andExpect(status().isConflict());
        }

        @Test
        @DisplayName("against a suspension: reversed, the account is reactivated")
        void suspension() throws Exception {
            String sellerId = seller.at("/user/id").asText();
            mockMvc.perform(post("/api/v1/admin/users/" + sellerId + "/suspend").header(HttpHeaders.AUTHORIZATION, bearer(moderator))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Annonces frauduleuses.\"}"))
                    .andExpect(status().isOk());
            // A suspended account cannot sign in: the appeal is written as it would be from the account.
            String statement = jdbcTemplate.queryForObject("SELECT id::text FROM statement_of_reasons", String.class);
            jdbcTemplate.update("UPDATE app_user SET status = 'ACTIVE' WHERE id = ?::uuid", sellerId);
            contest(seller, statement, "Mes annonces sont réelles.").andExpect(status().isOk());
            jdbcTemplate.update("UPDATE app_user SET status = 'SUSPENDED' WHERE id = ?::uuid", sellerId);
            String appeal = appeals(moderator).at("/items/0/id").asText();

            JsonNode other = admin("m2-other");
            decideAppeal(other, appeal, "REVERSE", "Justificatifs reçus.").andExpect(status().isNoContent());
            assertThat(jdbcTemplate.queryForObject("SELECT status FROM app_user WHERE id = ?::uuid", String.class, sellerId))
                    .isNotEqualTo("SUSPENDED");
        }
    }

    @Test
    @DisplayName("a dismissed notice: its author contests it from the e-mail's link, without an account; reversed, the report is back in the queue")
    void reporterAppeal() throws Exception {
        notice(Map.of("name", "Claire Petit", "email", "claire@exemple.fr", "reason", "SCAM",
                "note", "Demande un acompte.", "goodFaith", true)).andExpect(status().isAccepted());
        confirm(token(lastMail("claire@exemple.fr", "NOTICE_CONFIRMATION"))).andExpect(status().isOk());
        String reportId = jdbcTemplate.queryForObject("SELECT id::text FROM listing_report", String.class);
        mockMvc.perform(post("/api/v1/admin/listing-reports/" + reportId + "/dismiss")
                        .header(HttpHeaders.AUTHORIZATION, bearer(moderator)))
                .andExpect(status().isNoContent());

        Map<String, Object> outcome = lastMail("claire@exemple.fr", "REPORT_OUTCOME");
        assertThat((String) outcome.get("body_text")).contains("Contester cette décision").contains("jusqu’au");
        String token = token(outcome);
        assertThat(jdbcTemplate.queryForObject("SELECT appeal_token_hash FROM listing_report", String.class))
                .isNotBlank().doesNotContain(token);

        mockMvc.perform(post("/api/v1/report-appeals/lookup").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.what").value(org.hamcrest.Matchers.startsWith("l’annonce « ")))
                .andExpect(jsonPath("$.contestableUntil").isNotEmpty())
                .andExpect(jsonPath("$.appeal").doesNotExist());
        contestReport(token, "L’annonce demande toujours un acompte.").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
        contestReport(token, "Encore.").andExpect(status().isConflict());
        contestReport("inconnu", "Rien.").andExpect(status().isNotFound());

        JsonNode item = appeals(moderator).at("/items/0");
        assertThat(item.get("kind").asText()).isEqualTo("LISTING_REPORT");
        assertThat(item.get("appellantName").asText()).isEqualTo("Claire Petit");
        assertThat(item.get("reason").asText()).isEqualTo("Arnaque");
        JsonNode other = admin("m2-other");
        decideAppeal(other, item.get("id").asText(), "REVERSE", "L’acompte est contraire à l’article 4.")
                .andExpect(status().isNoContent());

        assertThat(jdbcTemplate.queryForObject("SELECT resolution FROM listing_report", String.class)).isNull();
        assertThat((String) lastMail("claire@exemple.fr", "APPEAL_DECIDED").get("body_text"))
                .contains("votre signalement est de nouveau examiné");
    }

    @Test
    @DisplayName("retention: unconfirmed notices when their link expires; notices and appeals a year after they were decided")
    void retention() throws Exception {
        notice(Map.of("name", "A", "email", "a@exemple.fr", "reason", "SCAM", "goodFaith", true))
                .andExpect(status().isAccepted());
        notice(Map.of("name", "B", "email", "b@exemple.fr", "reason", "SCAM", "goodFaith", true))
                .andExpect(status().isAccepted());
        confirm(token(lastMail("b@exemple.fr", "NOTICE_CONFIRMATION"))).andExpect(status().isOk());
        decide(moderator, listing, "remove", Map.of("reasonCode", "SUSPECTED_FRAUD")).andExpect(status().isOk());
        contest(seller, decisions(seller).get(0).get("id").asText(), "Non.").andExpect(status().isOk());
        decideAppeal(moderator, appeals(moderator).at("/items/0/id").asText(), "UPHOLD", "Maintenue.")
                .andExpect(status().isNoContent());

        jdbcTemplate.update("UPDATE pending_notice SET expires_at = now() - interval '1 minute'");
        jdbcTemplate.update("UPDATE listing_report SET resolved_at = now() - interval '366 days'");
        jdbcTemplate.update("UPDATE moderation_appeal SET decided_at = now() - interval '366 days'");
        DataRetentionSweeper.Swept swept = retention.apply(Instant.now());

        assertThat(swept.pendingNotices()).isEqualTo(1);
        assertThat(swept.notices()).isEqualTo(1);
        assertThat(swept.appeals()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM moderation_appeal", Integer.class)).isZero();
    }

    // ---- helpers ----------------------------------------------------------------------------

    private ResultActions notice(Map<String, ?> body) throws Exception {
        return mockMvc.perform(post("/api/v1/listings/" + listing + "/notice").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private ResultActions confirm(String token) throws Exception {
        return mockMvc.perform(post("/api/v1/notices/confirm").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\"}"));
    }

    private ResultActions report(JsonNode who, Map<String, ?> body) throws Exception {
        return mockMvc.perform(post("/api/v1/listings/" + listing + "/report").header(HttpHeaders.AUTHORIZATION, bearer(who))
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)));
    }

    private ResultActions contest(JsonNode who, String statement, String text) throws Exception {
        return mockMvc.perform(post("/api/v1/me/decisions/" + statement + "/appeal").header(HttpHeaders.AUTHORIZATION, bearer(who))
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(Map.of("text", text))));
    }

    private ResultActions contestReport(String token, String text) throws Exception {
        return mockMvc.perform(post("/api/v1/report-appeals").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("token", token, "text", text))));
    }

    private JsonNode appeals(JsonNode admin) throws Exception {
        return json(mockMvc.perform(get("/api/v1/admin/appeals").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk()).andReturn());
    }

    private ResultActions decideAppeal(JsonNode admin, String appeal, String decision, String reasons) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/appeals/" + appeal + "/decision").header(HttpHeaders.AUTHORIZATION, bearer(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("decision", decision, "reasons", reasons))));
    }

    private ResultActions decide(JsonNode admin, String listingId, String action, Map<String, String> body) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/listings/" + listingId + "/" + action)
                .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)));
    }

    private JsonNode decisions(JsonNode who) throws Exception {
        return json(mockMvc.perform(get("/api/v1/me/decisions").header(HttpHeaders.AUTHORIZATION, bearer(who)))
                .andExpect(status().isOk()).andReturn());
    }

    private static Map<String, Object> with(Map<String, Object> body, String key, Object value) {
        Map<String, Object> copy = new HashMap<>(body);
        copy.put(key, value);
        return copy;
    }

    private static String token(Map<String, Object> mail) {
        Matcher matcher = TOKEN.matcher((String) mail.get("body_text"));
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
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

    private JsonNode admin(String prefix) throws Exception {
        String email = uniqueEmail(prefix);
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
