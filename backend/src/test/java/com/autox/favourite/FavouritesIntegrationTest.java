package com.autox.favourite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.config.AuthProperties;
import com.autox.push.LoggingPushSender;
import com.autox.push.PushPoller;
import com.autox.push.PushSender;
import com.autox.support.AbstractIntegrationTest;
import com.autox.support.ListingTestFixtures;
import com.autox.user.UserRole;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

/** Favourites on the account and price-drop alerts (docs/features-plan.md, section 5), switches on. */
@TestPropertySource(properties = {"autox.favourites.enabled = true", "autox.push.enabled = true"})
class FavouritesIntegrationTest extends AbstractIntegrationTest {

    @Autowired PriceDropJob job;
    @Autowired PushSender sender;
    @Autowired PushPoller poller;
    @Autowired AuthProperties auth;

    JsonNode seller;
    JsonNode buyer;

    @BeforeEach
    void setUp() throws Exception {
        seller = register(uniqueEmail("fav-seller"), UserRole.PROFESSIONNEL);
        buyer = register(uniqueEmail("fav-buyer"), UserRole.PARTICULIER);
        ((LoggingPushSender) sender).clear();
        mockMvc.perform(put("/api/v1/me/devices").header(HttpHeaders.AUTHORIZATION, bearer(buyer))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"buyer-phone\"}"))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("the capabilities say favourites follow the account, without an account")
    void capabilities() throws Exception {
        mockMvc.perform(get("/api/v1/favourites/capabilities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.limit").value(200));
    }

    @Nested
    @DisplayName("on the account")
    class OnTheAccount {

        @Test
        @DisplayName("adding keeps the current price, is idempotent, and removing forgets it")
        void addListRemove() throws Exception {
            String listing = publishedListing();
            add(buyer, listing).andExpect(status().isOk())
                    .andExpect(jsonPath("$.savedPriceAmount").value(1899000))
                    .andExpect(jsonPath("$.savedCurrencyCode").value("EUR"));
            add(buyer, listing).andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/me/favourites").header(HttpHeaders.AUTHORIZATION, bearer(buyer)))
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].listingId").value(listing));
            mockMvc.perform(delete("/api/v1/me/favourites/" + listing).header(HttpHeaders.AUTHORIZATION, bearer(buyer)))
                    .andExpect(status().isNoContent());
            assertThat(count("SELECT count(*) FROM favourite")).isZero();
        }

