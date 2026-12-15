package com.autox.moderation.risk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.support.AbstractIntegrationTest;
import com.autox.support.ListingTestFixtures;
import com.autox.user.UserRole;
import com.autox.user.UserStatus;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

/**
 * Detection from end to end, only through HTTP, as a seller and a moderator use it: no scorer, no
 * service called directly. It exists because a publication-time check that failed quietly (and
 * published every listing unscored) passed every test that called the scorer itself. If scoring
 * stops running at publication, after the commit, or in the queue, this fails.
 */
class DetectionEndToEndIntegrationTest extends AbstractIntegrationTest {

    @Test
    @DisplayName("published through the API: a clean listing, a flagged scam and a held one, scored, queued and held")
    void publishedThroughTheApi() throws Exception {
        JsonNode seller = register(uniqueEmail("e2e"), UserRole.PROFESSIONNEL);
        String clean = publish(seller, "Peugeot 308", "Carnet d'entretien complet, deux clés, contrôle technique OK.");
        // Two S3 rules: 40, flagged, under the hold.
        String scam = publish(seller, "Peugeot 308", "Je suis actuellement à l'étranger. Paiement par mandat cash.");
        // Two S3 rules and « uniquement par WhatsApp »: 65, held.
        String held = publish(seller, "Peugeot 308", "Je suis actuellement à l'étranger. Paiement par mandat cash. "
                + "Me contacter uniquement par WhatsApp.");

        // The score is stored, at the current version, for each.
        assertThat(risk(clean)).containsEntry("score", 0).containsEntry("version", ListingRiskScorer.VERSION);
        assertThat(risk(scam)).containsEntry("score", 40).containsEntry("version", ListingRiskScorer.VERSION);
        assertThat(risk(held)).containsEntry("score", 65).containsEntry("version", ListingRiskScorer.VERSION);

        // Online, online, held: the held one is not on the site.
        assertThat(statusOf(clean)).isEqualTo("ACTIVE");
        assertThat(statusOf(scam)).isEqualTo("ACTIVE");
        assertThat(statusOf(held)).isEqualTo("PENDING_REVIEW");
        mockMvc.perform(get("/api/v1/listings/" + clean)).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/listings/" + held)).andExpect(status().isNotFound());

        // The queue: the held one first, then the flagged one, then the clean one awaiting review.
        JsonNode admin = admin();
        List<JsonNode> ours = new ArrayList<>();
        // Other tests' rows share the queue: read every page, in the queue's order.
        for (int index = 0; index < 100; index++) {
            JsonNode page = json(mockMvc.perform(get("/api/v1/admin/queue").param("size", "50")
                            .param("page", String.valueOf(index)).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                    .andExpect(status().isOk()).andReturn());
            page.get("items").forEach(item -> {
                String id = item.get("id").asText();
                if (id.equals(clean) || id.equals(scam) || id.equals(held)) {
                    ours.add(item);
                }
            });
            if (page.get("items").size() < 50) {
                break;
            }
        }
        assertThat(ours).extracting(item -> item.get("id").asText()).containsExactly(held, scam, clean);
        assertThat(whys(ours.get(0))).contains("HELD", "FLAGGED");
        assertThat(whys(ours.get(1))).contains("FLAGGED").doesNotContain("HELD");
        assertThat(whys(ours.get(2))).containsExactly("PENDING_REVIEW");
        assertThat(ours.get(1).get("riskScore").asInt()).isEqualTo(40);
    }

    private Map<String, Object> risk(String id) {
        return jdbcTemplate.queryForMap("SELECT score, version FROM listing_risk WHERE listing_id = ?::uuid", id);
    }

    private String statusOf(String id) {
        return jdbcTemplate.queryForObject("SELECT status FROM listing WHERE id = ?::uuid", String.class, id);
    }

    private static List<String> whys(JsonNode item) {
        List<String> whys = new ArrayList<>();
        item.get("why").forEach(why -> whys.add(why.asText()));
        return whys;
    }

    private String publish(JsonNode seller, String title, String description) throws Exception {
        Map<String, Object> payload = ListingTestFixtures.freeTextListingPayload();
        payload.put("title", title);
        payload.put("description", description);
        String id = json(mockMvc.perform(post("/api/v1/listings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(seller))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        attachReadyPhoto(id);
        mockMvc.perform(post("/api/v1/listings/" + id + "/publish").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                .andExpect(status().isOk());
        return id;
    }

    private JsonNode admin() throws Exception {
        String email = uniqueEmail("e2e-moderator");
        createUser(email, UserRole.ADMIN, UserStatus.ACTIVE);
        return json(postJson("/api/v1/auth/login", Map.of("email", email, "password", "correct-horse-battery")));
    }
}
