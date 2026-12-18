package com.autox.moderation.risk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.support.AbstractIntegrationTest;
import com.autox.support.ListingTestFixtures;
import com.autox.user.UserRole;
import com.autox.user.UserStatus;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

/**
 * M5: a photo another seller published first (S2), a phone or e-mail another account holds (S6),
 * and holding before publication when the case is strong (D2, D3), through the API a seller and a
 * moderator use.
 */
class DetectionM5IntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN_LISTINGS = "/api/v1/admin/listings";
    /** Two S3 rules and « uniquement par WhatsApp »: 20 + 20 + 25. */
    private static final String HOLDS = "Je suis actuellement à l'étranger. Paiement par mandat cash. "
            + "Me contacter uniquement par WhatsApp.";
    private static final long PHOTO = 0x5A3C_96E1_0FF0_7B2DL;

    @Autowired ListingTestFixtures fixtures;
    @Autowired ListingRiskScorer scorer;
    @Autowired PhotoFingerprints photos;
    @Autowired ContactFingerprints contacts;
    @Autowired HeldListings held;
    @Autowired DetectionBackfill backfill;

    @Nested
    @DisplayName("S2, a copied photo")
    class CopiedPhoto {

        @Test
        @DisplayName("a photo another seller published first, a few bits apart; never the earlier one, never one's own")
        void copied() throws Exception {
            JsonNode first = register(uniqueEmail("s2-first"), UserRole.PROFESSIONNEL);
            String original = publish(first, text("Golf 7", "Bon état."), PHOTO, Instant.now().minus(Duration.ofDays(3)));
            String own = publish(first, text("Golf 7", "Bon état."), PHOTO, Instant.now().minus(Duration.ofDays(2)));
            assertThat(assess(own).has(RiskSignal.PHOTO_REUSED)).as("a dealer reusing their own photo").isFalse();
            JsonNode copier = register(uniqueEmail("s2-copier"), UserRole.PROFESSIONNEL);
            String copy = publish(copier, text("Golf 7", "Bon état."), PHOTO ^ 0b1011, Instant.now());

            ListingRiskScorer.Reason reason = reason(copy, RiskSignal.PHOTO_REUSED);
            assertThat(reason.weight()).isEqualTo(35);
            assertThat(reason.params()).containsEntry("distance", 3).containsEntry("theirListingId", original)
                    .containsEntry("theirListingGone", false);
            assertThat(assess(copy).flagged()).isTrue();
            assertThat(assess(original).has(RiskSignal.PHOTO_REUSED)).as("the earlier photo is the original").isFalse();

            String other = publish(copier, text("Golf 7", "Bon état."), ~PHOTO, Instant.now());
            assertThat(assess(other).has(RiskSignal.PHOTO_REUSED)).isFalse();

            // The moderator sees both photos' listing and how close they are.
            JsonNode evidence = adminReason(copy, "S2");
            assertThat(evidence.get("photo").get("theirListingId").asText()).isEqualTo(original);
            assertThat(evidence.get("photo").get("theirTitle").asText()).isEqualTo("Golf 7");
            assertThat(evidence.get("photo").get("distance").asInt()).isEqualTo(3);
            assertThat(evidence.get("text").asText())
                    .isEqualTo("Une photo est celle de 2 annonces d’autres vendeurs, image à 3 bits près sur 64");
        }

        @Test
        @DisplayName("a listing gone counts for 90 days, then its photo is forgotten")
        void gone() throws Exception {
            JsonNode first = register(uniqueEmail("s2-gone"), UserRole.PROFESSIONNEL);
            String recent = publish(first, text("Clio", "Bon état."), PHOTO ^ 0xF0000L, Instant.now().minus(Duration.ofDays(200)));
            String old = publish(first, text("Clio", "Bon état."), PHOTO ^ 0xF00000000L, Instant.now().minus(Duration.ofDays(200)));
            photos.listingsGone(List.of(UUID.fromString(recent)), Instant.now().minus(Duration.ofDays(10)));
            photos.listingsGone(List.of(UUID.fromString(old)), Instant.now().minus(Duration.ofDays(100)));

            JsonNode copier = register(uniqueEmail("s2-gone-copier"), UserRole.PROFESSIONNEL);
            String fromRecent = publish(copier, text("Clio", "Bon état."), PHOTO ^ 0xF0000L, Instant.now());
            String fromOld = publish(copier, text("Clio", "Bon état."), PHOTO ^ 0xF00000000L, Instant.now());
            assertThat(reason(fromRecent, RiskSignal.PHOTO_REUSED).params()).containsEntry("theirListingGone", true);
            assertThat(assess(fromOld).has(RiskSignal.PHOTO_REUSED)).isFalse();

            // The retention sweep then deletes what is past 90 days.
            assertThat(photos.purge(Instant.now())).isGreaterThanOrEqualTo(1);
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM photo_fingerprint WHERE listing_id = ?::uuid",
                    Integer.class, old)).isZero();
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM photo_fingerprint WHERE listing_id = ?::uuid",
                    Integer.class, recent)).isOne();
        }

        @Test
        @DisplayName("two demo listings sharing a model's photo are not a copy; a real one copying a demo photo is")
        void demo() throws Exception {
            jdbcTemplate.execute("""
                    CREATE TABLE IF NOT EXISTS demo_seed_ledger (
                        entity_type VARCHAR(20) NOT NULL,
                        entity_id   UUID        NOT NULL,
                        created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
                        PRIMARY KEY (entity_type, entity_id))""");
            try {
                long shared = PHOTO ^ 0x7700_0000_0000L;
                String demoA = publish(register(uniqueEmail("demo-a"), UserRole.PROFESSIONNEL), text("308", "Bon état."),
                        shared, Instant.now().minus(Duration.ofDays(1)));
                JsonNode demoSeller = register(uniqueEmail("demo-b"), UserRole.PROFESSIONNEL);
                String demoB = createDraft(demoSeller, text("308", "Bon état."));
                jdbcTemplate.update("INSERT INTO demo_seed_ledger (entity_type, entity_id) VALUES ('LISTING', ?::uuid), "
                        + "('LISTING', ?::uuid)", demoA, demoB);
                fingerprint(demoSeller, demoB, shared, Instant.now());
                publishDraft(demoSeller, demoB);
                assertThat(assess(demoB).has(RiskSignal.PHOTO_REUSED)).isFalse();

                String real = publish(register(uniqueEmail("real"), UserRole.PROFESSIONNEL), text("308", "Bon état."),
                        shared, Instant.now());
                assertThat(assess(real).has(RiskSignal.PHOTO_REUSED)).isTrue();
            } finally {
                jdbcTemplate.execute("DROP TABLE IF EXISTS demo_seed_ledger");
            }
        }

        @Test
        @DisplayName("the backfill hashes photos uploaded before M5, then scores old listings again; it never holds")
        void backfill() throws Exception {
            JsonNode seller = register(uniqueEmail("backfill"), UserRole.PROFESSIONNEL);
            String id = publish(seller, text("Clio", HOLDS), null, null);
            // Published before M5: online, no fingerprint, a score from an older version.
            jdbcTemplate.update("UPDATE listing SET status = 'ACTIVE', held_at = NULL WHERE id = ?::uuid", id);
            jdbcTemplate.update("UPDATE listing_risk SET version = 1 WHERE listing_id = ?::uuid", id);
            // The row's photo is not in storage: the backfill reads it, fails, and goes on.
            DetectionBackfill.Ran ran = backfill.run();
            assertThat(ran.listingsScored()).isGreaterThanOrEqualTo(1);
            assertThat(jdbcTemplate.queryForObject("SELECT version FROM listing_risk WHERE listing_id = ?::uuid",
                    Integer.class, id)).isEqualTo(ListingRiskScorer.VERSION);
            assertThat(statusOf(id)).isEqualTo("ACTIVE");
        }

        @Test
        @DisplayName("once a run finds nothing left, the scheduled backfill stops asking the database until a restart")
        void stopsWhenDone() throws Exception {
            for (int i = 0; i < 200 && !backfill.complete(); i++) {
                backfill.scheduled();
            }
            assertThat(backfill.complete()).isTrue();

            JsonNode seller = register(uniqueEmail("backfill-done"), UserRole.PROFESSIONNEL);
            String id = publish(seller, text("Clio", HOLDS), null, null);
            jdbcTemplate.update("UPDATE listing SET status = 'ACTIVE', held_at = NULL WHERE id = ?::uuid", id);
            jdbcTemplate.update("UPDATE listing_risk SET version = 1 WHERE listing_id = ?::uuid", id);
            backfill.scheduled();
            assertThat(jdbcTemplate.queryForObject("SELECT version FROM listing_risk WHERE listing_id = ?::uuid",
                    Integer.class, id)).isEqualTo(1);

            // What a restart would do: a direct run still finds it.
            assertThat(backfill.run().listingsScored()).isGreaterThanOrEqualTo(1);
        }
    }

    @Nested
    @DisplayName("S6, a shared phone or e-mail")
    class SharedContact {

        @Test
        @DisplayName("the same mailbox written another way: 15 for an account in good standing, 40 for a suspended one")
        void shared() throws Exception {
            String mailbox = "jean.dupont" + UUID.randomUUID().toString().replace("-", "");
            JsonNode seller = register(mailbox.replace(".", "") + "@gmail.com", UserRole.PARTICULIER);
            UUID other = createUser(mailbox + "+autos@googlemail.com", UserRole.PARTICULIER, UserStatus.ACTIVE).getId();
            contacts.refresh(other);

            String first = publish(seller, text("Clio", "Bon état."), null, null);
            ListingRiskScorer.Reason good = reason(first, RiskSignal.SHARED_CONTACT);
            assertThat(good.weight()).isEqualTo(15);
            assertThat(good.params()).containsEntry("kinds", List.of("EMAIL")).containsEntry("suspended", false);
            assertThat(statusOf(first)).isEqualTo("ACTIVE");

            jdbcTemplate.update("UPDATE app_user SET status = 'SUSPENDED' WHERE id = ?", other);
            String second = publish(seller, text("Clio", "Bon état."), null, null);
            assertThat(reason(second, RiskSignal.SHARED_CONTACT).weight()).isEqualTo(40);
            assertThat(statusOf(second)).as("a suspended account's contact holds").isEqualTo("PENDING_REVIEW");

            JsonNode account = adminReason(second, "S6").get("accounts").get(0);
            assertThat(account.get("userId").asText()).isEqualTo(other.toString());
            assertThat(account.get("suspended").asBoolean()).isTrue();
            assertThat(account.toString()).doesNotContain("gmail");
        }

        @Test
        @DisplayName("a phone; a suspended account deleted still counts, for 12 months; any other deleted account does not")
        void deleted() throws Exception {
            String phone = "+3361" + (10_000_000 + (int) (Math.random() * 89_999_999));
            JsonNode seller = register(uniqueEmail("s6-phone"), UserRole.PARTICULIER);
            UUID sellerId = UUID.fromString(seller.get("user").get("id").asText());
            jdbcTemplate.update("UPDATE app_user SET phone_e164 = ? WHERE id = ?", phone, sellerId);

            UUID suspended = createUser(uniqueEmail("s6-suspended"), UserRole.PARTICULIER, UserStatus.SUSPENDED).getId();
            jdbcTemplate.update("UPDATE app_user SET phone_e164 = ? WHERE id = ?", phone, suspended);
            contacts.accountDeleted(suspended, true, Instant.now().minus(Duration.ofDays(30)));
            jdbcTemplate.update("UPDATE app_user SET deleted_at = now(), phone_e164 = NULL WHERE id = ?", suspended);

            UUID ordinary = createUser(uniqueEmail("s6-ordinary"), UserRole.PARTICULIER, UserStatus.ACTIVE).getId();
            jdbcTemplate.update("UPDATE app_user SET phone_e164 = ? WHERE id = ?", phone, ordinary);
            contacts.refresh(ordinary);
            contacts.accountDeleted(ordinary, false, Instant.now());

            String id = publish(seller, text("Clio", "Bon état."), null, null);
            ListingRiskScorer.Reason reason = reason(id, RiskSignal.SHARED_CONTACT);
            assertThat(reason.params()).containsEntry("kinds", List.of("PHONE")).containsEntry("accounts", 1L)
                    .containsEntry("accountIds", List.of(suspended.toString()));
            assertThat(reason.weight()).isEqualTo(40);

            // Past 12 months, the retention sweep deletes the suspended account's digests.
            jdbcTemplate.update("UPDATE contact_fingerprint SET account_deleted_at = now() - interval '13 months' "
                    + "WHERE user_id = ?", suspended);
            assertThat(contacts.purge(Instant.now())).isGreaterThanOrEqualTo(1);
            assertThat(assess(id).has(RiskSignal.SHARED_CONTACT)).isFalse();
        }

        @Test
        @DisplayName("after a key change, the backfill hashes every account again; a deleted account's old digests go")
        void keyChange() throws Exception {
            JsonNode seller = register(uniqueEmail("s6-key"), UserRole.PARTICULIER);
            UUID live = UUID.fromString(seller.get("user").get("id").asText());
            contacts.refresh(live);
            UUID gone = createUser(uniqueEmail("s6-key-gone"), UserRole.PARTICULIER, UserStatus.SUSPENDED).getId();
            contacts.accountDeleted(gone, true, Instant.now());
            jdbcTemplate.update("UPDATE app_user SET deleted_at = now() WHERE id = ?", gone);
            // As if both had been hashed with an earlier key.
            jdbcTemplate.update("UPDATE contact_fingerprint SET key_id = 'ffffffffffffffff' WHERE user_id IN (?, ?)", live, gone);

            assertThat(contacts.unfingerprinted(10_000)).contains(live).doesNotContain(gone);
            contacts.refresh(live);
            assertThat(jdbcTemplate.queryForList("SELECT key_id FROM contact_fingerprint WHERE user_id = ?", String.class, live))
                    .containsOnly(contacts.keyId());
            assertThat(contacts.unfingerprinted(10_000)).doesNotContain(live);

            contacts.purge(Instant.now());
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM contact_fingerprint WHERE user_id = ?", Integer.class, gone))
                    .as("no key can match them again").isZero();
        }

        @Test
        @DisplayName("only a keyed digest is stored, never the address or the number")
        void digestOnly() throws Exception {
            JsonNode seller = register(uniqueEmail("s6-digest"), UserRole.PARTICULIER);
            UUID id = UUID.fromString(seller.get("user").get("id").asText());
            contacts.refresh(id);
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT kind, length(digest) AS bytes FROM contact_fingerprint WHERE user_id = ?", id);
            assertThat(rows).singleElement().satisfies(row -> {
                assertThat(row.get("kind")).isEqualTo("EMAIL");
                assertThat(((Number) row.get("bytes")).intValue()).isEqualTo(32);
            });
        }
    }

    @Nested
    @DisplayName("holding before publication")
    class Holding {

        @Test
        @DisplayName("60 or more holds: off the site, « en cours de vérification » for its seller, who may only delete it")
        void held() throws Exception {
            JsonNode seller = register(uniqueEmail("held"), UserRole.PROFESSIONNEL);
            String id = publish(seller, text("BMW 320d", HOLDS), null, null);
            assertThat(statusOf(id)).isEqualTo("PENDING_REVIEW");
            assertThat(jdbcTemplate.queryForObject("SELECT held_at IS NOT NULL FROM listing WHERE id = ?::uuid",
                    Boolean.class, id)).isTrue();
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT count(*) FROM detection_event WHERE listing_id = ?::uuid AND kind = 'HELD'""",
                    Integer.class, id)).as("kept for the transparency figures").isOne();

            mockMvc.perform(get("/api/v1/listings/" + id)).andExpect(status().isNotFound());
            JsonNode mine = json(mockMvc.perform(get("/api/v1/listings/mine/" + id)
                    .header(HttpHeaders.AUTHORIZATION, bearer(seller))).andExpect(status().isOk()).andReturn());
            assertThat(mine.get("status").asText()).isEqualTo("PENDING_REVIEW");

            mockMvc.perform(post("/api/v1/listings/" + id + "/unpublish").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                    .andExpect(status().is4xxClientError());
            mockMvc.perform(post("/api/v1/listings/" + id + "/publish").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                    .andExpect(status().is4xxClientError());
            mockMvc.perform(delete("/api/v1/listings/" + id).header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                    .andExpect(status().is2xxSuccessful());
        }

        @Test
        @DisplayName("a copied photo with a bait price holds; a copied photo alone does not")
        void photoAndPrice() throws Exception {
            ListingTestFixtures.Catalogue catalogue = fixtures.ensureCatalogue();
            JsonNode dealer = register(uniqueEmail("comparables"), UserRole.PROFESSIONNEL);
            for (int i = 0; i < 5; i++) {
                publish(dealer, catalogued(catalogue, 1_899_000L), null, null);
            }
            long picture = PHOTO ^ 0x3300_0000_0000_0000L;
            publish(dealer, catalogued(catalogue, 1_899_000L), picture, Instant.now().minus(Duration.ofDays(5)));

            JsonNode copier = register(uniqueEmail("bait"), UserRole.PROFESSIONNEL);
            String fair = publish(copier, catalogued(catalogue, 1_850_000L), picture, Instant.now());
            assertThat(statusOf(fair)).isEqualTo("ACTIVE");
            String bait = publish(copier, catalogued(catalogue, 1_050_000L), picture, Instant.now());
            assertThat(assess(bait).score()).isEqualTo(60);
            assertThat(statusOf(bait)).isEqualTo("PENDING_REVIEW");
        }

        @Test
        @DisplayName("an edit that makes an online listing strong holds it; a held listing counts against the quota")
        void editAndQuota() throws Exception {
            JsonNode seller = register(uniqueEmail("edit"), UserRole.PARTICULIER);
            String id = publish(seller, text("Clio", "Bon état."), null, null);
            mockMvc.perform(patch("/api/v1/listings/" + id).header(HttpHeaders.AUTHORIZATION, bearer(seller))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("description", HOLDS))))
                    .andExpect(status().isOk());
            assertThat(statusOf(id)).isEqualTo("PENDING_REVIEW");

            JsonNode quota = json(mockMvc.perform(get("/api/v1/listings/mine/quota")
                    .header(HttpHeaders.AUTHORIZATION, bearer(seller))).andExpect(status().isOk()).andReturn());
            assertThat(quota.toString()).contains("1");
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT count(*) FROM listing WHERE seller_id = ?::uuid AND status IN ('ACTIVE', 'PENDING_REVIEW')""",
                    Integer.class, seller.get("user").get("id").asText())).isOne();
        }

        @Test
        @DisplayName("the queue puts holds first; approving publishes, rejecting takes it down with detection as the trigger")
        void decided() throws Exception {
            JsonNode seller = register(uniqueEmail("decided"), UserRole.PROFESSIONNEL);
            String approved = publish(seller, text("BMW 320d", HOLDS), null, null);
            String rejected = publish(seller, text("BMW 320d", HOLDS), null, null);
            JsonNode admin = admin();

            JsonNode queue = json(mockMvc.perform(get("/api/v1/admin/queue").param("source", "HELD")
                    .header(HttpHeaders.AUTHORIZATION, bearer(admin))).andExpect(status().isOk()).andReturn());
            List<String> ids = new ArrayList<>();
            queue.get("items").forEach(item -> {
                ids.add(item.get("id").asText());
                assertThat(item.get("why").get(0).asText()).isEqualTo("HELD");
                assertThat(item.get("priority").asInt()).isGreaterThanOrEqualTo(1000);
            });
            assertThat(ids).contains(approved, rejected);

            mockMvc.perform(post(ADMIN_LISTINGS + "/" + approved + "/approve").header(HttpHeaders.AUTHORIZATION, bearer(admin))
                    .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
            assertThat(statusOf(approved)).isEqualTo("ACTIVE");
            mockMvc.perform(get("/api/v1/listings/" + approved)).andExpect(status().isOk());

            mockMvc.perform(post(ADMIN_LISTINGS + "/" + rejected + "/reject").header(HttpHeaders.AUTHORIZATION, bearer(admin))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of("reasonCode", "SUSPECTED_FRAUD"))))
                    .andExpect(status().isOk());
            assertThat(statusOf(rejected)).isEqualTo("REMOVED");
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT automated_detection FROM statement_of_reasons
                     WHERE subject_id = ?::uuid AND restriction = 'LISTING_REJECTED'""", Boolean.class, rejected)).isTrue();
        }

        @Test
        @DisplayName("at 24 hours: one statement to the seller, one alert to each administrator, once; an appeal releases it")
        void dayLater() throws Exception {
            JsonNode seller = register(uniqueEmail("day"), UserRole.PROFESSIONNEL);
            String id = publish(seller, text("BMW 320d", HOLDS), null, null);
            String adminEmail = uniqueEmail("moderator");
            createUser(adminEmail, UserRole.ADMIN, UserStatus.ACTIVE);
            JsonNode admin = json(postJson("/api/v1/auth/login",
                    Map.of("email", adminEmail, "password", "correct-horse-battery")));

            assertThat(held.notifyOverdue(Instant.now()).listings()).as("not before 24 hours").isZero();
            jdbcTemplate.update("UPDATE listing SET held_at = now() - interval '25 hours' WHERE id = ?::uuid", id);
            HeldListings.Notified notified = held.notifyOverdue(Instant.now());
            assertThat(notified.listings()).isGreaterThanOrEqualTo(1);
            assertThat(notified.admins()).isGreaterThanOrEqualTo(1);
            assertThat(held.notifyOverdue(Instant.now()).listings()).as("once").isZero();

            assertThat(jdbcTemplate.queryForObject("""
                    SELECT count(*) FROM outbox_email WHERE recipient = ? AND email_type = 'HELD_LISTINGS_ALERT'""",
                    Integer.class, adminEmail)).isOne();
            JsonNode decisions = json(mockMvc.perform(get("/api/v1/me/decisions")
                    .header(HttpHeaders.AUTHORIZATION, bearer(seller))).andExpect(status().isOk()).andReturn());
            JsonNode statement = decisions.get(0);
            assertThat(statement.get("restriction").asText()).isEqualTo("LISTING_HELD");
            assertThat(statement.toString()).contains("Vérification avant publication");
            assertThat(statusOf(id)).as("still held: no automatic publication").isEqualTo("PENDING_REVIEW");

            mockMvc.perform(post("/api/v1/me/decisions/" + statement.get("id").asText() + "/appeal")
                            .header(HttpHeaders.AUTHORIZATION, bearer(seller)).contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("text", "Je vends ma voiture, rien d’autre."))))
                    .andExpect(status().is2xxSuccessful());
            String appeal = jdbcTemplate.queryForObject("SELECT id::text FROM moderation_appeal WHERE statement_id = ?::uuid",
                    String.class, statement.get("id").asText());
            mockMvc.perform(post("/api/v1/admin/appeals/" + appeal + "/decision")
                            .header(HttpHeaders.AUTHORIZATION, bearer(admin)).contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("decision", "REVERSE",
                                    "reasons", "Vendeur vérifié par téléphone."))))
                    .andExpect(status().is2xxSuccessful());
            assertThat(statusOf(id)).isEqualTo("ACTIVE");
        }
    }

    // ---- helpers --------------------------------------------------------------------------------

    private ListingRiskScorer.Assessment assess(String id) {
        return scorer.assess(UUID.fromString(id)).orElseThrow();
    }

    private ListingRiskScorer.Reason reason(String id, RiskSignal signal) {
        return assess(id).reasons().stream().filter(reason -> reason.signal() == signal).findFirst()
                .orElseThrow(() -> new AssertionError(signal + " not found on " + id + ": " + assess(id)));
    }

    private String statusOf(String id) {
        return jdbcTemplate.queryForObject("SELECT status FROM listing WHERE id = ?::uuid", String.class, id);
    }

    private JsonNode adminReason(String id, String code) throws Exception {
        JsonNode detail = json(mockMvc.perform(get(ADMIN_LISTINGS + "/" + id)
                .header(HttpHeaders.AUTHORIZATION, bearer(admin()))).andExpect(status().isOk()).andReturn());
        for (JsonNode reason : detail.get("risk").get("reasons")) {
            if (reason.get("code").asText().equals(code)) {
                return reason;
            }
        }
        throw new AssertionError(code + " not in " + detail.get("risk"));
    }

    private Map<String, Object> text(String title, String description) {
        Map<String, Object> payload = ListingTestFixtures.freeTextListingPayload();
        payload.put("title", title);
        payload.put("description", description);
        return payload;
    }

    private static Map<String, Object> catalogued(ListingTestFixtures.Catalogue catalogue, long price) {
        Map<String, Object> payload = ListingTestFixtures.freeTextListingPayload();
        payload.remove("makeText");
        payload.remove("modelText");
        payload.put("makeId", catalogue.bmw().getId());
        payload.put("modelId", catalogue.threeSeries().getId());
        payload.put("priceAmount", price);
        return payload;
    }

    /** A listing with one photo, fingerprinted as {@code phash} at {@code uploadedAt} when given. */
    private String publish(JsonNode seller, Map<String, Object> payload, Long phash, Instant uploadedAt) throws Exception {
        String id = createDraft(seller, payload);
        if (phash != null) {
            fingerprint(seller, id, phash, uploadedAt);
        }
        publishDraft(seller, id);
        return id;
    }

    private String createDraft(JsonNode seller, Map<String, Object> payload) throws Exception {
        String id = objectMapper.readTree(mockMvc.perform(post("/api/v1/listings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(seller))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();
        attachReadyPhoto(id);
        return id;
    }

    private void fingerprint(JsonNode seller, String listingId, long phash, Instant uploadedAt) {
        UUID imageId = jdbcTemplate.queryForObject("SELECT id FROM listing_image WHERE listing_id = ?::uuid",
                UUID.class, listingId);
        photos.record(imageId, UUID.fromString(listingId), UUID.fromString(seller.get("user").get("id").asText()),
                phash, uploadedAt);
    }

    private void publishDraft(JsonNode seller, String id) throws Exception {
        mockMvc.perform(post("/api/v1/listings/" + id + "/publish").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                .andExpect(status().isOk());
    }

    private JsonNode admin() throws Exception {
        String email = uniqueEmail("moderator");
        createUser(email, UserRole.ADMIN, UserStatus.ACTIVE);
        return json(postJson("/api/v1/auth/login", Map.of("email", email, "password", "correct-horse-battery")));
    }
}
