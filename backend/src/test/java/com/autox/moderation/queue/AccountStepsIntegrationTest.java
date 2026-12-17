package com.autox.moderation.queue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.admin.SuspensionEnds;
import com.autox.support.AbstractIntegrationTest;
import com.autox.support.ListingTestFixtures;
import com.autox.user.UserRole;
import com.autox.user.UserStatus;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * M6: the steps the queue suggests about accounts (DSA Art. 23, decision D11) and trusted flaggers
 * (Art. 22). Always suggested, always decided by a person, each with its statement of reasons.
 */
class AccountStepsIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SuspensionEnds suspensionEnds;

    private JsonNode seller;
    private JsonNode admin;
    private JsonNode moderator;
    private String sellerId;

    @BeforeEach
    void setUp() throws Exception {
        cleaner.truncateTransactionalTables();
        seller = register(uniqueEmail("m6-seller"), UserRole.PROFESSIONNEL);
        sellerId = seller.at("/user/id").asText();
        admin = login(uniqueEmail("m6-admin"));
        moderator = login(uniqueEmail("m6-moderator"));
    }

    @Test
    @DisplayName("the ladder: a warning after two fraud refusals, then 30 days, then for good; each decided by a person")
    void ladder() throws Exception {
        refuse("SUSPECTED_FRAUD");
        account().andExpect(jsonPath("$.suggestions.length()").value(0)); // one is not enough
        refuse("SUSPECTED_FRAUD");

        JsonNode row = queue("?source=ACCOUNTS").get("items").get(0);
        assertThat(row.get("kind").asText()).isEqualTo("ACCOUNT");
        assertThat(row.get("id").asText()).isEqualTo(sellerId);
        assertThat(row.get("suggestion").asText()).isEqualTo("WARN");
        assertThat(row.get("why").toString()).contains("REPEAT_OFFENDER");
        account().andExpect(jsonPath("$.suggestions[0].step").value("WARN"))
                .andExpect(jsonPath("$.countedRemovals.length()").value(2))
                .andExpect(jsonPath("$.countedRemovals[0].refused").value(true))
                .andExpect(jsonPath("$.countedRemovals[0].reason").value("SUSPECTED_FRAUD"));

        // Only the suggested step, and never on one's own account.
        step(admin, "apply", "SUSPEND_30_DAYS", null).andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/admin/queue/accounts/" + admin.at("/user/id").asText() + "/apply")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"step\":\"WARN\"}"))
                .andExpect(status().is4xxClientError());

        step(admin, "apply", "WARN", "Merci de vérifier vos annonces avant publication.").andExpect(status().isNoContent());
        Map<String, Object> warning = statement("ACCOUNT_WARNED");
        assertThat((String) warning.get("facts")).startsWith("Annonces refusées ou retirées ces douze derniers mois :")
                .contains("refusée le").contains("(Suspicion de fraude)")
                .endsWith("Merci de vérifier vos annonces avant publication.");
        assertThat(warning.get("source")).isEqualTo("AUTOMATED_DETECTION");
        assertThat(warning.get("ends_at")).isNull();
        assertThat(emails("Avertissement concernant votre compte AutoX")).isOne();
        assertThat(accountStatus(sellerId)).isEqualTo("PENDING_VERIFICATION");
        step(admin, "apply", "WARN", null).andExpect(status().isConflict()); // done already
        assertThat(queue("?source=ACCOUNTS").get("totalElements").asInt()).isZero();

        // One more, for any reason: thirty days.
        refuse("DUPLICATE");
        account().andExpect(jsonPath("$.suggestions[0].step").value("SUSPEND_30_DAYS"))
                .andExpect(jsonPath("$.countedRemovals.length()").value(1))
                .andExpect(jsonPath("$.steps[0].restriction").value("ACCOUNT_WARNED"));
        step(admin, "apply", "SUSPEND_30_DAYS", null).andExpect(status().isNoContent());
        assertThat(accountStatus(sellerId)).isEqualTo("SUSPENDED");
        Map<String, Object> suspension = statement("ACCOUNT_SUSPENDED");
        Instant endsAt = ((java.sql.Timestamp) suspension.get("ends_at")).toInstant();
        assertThat(Duration.between(((java.sql.Timestamp) suspension.get("decided_at")).toInstant(), endsAt))
                .isEqualTo(Duration.ofDays(30));
        assertThat((String) suspension.get("summary_text")).contains("30 jours");
        mockMvc.perform(get("/api/v1/admin/users/" + sellerId).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.suspendedUntil").isNotEmpty());

        // The thirty days end on their own, under the name of the one who decided them.
        assertThat(suspensionEnds.endDue(endsAt.minusSeconds(60))).isZero();
        assertThat(suspensionEnds.endDue(endsAt.plusSeconds(60))).isOne();
        assertThat(accountStatus(sellerId)).isEqualTo("PENDING_VERIFICATION");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM admin_user_action WHERE target_user_id = ?::uuid AND action = 'REACTIVATE'""",
                Integer.class, sellerId)).isOne();
        assertThat(statement("ACCOUNT_SUSPENDED").get("reversed_at")).isNull();

        // Another one after it: the definitive suspension is suggested.
        refuse("DUPLICATE");
        account().andExpect(jsonPath("$.suggestions[0].step").value("SUSPEND_PERMANENTLY"));
        step(admin, "apply", "SUSPEND_PERMANENTLY", null).andExpect(status().isNoContent());
        assertThat(accountStatus(sellerId)).isEqualTo("SUSPENDED");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM statement_of_reasons WHERE user_id = ?::uuid AND restriction = 'ACCOUNT_SUSPENDED'
                   AND ends_at IS NULL AND summary_text LIKE '%définitivement%'""", Integer.class, sellerId)).isOne();
        assertThat(suspensionEnds.endDue(Instant.now().plus(Duration.ofDays(3650)))).isZero();
    }

    @Test
    @DisplayName("« Ne rien faire »: the suggestion goes, and comes back when something new happens")
    void dismiss() throws Exception {
        refuse("DUPLICATE");
        refuse("DUPLICATE");
        refuse("DUPLICATE");
        account().andExpect(jsonPath("$.suggestions[0].step").value("WARN"));

        step(admin, "dismiss", "WARN", "Doublons de bonne foi.").andExpect(status().isNoContent());
        account().andExpect(jsonPath("$.suggestions.length()").value(0));
        step(admin, "dismiss", "WARN", null).andExpect(status().isConflict());
        assertThat(jdbcTemplate.queryForObject("SELECT note FROM account_suggestion_dismissal", String.class))
                .isEqualTo("Doublons de bonne foi.");
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM statement_of_reasons WHERE user_id = ?::uuid"
                + " AND restriction = 'ACCOUNT_WARNED'", Integer.class, sellerId)).isZero();

        refuse("DUPLICATE");
        account().andExpect(jsonPath("$.suggestions[0].step").value("WARN"))
                .andExpect(jsonPath("$.countedRemovals.length()").value(4));
    }

    @Test
    @DisplayName("a reversed refusal does not count, and a warning contested and reversed is withdrawn")
    void reversals() throws Exception {
        refuse("SUSPECTED_FRAUD");
        refuse("SUSPECTED_FRAUD");
        step(admin, "apply", "WARN", null).andExpect(status().isNoContent());
        String warning = jdbcTemplate.queryForObject("SELECT id::text FROM statement_of_reasons WHERE restriction"
                + " = 'ACCOUNT_WARNED'", String.class);

        mockMvc.perform(post("/api/v1/me/decisions/" + warning + "/appeal").header(HttpHeaders.AUTHORIZATION, bearer(seller))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("text", "Ces annonces étaient légitimes."))))
                .andExpect(status().isOk());
        String appeal = jdbcTemplate.queryForObject("SELECT id::text FROM moderation_appeal", String.class);
        // The one who decided cannot decide the appeal.
        decideAppeal(admin, appeal, "REVERSE").andExpect(status().isConflict());
        decideAppeal(moderator, appeal, "REVERSE").andExpect(status().isNoContent());

        assertThat(statement("ACCOUNT_WARNED").get("reversed_at")).isNotNull();
        assertThat(accountStatus(sellerId)).isEqualTo("PENDING_VERIFICATION");
        // The warning no longer stands: the ladder starts again from the two refusals.
        account().andExpect(jsonPath("$.suggestions[0].step").value("WARN"))
                .andExpect(jsonPath("$.steps[0].reversedAt").isNotEmpty());
    }

    @Test
    @DisplayName("reporter misuse: ten reports decided, under one in ten upheld; a warning, then 90 days at the bottom")
    void reporterMisuse() throws Exception {
        JsonNode reporter = register(uniqueEmail("m6-reporter"), UserRole.PARTICULIER);
        String reporterId = reporter.at("/user/id").asText();
        for (int i = 0; i < 9; i++) {
            decidedReport(reporterId, publishedListing(seller), "DISMISSED");
        }
        assertThat(queue("?source=ACCOUNTS").get("totalElements").asInt()).isZero(); // nine are not enough
        decidedReport(reporterId, publishedListing(seller), "DISMISSED");

        JsonNode row = queue("?source=ACCOUNTS").get("items").get(0);
        assertThat(row.get("id").asText()).isEqualTo(reporterId);
        assertThat(row.get("suggestion").asText()).isEqualTo("WARN_REPORTER");
        assertThat(row.get("why").toString()).contains("REPORTER_MISUSE");
        mockMvc.perform(get("/api/v1/admin/queue/accounts/" + reporterId).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.reportsDecided.decided").value(10))
                .andExpect(jsonPath("$.reportsDecided.upheld").value(0));

        stepOn(reporterId, "apply", "WARN_REPORTER").andExpect(status().isNoContent());
        assertThat((String) statement("REPORTER_WARNED").get("facts"))
                .isEqualTo("Sur vos 10 signalements examinés ces quatre-vingt-dix derniers jours, aucun n’a été retenu.");
        assertThat(accountStatus(reporterId)).isEqualTo("PENDING_VERIFICATION"); // not a ban
        assertThat(queue("?source=ACCOUNTS").get("totalElements").asInt()).isZero();

        // A report filed before the warning and dismissed after it does not count against them.
        decidedReport(reporterId, publishedListing(seller), "DISMISSED");
        assertThat(queue("?source=ACCOUNTS").get("totalElements").asInt()).isZero();
        // One filed after it, and dismissed: their reports go to the bottom for 90 days.
        jdbcTemplate.update("""
                INSERT INTO listing_report (id, listing_id, reporter_id, reason, created_at, resolution, resolved_at,
                                            good_faith)
                VALUES (?, ?::uuid, ?::uuid, 'SCAM', now(), 'DISMISSED', now(), true)""",
                UUID.randomUUID(), publishedListing(seller), reporterId);
        stepOn(reporterId, "apply", "DEPRIORITISE_REPORTS").andExpect(status().isNoContent());
        Map<String, Object> deprioritised = statement("REPORTS_DEPRIORITISED");
        assertThat(Duration.between(((java.sql.Timestamp) deprioritised.get("decided_at")).toInstant(),
                ((java.sql.Timestamp) deprioritised.get("ends_at")).toInstant())).isEqualTo(Duration.ofDays(90));
        assertThat(emails("Vos signalements seront examinés après les autres")).isOne();

        // Their next report still reaches the queue, below everything else.
        String pending = publishedListing(seller);
        String reported = publishedListing(seller);
        approve(reported);
        report(reporter, reported).andExpect(status().isNoContent());
        JsonNode items = queue("?size=50").get("items");
        java.util.List<String> ids = new java.util.ArrayList<>();
        items.forEach(item -> ids.add(item.get("id").asText()));
        // After every listing awaiting review, the newest of them included.
        assertThat(ids.indexOf(pending)).isBetween(0, ids.size() - 2);
        JsonNode last = items.get(items.size() - 1);
        assertThat(last.get("id").asText()).isEqualTo(reported);
        assertThat(last.get("why").toString()).contains("LOW_PRIORITY");
        mockMvc.perform(get("/api/v1/admin/queue/listings/" + reported).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.reports[0].deprioritisedUntil").isNotEmpty());
    }

    @Test
    @DisplayName("trusted flaggers: set by an administrator; their notices go to the top, with a badge")
    void trustedFlagger() throws Exception {
        JsonNode flagger = register(uniqueEmail("m6-flagger"), UserRole.PARTICULIER);
        String flaggerId = flagger.at("/user/id").asText();
        trusted(flaggerId, true).andExpect(status().isOk());
        trusted(flaggerId, true).andExpect(status().isConflict());
        mockMvc.perform(get("/api/v1/admin/users/" + flaggerId).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.trustedFlagger").value(true));
        assertThat(jdbcTemplate.queryForObject("SELECT action FROM admin_user_action WHERE target_user_id = ?::uuid",
                String.class, flaggerId)).isEqualTo("GRANT_TRUSTED_FLAGGER");

        String flagged = publishedListing(seller);
        score(flagged, 90);
        String reported = publishedListing(seller);
        approve(reported);
        report(flagger, reported).andExpect(status().isNoContent());

        JsonNode top = queue("").get("items").get(0);
        assertThat(top.get("id").asText()).isEqualTo(reported);
        assertThat(top.get("why").toString()).contains("TRUSTED_FLAGGER");
        mockMvc.perform(get("/api/v1/admin/queue/listings/" + reported).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.reports[0].trustedFlagger").value(true));

        // The badge is the notice's: revoking keeps the reports already filed as they were.
        trusted(flaggerId, false).andExpect(status().isOk());
        assertThat(jdbcTemplate.queryForObject("SELECT trusted_flagger FROM listing_report", Boolean.class)).isTrue();
        trusted(flaggerId, false).andExpect(status().isConflict());
    }

    // ---- helpers ------------------------------------------------------------------------------

    /** A listing of the seller's, published and refused for {@code reason}. */
    private void refuse(String reason) throws Exception {
        String listing = publishedListing(seller);
        mockMvc.perform(post("/api/v1/admin/listings/" + listing + "/reject").header(HttpHeaders.AUTHORIZATION, bearer(moderator))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reasonCode", reason))))
                .andExpect(status().isOk());
    }

    private void approve(String listing) throws Exception {
        mockMvc.perform(post("/api/v1/admin/listings/" + listing + "/approve").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk());
    }

    private ResultActions account() throws Exception {
        return mockMvc.perform(get("/api/v1/admin/queue/accounts/" + sellerId).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk());
    }

    private ResultActions step(JsonNode who, String action, String step, String message) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("step", step);
        body.put("message", message);
        return mockMvc.perform(post("/api/v1/admin/queue/accounts/" + sellerId + "/" + action)
                .header(HttpHeaders.AUTHORIZATION, bearer(who)).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private ResultActions stepOn(String userId, String action, String step) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/queue/accounts/" + userId + "/" + action)
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("step", step))));
    }

    private ResultActions trusted(String userId, boolean value) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/users/" + userId + "/trusted-flagger")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("trustedFlagger", value))));
    }

    private ResultActions decideAppeal(JsonNode who, String appeal, String decision) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/appeals/" + appeal + "/decision").header(HttpHeaders.AUTHORIZATION, bearer(who))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("decision", decision, "reasons", "Annonces vérifiées."))));
    }

    private JsonNode queue(String query) throws Exception {
        return json(mockMvc.perform(get("/api/v1/admin/queue" + query).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk()).andReturn());
    }

    /** A report already decided, filed a day ago: only its outcome matters here. */
    private void decidedReport(String reporterId, String listing, String resolution) {
        jdbcTemplate.update("""
                INSERT INTO listing_report (id, listing_id, reporter_id, reason, created_at, resolution, resolved_at,
                                            good_faith)
                VALUES (?, ?::uuid, ?::uuid, 'SCAM', now() - interval '1 day', ?, now(), true)""",
                UUID.randomUUID(), listing, reporterId, resolution);
    }

    private ResultActions report(JsonNode who, String listingId) throws Exception {
        return mockMvc.perform(post("/api/v1/listings/" + listingId + "/report").header(HttpHeaders.AUTHORIZATION, bearer(who))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("reason", "SCAM", "goodFaith", true))));
    }

    private void score(String listing, int score) {
        jdbcTemplate.update("DELETE FROM listing_risk WHERE listing_id = ?::uuid", listing);
        jdbcTemplate.update("""
                INSERT INTO listing_risk (listing_id, score, reasons, computed_at, version)
                VALUES (?::uuid, ?, '[]'::jsonb, now(), 1)""", listing, score);
    }

    /** The latest statement of this kind. */
    private Map<String, Object> statement(String restriction) {
        return jdbcTemplate.queryForMap("""
                SELECT * FROM statement_of_reasons WHERE restriction = ? ORDER BY decided_at DESC LIMIT 1""", restriction);
    }

    private String accountStatus(String userId) {
        return jdbcTemplate.queryForObject("SELECT status FROM app_user WHERE id = ?::uuid", String.class, userId);
    }

    private int emails(String subject) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_email WHERE subject = ?", Integer.class, subject);
    }

    private JsonNode login(String email) throws Exception {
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
