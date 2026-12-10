package com.autox.moderation;

import static org.assertj.core.api.Assertions.assertThat;

import com.autox.listing.ModerationReason;
import com.autox.messaging.MessageReportReason;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The statement's words: the reasons as the web words them, every reason with its rule. */
class StatementWordingTest {

    private static final Path WEB_REASONS = Path.of("..", "frontend", "src", "app", "shared", "listing", "moderation.fr.ts");
    private static final Path LABELS = Path.of("..", "frontend", "labels.fr.json");

    @Test
    @DisplayName("a listing's reason reads as on the seller's « Mes annonces »")
    void listingReasonsMatchTheWeb() throws Exception {
        String web = Files.readString(WEB_REASONS);
        for (ModerationReason reason : ModerationReason.values()) {
            String label = StatementWording.LISTING_REASONS.get(reason);
            assertThat(label).as(reason.name()).isNotBlank();
            assertThat(web).as("moderation.fr.ts words %s as the e-mail does", reason)
                    .contains("[ModerationReason." + reason.name() + "]: '" + label + "'");
        }
    }

    @Test
    @DisplayName("a message's reason reads as on the report sheet")
    void messageReasonsMatchTheLabels() throws Exception {
        JsonNode labels = new ObjectMapper().readTree(Files.readString(LABELS)).at("/enums/MessageReportReason");
        for (MessageReportReason reason : MessageReportReason.values()) {
            assertThat(StatementWording.messageReason(reason)).as(reason.name()).isEqualTo(labels.get(reason.name()).asText());
        }
    }

    @Test
    @DisplayName("every listing reason cites article 4 or, for OTHER, articles 3 and 4")
    void rules() {
        for (ModerationReason reason : ModerationReason.values()) {
            assertThat(StatementWording.listingRule(reason)).startsWith("Conditions d’utilisation, article");
        }
        assertThat(StatementWording.listingRule(ModerationReason.OTHER)).contains("articles 3").contains("et 4");
        assertThat(StatementWording.accountRule()).contains("article 5");
    }

    @Test
    @DisplayName("the trigger always says a person decided, and dates a report in French")
    void trigger() {
        Instant at = Instant.parse("2026-12-03T10:00:00Z");
        assertThat(StatementWording.trigger(DecisionSource.USER_NOTICE, at, false))
                .startsWith("Un signalement d’un utilisateur, reçu le 3 décembre 2026.")
                .endsWith("pas par un traitement automatisé.");
        assertThat(StatementWording.trigger(DecisionSource.OWN_INITIATIVE, null, false)).contains("propre initiative");
    }
}
