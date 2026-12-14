package com.autox.moderation.queue;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** « Modération »: one queue for reviews, reports, flags and appeals. */
class ModerationQueueIntegrationTest extends AbstractIntegrationTest {

    private JsonNode seller;
    private JsonNode admin;
    private JsonNode moderator;

    @BeforeEach
    void setUp() throws Exception {
        cleaner.truncateTransactionalTables();
        seller = register(uniqueEmail("q-seller"), UserRole.PROFESSIONNEL);
        admin = login(uniqueEmail("q-admin"));
        moderator = login(uniqueEmail("q-moderator"));
    }

    @Test
    @DisplayName("one list: reviews, reports, flags, messages and appeals; by priority, then the oldest")
    void oneList() throws Exception {
        String pending = publishedListing(seller);
        String reported = publishedListing(seller);
        act(admin, "/api/v1/admin/listings/" + reported + "/approve").andExpect(status().isOk());
        JsonNode first = register(uniqueEmail("q-rep1"), UserRole.PARTICULIER);
        JsonNode second = register(uniqueEmail("q-rep2"), UserRole.PARTICULIER);
        report(first, reported, "SCAM").andExpect(status().isNoContent());
        report(second, reported, "MISLEADING").andExpect(status().isNoContent());
        String flagged = publishedListing(seller);
        score(pending, 0);
        score(reported, 0);
        score(flagged, 65);
        String message = reportedMessage(pending, first);
        String appeal = appeal();

        JsonNode page = queue("").andExpect(status().isOk()).andReturn().getResponse().getContentAsString().transform(this::read);
        List<String> order = new ArrayList<>();
        page.get("items").forEach(item -> order.add(item.get("kind").asText() + ":" + item.get("id").asText()));
        // flagged 65; reported 2 × 20 = 40; appeal 30; message 20; the pending one 0.
        assertThat(order).containsExactly("LISTING:" + flagged, "LISTING:" + reported, "APPEAL:" + appeal,
                "MESSAGE:" + message, "LISTING:" + pending);
        JsonNode top = page.get("items").get(0);
        assertThat(top.get("why").toString()).isEqualTo("[\"FLAGGED\",\"PENDING_REVIEW\"]");
        assertThat(top.get("riskScore").asInt()).isEqualTo(65);
        JsonNode two = page.get("items").get(1);
        assertThat(two.get("why").toString()).isEqualTo("[\"REPORTED\"]");
        assertThat(two.get("openReports").asInt()).isEqualTo(2);
        assertThat(two.get("reportReasons").toString()).isEqualTo("[\"MISLEADING\",\"SCAM\"]");
        assertThat(page.at("/items/3/excerpt").asText()).isEqualTo("Payez par coupon PCS.");
        assertThat(page.at("/items/3/why/0").asText()).isEqualTo("MESSAGE_REPORTED");
        assertThat(page.get("all").asInt()).isEqualTo(5);
        assertThat(page.at("/bySource/REVIEW").asInt()).isEqualTo(2); // the pending and the flagged one
        assertThat(page.at("/bySource/REPORTS").asInt()).isEqualTo(1);
        assertThat(page.at("/bySource/FLAGGED").asInt()).isEqualTo(1);
        assertThat(page.at("/bySource/MESSAGES").asInt()).isEqualTo(1);
        assertThat(page.at("/bySource/APPEALS").asInt()).isEqualTo(1);

        queue("?source=REPORTS").andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(reported));
        queue("?reason=SCAM").andExpect(jsonPath("$.totalElements").value(2)); // the listing and the message
        queue("?source=APPEALS").andExpect(jsonPath("$.items[0].kind").value("APPEAL"));
        queue("?role=PARTICULIER").andExpect(jsonPath("$.totalElements").value(0));
        queue("?size=2").andExpect(jsonPath("$.items.length()").value(2)).andExpect(jsonPath("$.hasNext").value(true));