        @Test
        @DisplayName("a listing that is not online cannot be added")
        void notOnline() throws Exception {
            add(buyer, UUID.randomUUID().toString()).andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("merging is a union: the earlier date wins with its price, unknown listings are skipped")
        void merge() throws Exception {
            String kept = publishedListing();
            String fromDevice = publishedListing();
            add(buyer, kept);
            String body = objectMapper.writeValueAsString(Map.of("items", List.of(
                    Map.of("listingId", kept, "savedAt", "2026-01-02T10:00:00Z", "savedPriceAmount", 2000000,
                            "savedCurrencyCode", "EUR"),
                    Map.of("listingId", fromDevice, "savedAt", "2026-03-01T10:00:00Z"),
                    Map.of("listingId", UUID.randomUUID().toString(), "savedAt", "2026-03-01T10:00:00Z"))));
            for (int time = 0; time < 2; time++) {
                mockMvc.perform(post("/api/v1/me/favourites/merge").header(HttpHeaders.AUTHORIZATION, bearer(buyer))
                                .contentType(MediaType.APPLICATION_JSON).content(body))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.length()").value(2))
                        .andExpect(jsonPath("$[0].listingId").value(fromDevice))
                        .andExpect(jsonPath("$[0].savedPriceAmount").value(1899000))
                        .andExpect(jsonPath("$[1].listingId").value(kept))
                        .andExpect(jsonPath("$[1].savedAt").value("2026-01-02T10:00:00Z"))
                        .andExpect(jsonPath("$[1].savedPriceAmount").value(2000000));
            }
        }

        @Test
        @DisplayName("past 200, the oldest go")
        void capped() throws Exception {
            String model = publishedListing();
            for (int i = 0; i < 200; i++) {
                publishedListingRow(model);
            }
            jdbcTemplate.update("""
                    INSERT INTO favourite (user_id, listing_id, saved_at, saved_price_amount, saved_currency_code)
                    SELECT ?::uuid, id, now() - (row_number() OVER (ORDER BY id)) * interval '1 hour', 1899000, 'EUR'
                      FROM listing WHERE id <> ?::uuid""", userId(buyer), model);
            add(buyer, model).andExpect(status().isOk());
            assertThat(count("SELECT count(*) FROM favourite")).isEqualTo(200);
            assertThat(count("SELECT count(*) FROM favourite WHERE listing_id = '" + model + "'")).isOne();
        }

        @Test
        @DisplayName("favourites are in the export and go with the account")
        void exportAndDeletion() throws Exception {
            add(buyer, publishedListing());
            mockMvc.perform(get("/api/v1/me/export").header(HttpHeaders.AUTHORIZATION, bearer(buyer)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.favourites.length()").value(1))
                    .andExpect(jsonPath("$.favourites[0].savedPriceAmount").value(1899000));
            mockMvc.perform(post("/api/v1/me/deletion").header(HttpHeaders.AUTHORIZATION, bearer(buyer))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"correct-horse-battery\"}"))
                    .andExpect(status().is2xxSuccessful());
            assertThat(count("SELECT count(*) FROM favourite")).isZero();
        }
    }

    @Nested
    @DisplayName("the daily price-drop job")
    class Drops {

        @Test
        @DisplayName("a drop of at least 2 % counts; less does not")
        void twoPercent() throws Exception {
            String listing = publishedListing();
            add(buyer, listing);
            price(listing, 1869000); // −300 €: 1.6 %
            job.runNow();
            assertThat(count("SELECT count(*) FROM outbox_push")).isZero();

            price(listing, 1850000); // −490 €: 2.6 %
            job.runNow();
            assertThat(poller.pollNow()).isOne();
            PushSender.Notification sent = ((LoggingPushSender) sender).sent().getFirst();
            assertThat(sent.title()).startsWith("Prix en baisse : ");
            // French formatting separates thousands with a narrow no-break space.
            assertThat(sent.body().replace(' ', ' ').replace(' ', ' '))
                    .isEqualTo("18 990 € → 18 500 € (−490 €)");
            assertThat(sent.channel()).isEqualTo("price-drops");
            assertThat(sent.data()).containsExactlyInAnyOrderEntriesOf(Map.of("kind", "PRICE_DROP", "listingId", listing));
        }

        @Test
        @DisplayName("a drop of at least 100 € counts on a cheap car; less does not")
        void hundredEuros() throws Exception {
            String listing = publishedListing();
            price(listing, 300000);
            add(buyer, listing);
            price(listing, 292000); // −80 €, 2.7 %
            job.runNow();
            assertThat(count("SELECT count(*) FROM outbox_push")).isZero();
            price(listing, 290000); // −100 €
            job.runNow();
            assertThat(count("SELECT count(*) FROM outbox_push")).isOne();
        }

        @Test
        @DisplayName("each drop is told once; up then down again tells nothing; a further drop tells again")
        void oncePerDrop() throws Exception {
            String listing = publishedListing();
            add(buyer, listing);
            price(listing, 1800000);
            job.runNow();
            job.runNow();
            assertThat(count("SELECT count(*) FROM outbox_push")).isOne();
            price(listing, 1899000);
            job.runNow();
            price(listing, 1800000);
            job.runNow();
            assertThat(count("SELECT count(*) FROM outbox_push")).isOne();
            price(listing, 1700000);
            job.runNow();
            assertThat(count("SELECT count(*) FROM outbox_push")).isEqualTo(2);
        }

        @Test
        @DisplayName("nothing for the seller's own listing, nor with the phone switch off")
        void ownAndSwitchedOff() throws Exception {
            String listing = publishedListing();
            add(seller, listing);
            mockMvc.perform(put("/api/v1/me/notifications").header(HttpHeaders.AUTHORIZATION, bearer(buyer))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"priceDropPush\":false}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.priceDropPush").value(false))
                    .andExpect(jsonPath("$.priceDropEmail").value(false));
            add(buyer, listing);
            price(listing, 1500000);
            job.runNow();
            assertThat(count("SELECT count(*) FROM outbox_push")).isZero();
            assertThat(count("SELECT count(*) FROM favourite WHERE alerted_price_amount = 1500000")).isOne();
        }

        @Test
        @DisplayName("more than two drops at once make one summary notification")
        void summary() throws Exception {
            for (int i = 0; i < 3; i++) {
                String listing = publishedListing();
                add(buyer, listing);
                price(listing, 1500000);
            }
            job.runNow();
            assertThat(poller.pollNow()).isOne();
            PushSender.Notification sent = ((LoggingPushSender) sender).sent().getFirst();
            assertThat(sent.body()).isEqualTo("3 de vos favoris ont baissé de prix");
            assertThat(sent.data()).containsExactlyEntriesOf(Map.of("kind", "PRICE_DROP"));
        }

        @Test
        @DisplayName("the e-mail is off by default; asked for, one e-mail lists the drops, and its link turns it off")
        void email() throws Exception {
            String listing = publishedListing();
            add(buyer, listing);
            price(listing, 1800000);
            job.runNow();
            assertThat(count("SELECT count(*) FROM outbox_email WHERE email_type = 'PRICE_DROP_DIGEST'")).isZero();

            mockMvc.perform(put("/api/v1/me/notifications").header(HttpHeaders.AUTHORIZATION, bearer(buyer))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"priceDropEmail\":true}"))
                    .andExpect(jsonPath("$.priceDropEmail").value(true));
            price(listing, 1700000);
            job.runNow();
            String text = jdbcTemplate.queryForObject(
                    "SELECT body_text FROM outbox_email WHERE email_type = 'PRICE_DROP_DIGEST'", String.class);
            assertThat(text).contains("1 baisse de prix").contains("/annonces/" + listing).contains("/favoris/desabonnement?token=");

            String token = PriceDrops.unsubscriptions(auth).sign(UUID.fromString(userId(buyer)));
            unsubscribe("not-a-token").andExpect(status().isBadRequest());
            unsubscribe(token).andExpect(status().isNoContent());
            mockMvc.perform(get("/api/v1/me/notifications").header(HttpHeaders.AUTHORIZATION, bearer(buyer)))
                    .andExpect(jsonPath("$.priceDropEmail").value(false))
                    .andExpect(jsonPath("$.priceDropPush").value(true));
        }
    }

    private org.springframework.test.web.servlet.ResultActions add(JsonNode who, String listing) throws Exception {
        return mockMvc.perform(put("/api/v1/me/favourites/" + listing).header(HttpHeaders.AUTHORIZATION, bearer(who)));
    }

    private org.springframework.test.web.servlet.ResultActions unsubscribe(String token) throws Exception {
        return mockMvc.perform(post("/api/v1/favourites/unsubscribe").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("token", token))));
    }

    private void price(String listing, long amount) {
        jdbcTemplate.update("UPDATE listing SET price_amount = ? WHERE id = ?::uuid", amount, listing);
    }

    /** A copy of a listing, straight in the table: two hundred published through the API would be slow. */
    private void publishedListingRow(String model) {
        List<String> columns = jdbcTemplate.queryForList("""
                SELECT column_name FROM information_schema.columns
                 WHERE table_name = 'listing' AND column_name <> 'id' AND is_generated = 'NEVER'
                   AND identity_generation IS NULL""", String.class);
        String list = String.join(", ", columns);
        jdbcTemplate.update("INSERT INTO listing (id, " + list + ") SELECT gen_random_uuid(), " + list
                + " FROM listing WHERE id = ?::uuid", model);
    }

    private int count(String sql) {
        return jdbcTemplate.queryForObject(sql, Integer.class);
    }

    private static String userId(JsonNode who) {
        return who.get("user").get("id").asText();
    }

    private String publishedListing() throws Exception {
        String body = mockMvc.perform(post("/api/v1/listings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(seller))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ListingTestFixtures.freeTextListingPayload())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = objectMapper.readTree(body).get("id").asText();
        attachReadyPhoto(id);
        mockMvc.perform(post("/api/v1/listings/" + id + "/publish").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                .andExpect(status().isOk());
        return id;
    }
}
