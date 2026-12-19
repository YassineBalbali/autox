package com.autox.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.support.ListingTestFixtures;
import com.autox.privacy.DataRetentionSweeper;
import com.autox.support.AbstractIntegrationTest;
import com.autox.user.UserRole;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.time.Instant;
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

/** Push notifications for new messages (docs/features-plan.md, section 4), with the switch on. */
@TestPropertySource(properties = "autox.push.enabled = true")
class PushIntegrationTest extends AbstractIntegrationTest {

    @Autowired PushSender sender;
    @Autowired PushPoller poller;
    @Autowired PushOutbox outbox;
    @Autowired PushSignal signal;
    @Autowired PushProperties properties;
    @Autowired DataRetentionSweeper retention;

    JsonNode seller;
    JsonNode buyer;
    String sellerEmail;

    @BeforeEach
    void setUp() throws Exception {
        sellerEmail = uniqueEmail("push-seller");
        seller = register(sellerEmail, UserRole.PROFESSIONNEL);
        buyer = register(uniqueEmail("push-buyer"), UserRole.PARTICULIER);
        logged().clear();
    }

    @Test
    @DisplayName("the capabilities say push is on, without an account")
    void capabilities() throws Exception {
        mockMvc.perform(get("/api/v1/push/capabilities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));
    }

    @Nested
    @DisplayName("a new message")
    class NewMessage {

        @Test
        @DisplayName("one notification per device of the recipient, none for the sender, with no text and no name")
        void notifies() throws Exception {
            registerDevice(seller, "token-seller-phone");
            registerDevice(seller, "token-seller-tablet");
            registerDevice(buyer, "token-buyer");
            String listing = publishedListing();

            contact(listing, "Bonjour, la voiture est-elle disponible ?");
            assertThat(count("SELECT count(*) FROM outbox_push")).isEqualTo(2);
            assertThat(count("SELECT count(*) FROM outbox_push p JOIN push_device d ON d.id = p.device_id "
                    + "WHERE d.token = 'token-buyer'")).isZero();

            assertThat(poller.pollNow()).isEqualTo(2);
            PushSender.Notification sent = logged().sent().getFirst();
            assertThat(sent.title()).isEqualTo("Nouveau message");
            assertThat(sent.body()).startsWith("À propos de : ").doesNotContain("disponible");
            assertThat(sent.channel()).isEqualTo("messages");
            String conversation = jdbcTemplate.queryForObject("SELECT id::text FROM conversation", String.class);
            assertThat(sent.data()).containsExactlyInAnyOrderEntriesOf(
                    Map.of("kind", "MESSAGE", "conversationId", conversation));
            assertThat(sent.tag()).isEqualTo("conversation:" + conversation);
            assertThat(count("SELECT count(*) FROM outbox_push WHERE status = 'SENT'")).isEqualTo(2);
        }

        @Test
        @DisplayName("a burst of messages is one notification: one per conversation per person every five minutes")
        void throttled() throws Exception {
            registerDevice(seller, "token-seller");
            String listing = publishedListing();
            contact(listing, "Bonjour");
            contact(listing, "Encore une question");
            contact(listing, "Et une dernière");
            assertThat(count("SELECT count(*) FROM outbox_push")).isOne();

            // Five minutes later, the next message notifies again.
            jdbcTemplate.update("UPDATE outbox_push SET created_at = now() - interval '6 minutes'");
            contact(listing, "Vous êtes là ?");
            assertThat(count("SELECT count(*) FROM outbox_push")).isEqualTo(2);
        }

        @Test
        @DisplayName("nothing when the recipient turned message notifications off")
        void settingOff() throws Exception {
            registerDevice(seller, "token-seller");
            mockMvc.perform(put("/api/v1/me/notifications").header(HttpHeaders.AUTHORIZATION, bearer(seller))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"messagesPush\":false}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.messagesPush").value(false));
            mockMvc.perform(get("/api/v1/me/notifications").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                    .andExpect(jsonPath("$.messagesPush").value(false));
            contact(publishedListing(), "Bonjour");
            assertThat(count("SELECT count(*) FROM outbox_push")).isZero();
        }
    }

    @Nested
    @DisplayName("devices")
    class Devices {

        @Test
        @DisplayName("registering is idempotent, and a token moves to whoever signs in on the phone")
        void register() throws Exception {
            registerDevice(seller, "shared-phone");
            registerDevice(seller, "shared-phone");
            assertThat(count("SELECT count(*) FROM push_device")).isOne();
            registerDevice(buyer, "shared-phone");
            assertThat(jdbcTemplate.queryForObject("SELECT user_id::text FROM push_device", String.class))
                    .isEqualTo(buyer.get("user").get("id").asText());
        }

        @Test
        @DisplayName("sign-out removes the phone, for this account only")
        void remove() throws Exception {
            registerDevice(seller, "phone");
            removeDevice(buyer, "phone");
            assertThat(count("SELECT count(*) FROM push_device")).isOne();
            removeDevice(seller, "phone");
            assertThat(count("SELECT count(*) FROM push_device")).isZero();
        }

        @Test
        @DisplayName("a token the provider says is dead removes the phone and what was waiting for it")
        void deadToken() throws Exception {
            registerDevice(seller, "uninstalled");
            contact(publishedListing(), "Bonjour");
            PushPoller gone = new PushPoller(outbox, notification -> PushSender.Outcome.TOKEN_GONE, signal, properties);
            assertThat(gone.pollNow()).isOne();
            assertThat(count("SELECT count(*) FROM push_device")).isZero();
            assertThat(count("SELECT count(*) FROM outbox_push")).isZero();
        }

        @Test
        @DisplayName("a failure is tried again later, then given up after five attempts")
        void retried() throws Exception {
            registerDevice(seller, "phone");
            contact(publishedListing(), "Bonjour");
            PushPoller failing = new PushPoller(outbox, notification -> {
                throw new PushDeliveryException("FCM answered 503");
            }, signal, properties);
            failing.pollNow();
            assertThat(jdbcTemplate.queryForObject("SELECT last_error FROM outbox_push", String.class))
                    .isEqualTo("FCM answered 503");
            assertThat(count("SELECT count(*) FROM outbox_push WHERE status = 'PENDING' AND next_attempt_at > now()"))
                    .isOne();
            for (int attempt = 2; attempt <= PushOutbox.MAX_ATTEMPTS; attempt++) {
                jdbcTemplate.update("UPDATE outbox_push SET next_attempt_at = now() - interval '1 second'");
                failing.pollNow();
            }
            assertThat(jdbcTemplate.queryForObject("SELECT status FROM outbox_push", String.class)).isEqualTo("FAILED");
        }

        @Test
        @DisplayName("a phone not opened signed in for 60 days is forgotten; sent notifications go after 7 days")
        void retention() throws Exception {
            registerDevice(seller, "old-phone");
            registerDevice(buyer, "recent-phone");
            contact(publishedListing(), "Bonjour");
            poller.pollNow();
            jdbcTemplate.update("UPDATE push_device SET last_seen_at = now() - interval '61 days' WHERE token = 'old-phone'");
            retention.apply(Instant.now());
            assertThat(jdbcTemplate.queryForList("SELECT token FROM push_device", String.class))
                    .containsExactly("recent-phone");

            registerDevice(seller, "phone");
            contact(jdbcTemplate.queryForObject("SELECT id::text FROM listing", String.class), "Re-bonjour");
            poller.pollNow();
            retention.apply(Instant.now().plus(Duration.ofDays(8)));
            assertThat(count("SELECT count(*) FROM outbox_push")).isZero();
        }

        @Test
        @DisplayName("the export lists the phones without their token, and the switches")
        void export() throws Exception {
            registerDevice(seller, "secret-token-value");
            String body = mockMvc.perform(get("/api/v1/me/export").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            JsonNode export = objectMapper.readTree(body);
            assertThat(export.get("notificationDevices")).hasSize(1);
            assertThat(export.get("notificationDevices").get(0).get("appVersion").asText()).isEqualTo("1.4.0");
            assertThat(body).doesNotContain("secret-token-value");
        }

        @Test
        @DisplayName("deleting the account deletes its phones, switches and pending notifications")
        void accountDeletion() throws Exception {
            registerDevice(seller, "phone");
            mockMvc.perform(put("/api/v1/me/notifications").header(HttpHeaders.AUTHORIZATION, bearer(seller))
                    .contentType(MediaType.APPLICATION_JSON).content("{\"messagesPush\":true}"));
            contact(publishedListing(), "Bonjour");
            mockMvc.perform(post("/api/v1/me/deletion").header(HttpHeaders.AUTHORIZATION, bearer(seller))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"password\":\"correct-horse-battery\"}"))
                    .andExpect(status().is2xxSuccessful());
            assertThat(count("SELECT count(*) FROM push_device")).isZero();
            assertThat(count("SELECT count(*) FROM notification_setting")).isZero();
            assertThat(count("SELECT count(*) FROM outbox_push")).isZero();
        }
    }

    private LoggingPushSender logged() {
        return (LoggingPushSender) sender;
    }

    private int count(String sql) {
        return jdbcTemplate.queryForObject(sql, Integer.class);
    }

    private void registerDevice(JsonNode who, String token) throws Exception {
        mockMvc.perform(put("/api/v1/me/devices").header(HttpHeaders.AUTHORIZATION, bearer(who))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", token, "appVersion", "1.4.0"))))
                .andExpect(status().isNoContent());
    }

    private void removeDevice(JsonNode who, String token) throws Exception {
        mockMvc.perform(post("/api/v1/me/devices/remove").header(HttpHeaders.AUTHORIZATION, bearer(who))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", token))))
                .andExpect(status().isNoContent());
    }

    private void contact(String listingId, String body) throws Exception {
        mockMvc.perform(post("/api/v1/listings/" + listingId + "/conversation")
                        .header(HttpHeaders.AUTHORIZATION, bearer(buyer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("body", body))))
                .andExpect(status().isOk());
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
        UUID.fromString(id);
        return id;
    }
}