        mockMvc.perform(get("/api/v1/admin/queue").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("a listing's detail: the reports with their authors' record, the seller's history")
    void listingDetail() throws Exception {
        String earlier = publishedListing(seller);
        JsonNode reporter = register(uniqueEmail("q-reporter"), UserRole.PARTICULIER);
        report(reporter, earlier, "SCAM").andExpect(status().isNoContent());
        String reportId = jdbcTemplate.queryForObject("SELECT id::text FROM listing_report", String.class);
        act(admin, "/api/v1/admin/listing-reports/" + reportId + "/remove").andExpect(status().isNoContent());
        String listing = publishedListing(seller);
        report(reporter, listing, "MISLEADING").andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/admin/queue/listings/" + listing).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.listing.listing.id").value(listing))
                .andExpect(jsonPath("$.reports.length()").value(1))
                .andExpect(jsonPath("$.reports[0].reason").value("MISLEADING"))
                .andExpect(jsonPath("$.reports[0].account").value(true))
                .andExpect(jsonPath("$.reports[0].record.total").value(2))
                .andExpect(jsonPath("$.reports[0].record.upheld").value(1))
                .andExpect(jsonPath("$.reports[0].record.dismissed").value(0))
                .andExpect(jsonPath("$.seller.role").value("PROFESSIONNEL"))
                .andExpect(jsonPath("$.seller.proVerification").exists())
                .andExpect(jsonPath("$.seller.listingsPublished").value(2))
                .andExpect(jsonPath("$.seller.listingsOnline").value(1))
                .andExpect(jsonPath("$.seller.removals[0].reason").value("SUSPECTED_FRAUD"))
                .andExpect(jsonPath("$.seller.removals[0].count").value(1))
                .andExpect(jsonPath("$.seller.reportsUpheld").value(1))
                .andExpect(jsonPath("$.seller.suspensions").value(0));
    }

    @Test
    @DisplayName("keep: accepted, its reports dismissed and each reporter told; then nothing is left to decide")
    void keep() throws Exception {
        String listing = publishedListing(seller);
        JsonNode reporter = register(uniqueEmail("q-keep"), UserRole.PARTICULIER);
        report(reporter, listing, "SCAM").andExpect(status().isNoContent());

        act(admin, "/api/v1/admin/queue/listings/" + listing + "/keep").andExpect(status().isNoContent());

        assertThat(jdbcTemplate.queryForObject("SELECT moderation_status FROM listing WHERE id = ?::uuid",
                String.class, listing)).isEqualTo("APPROVED");
        assertThat(jdbcTemplate.queryForList("SELECT action FROM moderation_action WHERE listing_id = ?::uuid",
                String.class, listing)).containsExactly("APPROVE");
        assertThat(jdbcTemplate.queryForObject("SELECT resolution FROM listing_report", String.class))
                .isEqualTo("DISMISSED");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM outbox_email o JOIN app_user u ON u.email = o.recipient
                 WHERE u.id = ?::uuid AND o.email_type = 'REPORT_OUTCOME'""", Integer.class,
                reporter.at("/user/id").asText())).isOne();
        queue("").andExpect(jsonPath("$.totalElements").value(0));

        act(admin, "/api/v1/admin/queue/listings/" + listing + "/keep").andExpect(status().isConflict());
    }

    @Test
    @DisplayName("a message's detail, and an appeal's; each gone once decided")
    void messageAndAppeal() throws Exception {
        String listing = publishedListing(seller);
        JsonNode buyer = register(uniqueEmail("q-buyer"), UserRole.PARTICULIER);
        String message = reportedMessage(listing, buyer);

        mockMvc.perform(get("/api/v1/admin/queue/messages/" + message).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message.messageId").value(message))
                .andExpect(jsonPath("$.reports[0].reason").value("SCAM"))
                .andExpect(jsonPath("$.reports[0].record.total").value(1))
                .andExpect(jsonPath("$.author.id").value(seller.at("/user/id").asText()));
        String reportId = jdbcTemplate.queryForObject("SELECT id::text FROM message_report", String.class);
        act(admin, "/api/v1/admin/message-reports/" + reportId + "/dismiss").andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/admin/queue/messages/" + message).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound());

        String appeal = appeal();
        mockMvc.perform(get("/api/v1/admin/queue/appeals/" + appeal).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(appeal))
                .andExpect(jsonPath("$.kind").value("DECISION"));
    }

    // ---- helpers ------------------------------------------------------------------------------

    private JsonNode read(String body) {
        try {
            return objectMapper.readTree(body);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private ResultActions queue(String query) throws Exception {
        return mockMvc.perform(get("/api/v1/admin/queue" + query).header(HttpHeaders.AUTHORIZATION, bearer(admin)));
    }

    private ResultActions act(JsonNode who, String path) throws Exception {
        return mockMvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, bearer(who)));
    }

    private void score(String listing, int score) {
        jdbcTemplate.update("DELETE FROM listing_risk WHERE listing_id = ?::uuid", listing);
        jdbcTemplate.update("""
                INSERT INTO listing_risk (listing_id, score, reasons, computed_at, version)
                VALUES (?::uuid, ?, '[]'::jsonb, now(), 1)""", listing, score);
    }

    /** A listing refused by the moderator, contested by its seller: an open appeal. */
    private String appeal() throws Exception {
        String refused = publishedListing(seller);
        score(refused, 0);
        mockMvc.perform(post("/api/v1/admin/listings/" + refused + "/reject").header(HttpHeaders.AUTHORIZATION, bearer(moderator))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reasonCode", "DUPLICATE"))))
                .andExpect(status().isOk());
        String statement = jdbcTemplate.queryForObject(
                "SELECT id::text FROM statement_of_reasons WHERE subject_id = ?::uuid", String.class, refused);
        mockMvc.perform(post("/api/v1/me/decisions/" + statement + "/appeal").header(HttpHeaders.AUTHORIZATION, bearer(seller))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("text", "Deux véhicules distincts."))))
                .andExpect(status().isOk());
        return jdbcTemplate.queryForObject("SELECT id::text FROM moderation_appeal WHERE decision IS NULL", String.class);
    }

    /** The seller's reply in a conversation about {@code listing}, reported by the buyer. */
    private String reportedMessage(String listing, JsonNode buyer) throws Exception {
        String conversation = json(mockMvc.perform(post("/api/v1/listings/" + listing + "/conversation")
                        .header(HttpHeaders.AUTHORIZATION, bearer(buyer))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"Bonjour, toujours disponible ?\"}"))
                .andExpect(status().isOk()).andReturn()).get("id").asText();
        mockMvc.perform(post("/api/v1/conversations/" + conversation + "/messages").header(HttpHeaders.AUTHORIZATION, bearer(seller))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"Payez par coupon PCS.\"}"))
                .andExpect(status().isOk());
        String message = jdbcTemplate.queryForObject("SELECT id::text FROM message WHERE body LIKE 'Payez%'", String.class);
        mockMvc.perform(post("/api/v1/messages/" + message + "/report").header(HttpHeaders.AUTHORIZATION, bearer(buyer))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"SCAM\"}"))
                .andExpect(status().is2xxSuccessful());
        return message;
    }

    private ResultActions report(JsonNode who, String listingId, String reason) throws Exception {
        return mockMvc.perform(post("/api/v1/listings/" + listingId + "/report").header(HttpHeaders.AUTHORIZATION, bearer(who))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("reason", reason, "goodFaith", true))));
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
