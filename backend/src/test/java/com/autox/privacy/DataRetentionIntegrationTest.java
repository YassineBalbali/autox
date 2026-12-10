package com.autox.privacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.user.UserRole;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

/** The daily retention sweep: deleted listings after 30 days, conversations a year after their last message, the administration log after a year, a professional's « Pro vérifié » decisions six months after their account. */
class DataRetentionIntegrationTest extends PrivacyTestSupport {

    @Autowired DataRetentionSweeper retention;

    private JsonNode seller;
    private JsonNode buyer;

    @BeforeEach
    void setUp() throws Exception {
        seller = register(uniqueEmail("ret-seller"), UserRole.PARTICULIER);
        buyer = register(uniqueEmail("ret-buyer"), UserRole.PARTICULIER);
    }

    @Test
    @DisplayName("a listing its seller deleted is erased with its photos 30 days later, not before")
    void deletedListings() throws Exception {
        String old = publishedListing(seller);
        String recent = publishedListing(register(uniqueEmail("ret-other"), UserRole.PARTICULIER));
        String live = publishedListing(register(uniqueEmail("ret-live"), UserRole.PARTICULIER));
        mockMvc.perform(delete("/api/v1/listings/" + old).header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                .andExpect(status().is2xxSuccessful());
        jdbcTemplate.update("UPDATE listing SET deleted_at = now() - interval '31 days' WHERE id = ?::uuid", old);
        jdbcTemplate.update("UPDATE listing SET deleted_at = now() - interval '29 days' WHERE id = ?::uuid", recent);
        List<String> oldKeys = storedKeys(old);

        DataRetentionSweeper.Swept swept = retention.apply(Instant.now());

        assertThat(swept.listings()).isOne();
        assertThat(swept.objects()).isEqualTo(oldKeys.size());
        assertThat(exists("listing", old)).isFalse();
        assertThat(oldKeys).allSatisfy(key -> assertThat(stored(key)).isFalse());
        assertThat(exists("listing", recent)).isTrue();
        assertThat(storedKeys(recent)).allSatisfy(key -> assertThat(stored(key)).isTrue());
        assertThat(exists("listing", live)).isTrue();
    }

    @Test
    @DisplayName("a conversation outlives its erased listing")
    void conversationOutlivesItsListing() throws Exception {
        String listing = publishedListing(seller);
        String conversation = contact(buyer, listing, "Bonjour");
        jdbcTemplate.update("UPDATE listing SET deleted_at = now() - interval '40 days' WHERE id = ?::uuid", listing);

        retention.apply(Instant.now());

        assertThat(exists("listing", listing)).isFalse();
        JsonNode seen = conversation(buyer, conversation);
        assertThat(seen.path("listing").isMissingNode()).isTrue();
        assertThat(seen.at("/messages/0/body").asText()).isEqualTo("Bonjour");
    }

    @Test
    @DisplayName("a conversation is erased a year after its last message, unless a message in it is under an open report")
    void conversations() throws Exception {
        String listing = publishedListing(seller);
        String old = contact(buyer, listing, "Il y a longtemps");
        JsonNode other = register(uniqueEmail("ret-reporter"), UserRole.PARTICULIER);
        String reported = contact(other, listing, "Arnaque");
        JsonNode third = register(uniqueEmail("ret-recent"), UserRole.PARTICULIER);
        String recent = contact(third, listing, "Récent");
        String reportedMessage = conversation(other, reported).at("/messages/0/id").asText();
        mockMvc.perform(post("/api/v1/messages/" + reportedMessage + "/report").header(HttpHeaders.AUTHORIZATION, bearer(seller))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"SPAM\"}"))
                .andExpect(status().isNoContent());
        jdbcTemplate.update("UPDATE conversation SET last_message_at = now() - interval '366 days' WHERE id IN (?::uuid, ?::uuid)",
                old, reported);
        jdbcTemplate.update("UPDATE conversation SET last_message_at = now() - interval '364 days' WHERE id = ?::uuid", recent);

        DataRetentionSweeper.Swept swept = retention.apply(Instant.now());

        assertThat(swept.conversations()).isOne();
        assertThat(exists("conversation", old)).isFalse();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM message WHERE conversation_id = ?::uuid",
                Integer.class, old)).isZero();
        assertThat(exists("conversation", reported)).isTrue();
        assertThat(exists("conversation", recent)).isTrue();
    }

    @Test
    @DisplayName("an administration log entry is deleted a year after the action, not before")
    void adminLog() {
        UUID old = adminAction("366 days");
        UUID recent = adminAction("364 days");

        DataRetentionSweeper.Swept swept = retention.apply(Instant.now());

        assertThat(swept.adminActions()).isOne();
        assertThat(adminActionExists(old)).isFalse();
        assertThat(adminActionExists(recent)).isTrue();
    }

    @Test
    @DisplayName("the database itself refuses to delete an administration log entry younger than a year")
    void adminLogGuardedByTheTrigger() {
        UUID recent = adminAction("364 days");

        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM admin_user_action WHERE id = ?", recent))
                .hasMessageContaining("admin_user_action is append-only");
        assertThatThrownBy(() -> jdbcTemplate.update(
                        "UPDATE admin_user_action SET new_value = 'ACTIVE' WHERE id = ?", recent))
                .hasMessageContaining("admin_user_action is append-only");
        assertThat(adminActionExists(recent)).isTrue();
    }

    @Test
    @DisplayName("a professional's « Pro vérifié » decisions are deleted six months after their account, not before, not while it exists")
    void proDecisions() throws Exception {
        UUID longGone = proWithDecisions("6 months 1 day");
        UUID recentlyGone = proWithDecisions("5 months 28 days");
        UUID active = proWithDecisions(null);

        DataRetentionSweeper.Swept swept = retention.apply(Instant.now());

        assertThat(swept.proDecisions()).isEqualTo(2);
        assertThat(proDecisions(longGone)).isZero();
        assertThat(proDecisions(recentlyGone)).isEqualTo(2);
        assertThat(proDecisions(active)).isEqualTo(2);

        assertThat(retention.apply(Instant.now()).proDecisions()).isZero();
    }

    @Test
    @DisplayName("the database itself refuses to delete the decisions of an account deleted less than six months ago")
    void proDecisionsGuardedByTheTrigger() throws Exception {
        UUID recentlyGone = proWithDecisions("5 months 28 days");
        UUID active = proWithDecisions(null);

        assertThatThrownBy(() -> jdbcTemplate.update(
                        "DELETE FROM pro_verification_decision WHERE pro_user_id = ?", recentlyGone))
                .hasMessageContaining("pro_verification_decision is append-only");
        assertThatThrownBy(() -> jdbcTemplate.update(
                        "DELETE FROM pro_verification_decision WHERE pro_user_id = ?", active))
                .hasMessageContaining("pro_verification_decision is append-only");
        // Asked with a clock of its own, the job can't go further than the database lets it.
        assertThatThrownBy(() -> retention.apply(Instant.now().plus(Duration.ofDays(200))))
                .hasMessageContaining("pro_verification_decision is append-only");
        assertThat(proDecisions(recentlyGone)).isEqualTo(2);
        assertThat(proDecisions(active)).isEqualTo(2);
    }

    @Test
    @DisplayName("a statement of reasons is deleted a year after the decision, not before")
    void statements() throws Exception {
        UUID user = UUID.fromString(seller.at("/user/id").asText());
        UUID old = statement(user, "366 days");
        UUID recent = statement(user, "364 days");

        DataRetentionSweeper.Swept swept = retention.apply(Instant.now());

        assertThat(swept.statements()).isOne();
        assertThat(jdbcTemplate.queryForList("SELECT id FROM statement_of_reasons", UUID.class)).containsExactly(recent);
        assertThat(old).isNotEqualTo(recent);
    }

    @Test
    @DisplayName("the rules are the ones the privacy page states")
    void rules() {
        assertThat(DataRetentionSweeper.DELETED_LISTINGS).isEqualTo(Duration.ofDays(30));
        assertThat(DataRetentionSweeper.CONVERSATIONS).isEqualTo(Duration.ofDays(365));
        assertThat(DataRetentionSweeper.ADMIN_ACTIONS).isEqualTo(Duration.ofDays(365));
        assertThat(DataRetentionSweeper.STATEMENTS).isEqualTo(Duration.ofDays(365));
        assertThat(DataRetentionSweeper.PRO_DECISIONS_AFTER_DELETION).isEqualTo(java.time.Period.ofMonths(6));
    }

    /** A suspension, made {@code age} ago. */
    private UUID adminAction(String age) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO admin_user_action (id, admin_id, admin_email, target_user_id, target_email, action,
                                               reason, previous_value, new_value, created_at)
                VALUES (?, ?, 'admin@autox.test', ?, 'cible@autox.test', 'SUSPEND', 'Arnaque', 'ACTIVE',
                        'SUSPENDED', now() - ?::interval)""",
                id, UUID.randomUUID(), UUID.randomUUID(), age);
        return id;
    }

    /** A professional approved then sent back to the queue, whose account was deleted {@code deletedAgo} ago (null: not deleted). */
    private UUID proWithDecisions(String deletedAgo) throws Exception {
        UUID id = UUID.fromString(register(uniqueEmail("ret-pro"), UserRole.PROFESSIONNEL).at("/user/id").asText());
        for (String decision : List.of("APPROVED", "PENDING")) {
            jdbcTemplate.update("""
                    INSERT INTO pro_verification_decision (id, pro_user_id, admin_id, admin_email, decision,
                                                           company_name, registration_number, created_at)
                    VALUES (?, ?, ?, ?, ?, 'Garage Rétention', '73282932000074', now() - interval '1 year')""",
                    UUID.randomUUID(), id, decision.equals("PENDING") ? null : UUID.randomUUID(),
                    decision.equals("PENDING") ? null : "admin@autox.test", decision);
        }
        if (deletedAgo != null) {
            jdbcTemplate.update("UPDATE app_user SET status = 'DELETED', deleted_at = now() - ?::interval WHERE id = ?",
                    deletedAgo, id);
        }
        return id;
    }

    private UUID statement(UUID userId, String age) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO statement_of_reasons (id, user_id, restriction, subject_id, summary_text, trigger_text,
                                                  rule_text, source, decided_at)
                VALUES (?, ?, 'ACCOUNT_SUSPENDED', ?, 'Suspendu.', 'Examen.', 'Article 5.', 'OWN_INITIATIVE',
                        now() - ?::interval)""", id, userId, userId, age);
        return id;
    }

    private int proDecisions(UUID proUserId) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM pro_verification_decision WHERE pro_user_id = ?",
                Integer.class, proUserId);
    }

    private boolean adminActionExists(UUID id) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM admin_user_action WHERE id = ?", Integer.class, id) == 1;
    }

    private boolean exists(String table, String id) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM " + table + " WHERE id = ?::uuid", Integer.class, id) == 1;
    }
}
