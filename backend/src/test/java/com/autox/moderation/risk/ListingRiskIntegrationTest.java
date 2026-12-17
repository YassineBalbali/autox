package com.autox.moderation.risk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

/**
 * Detection v1, signal by signal, through the API a seller uses: publishing scores the listing,
 * and the moderators read the score and its reasons in the queue, flagged listings first.
 */
class ListingRiskIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN_LISTINGS = "/api/v1/admin/listings";

    @Autowired ListingTestFixtures fixtures;
    @Autowired ListingRiskScorer scorer;

    // ---- the signals ----------------------------------------------------------------------------

    @Test
    @DisplayName("S1: under 60 % of the comparables' median; under 45 % weighs more")
    void priceBelowMarket() throws Exception {
        ListingTestFixtures.Catalogue catalogue = fixtures.ensureCatalogue();
        JsonNode dealer = register(uniqueEmail("dealer"), UserRole.PROFESSIONNEL);
        for (int i = 0; i < 5; i++) {
            publish(dealer, catalogued(catalogue, 1_899_000L));
        }
        // Each is read as soon as it is published: the next one is a comparable of the ones before.
        JsonNode other = register(uniqueEmail("other"), UserRole.PROFESSIONNEL);
        String low = publish(other, catalogued(catalogue, 1_050_000L));
        ListingRiskScorer.Reason lowReason = reason(low, RiskSignal.PRICE_BELOW_MARKET);
        assertThat(lowReason.weight()).isEqualTo(25);
        assertThat(lowReason.params()).containsEntry("ratio", 0.55).containsEntry("comparables", 5);
        assertThat(((Number) lowReason.params().get("median")).longValue()).isEqualTo(1_899_000L);
        assertThat(assess(low).flagged()).isFalse();

        String strong = publish(other, catalogued(catalogue, 760_000L));
        assertThat(reason(strong, RiskSignal.PRICE_BELOW_MARKET).weight()).isEqualTo(40);
        assertThat(assess(strong).flagged()).isTrue();

        // 60 to 70 % of the median: the mild step, which never flags alone.
        String mild = publish(other, catalogued(catalogue, 1_250_000L));
        assertThat(reason(mild, RiskSignal.PRICE_BELOW_MARKET).weight()).isEqualTo(15);
        assertThat(assess(mild).flagged()).isFalse();

        String fair = publish(other, catalogued(catalogue, 1_700_000L));
        assertThat(assess(fair).reasons()).isEmpty();
    }

    @Test
    @DisplayName("S1 needs five comparables: below that, no opinion on the price")
    void priceNeedsComparables() throws Exception {
        ListingTestFixtures.Catalogue catalogue = fixtures.ensureCatalogue();
        JsonNode dealer = register(uniqueEmail("dealer"), UserRole.PROFESSIONNEL);
        for (int i = 0; i < 4; i++) {
            publish(dealer, catalogued(catalogue, 1_899_000L));
        }
        String cheap = publish(register(uniqueEmail("other"), UserRole.PROFESSIONNEL), catalogued(catalogue, 500_000L));
        assertThat(assess(cheap).has(RiskSignal.PRICE_BELOW_MARKET)).isFalse();
    }

    @Test
    @DisplayName("S3: one reason per rule of the script, two at most counted")
    void scamWording() throws Exception {
        String id = publish(register(uniqueEmail("s3"), UserRole.PROFESSIONNEL), text("Très bon état",
                "Je suis actuellement à l'étranger. Paiement par mandat cash. Le véhicule se trouve en Espagne. "
                        + "Vente urgente cause départ à l'étranger."));
        ListingRiskScorer.Assessment assessment = assess(id);
        assertThat(assessment.reasons()).filteredOn(reason -> reason.signal() == RiskSignal.SCAM_WORDING)
                .extracting(ListingRiskScorer.Reason::weight).containsExactly(20, 20);
        assertThat(assessment.score()).isEqualTo(40);
        assertThat(assessment.flagged()).isTrue();
    }

    @Test
    @DisplayName("S4: a phone, an address, a link or WhatsApp in the text")
    void contactInText() throws Exception {
        JsonNode seller = register(uniqueEmail("s4"), UserRole.PROFESSIONNEL);
        String phone = publish(seller, text("BMW 320d", "Appelez le 06 12 34 56 78 ou écrivez sur WhatsApp."));
        String mail = publish(seller, text("BMW 320d", "Contact : vendeur.bmw@example.com, photos sur www.example.com/320d"));
        String clean = publish(seller, text("BMW 320d", "Carnet d'entretien complet, deux clés."));

        assertThat(reason(phone, RiskSignal.CONTACT_IN_TEXT).params().get("kinds"))
                .isEqualTo(List.of("PHONE", "WHATSAPP"));
        assertThat(reason(mail, RiskSignal.CONTACT_IN_TEXT).params().get("kinds")).isEqualTo(List.of("EMAIL", "LINK"));
        assertThat(assess(clean).reasons()).isEmpty();
        assertThat(reason(phone, RiskSignal.CONTACT_IN_TEXT).weight()).isEqualTo(15);
    }

    @Test
    @DisplayName("S4, stronger: the seller asks to be reached only off the site, with or without the details")
    void offSiteOnly() throws Exception {
        JsonNode seller = register(uniqueEmail("s4only"), UserRole.PROFESSIONNEL);
        String only = publish(seller, text("BMW 320d", "Me contacter uniquement par WhatsApp."));
        String bare = publish(seller, text("BMW 320d", "Je ne réponds pas aux messages."));

        ListingRiskScorer.Reason reason = reason(only, RiskSignal.CONTACT_IN_TEXT);
        assertThat(reason.weight()).isEqualTo(25);
        assertThat(reason.params()).containsEntry("kinds", List.of("WHATSAPP"))
                .containsEntry("onlyOffSite", "uniquement par WhatsApp");
        assertThat(assess(only).flagged()).as("one signal alone never flags").isFalse();
        assertThat(reason(bare, RiskSignal.CONTACT_IN_TEXT).params()).containsEntry("kinds", List.of());
        assertThat(RiskWording.sentence("CONTACT_IN_TEXT", objectMapper.valueToTree(reason.params())))
                .isEqualTo("Coordonnées dans le texte : « WhatsApp » ; demande à être contacté hors du site : "
                        + "« uniquement par WhatsApp »");
    }

    @Test
    @DisplayName("S5: a new private account publishing three in a day; an old one does not count")
    void burstPublishing() throws Exception {
        JsonNode fresh = register(uniqueEmail("fresh"), UserRole.PARTICULIER);
        // The test profile caps a private seller at two listings online; the deployment at five.
        jdbcTemplate.update("UPDATE app_user SET active_listing_limit = 5 WHERE id = ?::uuid",
                fresh.get("user").get("id").asText());
        String first = publish(fresh, text("Clio", "Bon état."));
        String second = publish(fresh, text("Clio", "Bon état."));
        assertThat(assess(second).has(RiskSignal.BURST_PUBLISHING)).isFalse();
        String third = publish(fresh, text("Clio", "Bon état."));
        ListingRiskScorer.Reason burst = reason(third, RiskSignal.BURST_PUBLISHING);
        assertThat(burst.params()).containsEntry("published", 3).containsEntry("pro", false);
        // The burst is the seller's: the listings before the third are scored again with it.
        assertThat(jdbcTemplate.queryForObject("""
                SELECT reasons::text FROM listing_risk WHERE listing_id = ?::uuid""", String.class, first))
                .contains("BURST_PUBLISHING");

        jdbcTemplate.update("UPDATE app_user SET created_at = now() - interval '30 days' WHERE id = ?::uuid",
                fresh.get("user").get("id").asText());
        assertThat(assess(third).has(RiskSignal.BURST_PUBLISHING)).isFalse();
    }

    @Test
    @DisplayName("S7: mileage, condition and year that cannot all be true")
    void impossibleValues() throws Exception {
        JsonNode seller = register(uniqueEmail("s7"), UserRole.PROFESSIONNEL);
        Map<String, Object> worn = text("BMW 320d", "Bon état.");
        worn.put("firstRegistrationYear", 2024);
        worn.put("mileageKm", 400_000);
        Map<String, Object> asleep = text("BMW 320d", "Bon état.");
        asleep.put("firstRegistrationYear", 2012);
        asleep.put("mileageKm", 1_000);

        ListingRiskScorer.Reason high = reason(publish(seller, worn), RiskSignal.IMPOSSIBLE_VALUES);
        assertThat(high.weight()).isEqualTo(10);
        assertThat(checks(high)).containsExactly("MILEAGE_TOO_HIGH");
        assertThat(checks(reason(publish(seller, asleep), RiskSignal.IMPOSSIBLE_VALUES)))
                .containsExactly("MILEAGE_TOO_LOW");
    }

    @Test
    @DisplayName("S7: registered before the model existed")
    void beforeTheModel() throws Exception {
        ListingTestFixtures.Catalogue catalogue = fixtures.ensureCatalogue();
        UUID model = catalogue.threeSeries().getId();
        jdbcTemplate.update("UPDATE vehicle_model SET year_from = 2022 WHERE id = ?", model);
        try {
            String id = publish(register(uniqueEmail("s7"), UserRole.PROFESSIONNEL), catalogued(catalogue, 1_899_000L));
            ListingRiskScorer.Reason reason = reason(id, RiskSignal.IMPOSSIBLE_VALUES);
            assertThat(checks(reason)).containsExactly("BEFORE_MODEL");
        } finally {
            jdbcTemplate.update("UPDATE vehicle_model SET year_from = NULL WHERE id = ?", model);
        }
    }

    @Test
    @DisplayName("S8: a listing lost to a fraud decision that still stands")
    void sellerHistory() throws Exception {
        JsonNode seller = register(uniqueEmail("s8"), UserRole.PROFESSIONNEL);
        String first = publish(seller, text("BMW 320d", "Bon état."));
        JsonNode admin = admin();
        mockMvc.perform(post(ADMIN_LISTINGS + "/" + first + "/reject").header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reasonCode", "SUSPECTED_FRAUD"))))
                .andExpect(status().isOk());

        String next = publish(seller, text("BMW 320d", "Bon état."));
        assertThat(reason(next, RiskSignal.SELLER_HISTORY).params()).containsEntry("fraudDecisions", 1);

        mockMvc.perform(post(ADMIN_LISTINGS + "/" + first + "/reinstate").header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        assertThat(assess(next).has(RiskSignal.SELLER_HISTORY)).isFalse();
    }

    // ---- when, and what the moderators see ------------------------------------------------------

    @Test
    @DisplayName("publishing stores the score; an edit of a published listing scores it again")
    void scoredOnPublishAndEdit() throws Exception {
        JsonNode seller = register(uniqueEmail("scored"), UserRole.PROFESSIONNEL);
        String id = publish(seller, text("BMW 320d", "Bon état."));
        assertThat(storedScore(id)).isZero();

        mockMvc.perform(patch("/api/v1/listings/" + id).header(HttpHeaders.AUTHORIZATION, bearer(seller))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("description",
                                "Paiement par mandat cash, véhicule se trouve en Belgique, appelez le 0612345678."))))
                .andExpect(status().isOk());
        assertThat(storedScore(id)).isEqualTo(55);
        // The transparency figures count a listing flagged once, when it first crosses the line.
        assertThat(detectionEvents(id, "FLAGGED")).isOne();
        mockMvc.perform(patch("/api/v1/listings/" + id).header(HttpHeaders.AUTHORIZATION, bearer(seller))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("title", "BMW 320d Touring"))))
                .andExpect(status().isOk());
        assertThat(detectionEvents(id, "FLAGGED")).isOne();

        // Deleted by its seller: what detection found goes with it.
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/v1/listings/" + id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                .andExpect(status().is2xxSuccessful());
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM listing_risk WHERE listing_id = ?::uuid",
                Integer.class, id)).isZero();
    }

    private int detectionEvents(String listingId, String kind) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM detection_event WHERE listing_id = ?::uuid AND kind = ?",
                Integer.class, listingId, kind);
    }

    @Test
    @DisplayName("the queue shows the reasons in sentences, flagged listings first, and filters on them")
    void queue() throws Exception {
        JsonNode seller = register(uniqueEmail("queue"), UserRole.PROFESSIONNEL);
        String plain = publish(seller, text("BMW 320d", "Bon état."));
        String suspect = publish(seller, text("BMW 320d",
                "Je suis à l'étranger, paiement par Western Union, contact sur WhatsApp."));
        JsonNode admin = admin();

        JsonNode page = json(mockMvc.perform(get(ADMIN_LISTINGS).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk()).andReturn());
        assertThat(ids(page)).containsExactly(suspect, plain);
        JsonNode risk = page.get("items").get(0).get("risk");
        assertThat(risk.get("score").asInt()).isEqualTo(55);
        assertThat(risk.get("flagged").asBoolean()).isTrue();
        assertThat(risk.get("reasons").get(0).get("code").asText()).isEqualTo("S3");
        assertThat(risk.get("reasons").get(0).get("text").asText())
                .isEqualTo("Formulation d’arnaque, paiement hors de tout cadre : « Western Union »");
        assertThat(risk.get("reasons").get(2).get("text").asText())
                .isEqualTo("Coordonnées dans le texte : « WhatsApp »");
        assertThat(page.get("items").get(1).get("risk").get("flagged").asBoolean()).isFalse();

        // Oldest first still, when asked.
        assertThat(ids(json(mockMvc.perform(get(ADMIN_LISTINGS).param("sort", "OLDEST")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin))).andReturn()))).containsExactly(plain, suspect);
        assertThat(ids(json(mockMvc.perform(get(ADMIN_LISTINGS).param("flagged", "true")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin))).andReturn()))).containsExactly(suspect);
        assertThat(ids(json(mockMvc.perform(get(ADMIN_LISTINGS).param("flagged", "false")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin))).andReturn()))).containsExactly(plain);
    }

    @Test
    @DisplayName("the price reason reads as a moderator would say it")
    void priceSentence() {
        JsonNode params = objectMapper.valueToTree(Map.of("ratio", 0.41, "median", 1_290_000L, "comparables", 12,
                "currency", "EUR"));
        assertThat(RiskWording.sentence("PRICE_BELOW_MARKET", params))
                .isEqualTo("Prix à 41 % de la médiane de 12 annonces comparables (12 900 €)");
    }

    // ---- helpers --------------------------------------------------------------------------------

    private ListingRiskScorer.Assessment assess(String id) {
        return scorer.assess(UUID.fromString(id)).orElseThrow();
    }

    private ListingRiskScorer.Reason reason(String id, RiskSignal signal) {
        return assess(id).reasons().stream().filter(reason -> reason.signal() == signal).findFirst()
                .orElseThrow(() -> new AssertionError(signal + " not found on " + id + ": " + assess(id)));
    }

    @SuppressWarnings("unchecked")
    private static List<String> checks(ListingRiskScorer.Reason reason) {
        List<String> checks = new ArrayList<>();
        ((List<Map<String, Object>>) reason.params().get("findings")).forEach(f -> checks.add((String) f.get("check")));
        return checks;
    }

    private Integer storedScore(String id) {
        return jdbcTemplate.queryForObject("SELECT score FROM listing_risk WHERE listing_id = ?::uuid", Integer.class, id);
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

    private String publish(JsonNode seller, Map<String, Object> payload) throws Exception {
        String id = objectMapper.readTree(mockMvc.perform(post("/api/v1/listings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(seller))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();
        attachReadyPhoto(id);
        mockMvc.perform(post("/api/v1/listings/" + id + "/publish").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                .andExpect(status().isOk());
        return id;
    }

    private JsonNode admin() throws Exception {
        String email = uniqueEmail("moderator");
        createUser(email, UserRole.ADMIN, UserStatus.ACTIVE);
        return json(postJson("/api/v1/auth/login", Map.of("email", email, "password", "correct-horse-battery")));
    }

    private static List<String> ids(JsonNode page) {
        List<String> ids = new ArrayList<>();
        page.get("items").forEach(item -> ids.add(item.get("listing").get("id").asText()));
        return ids;
    }
}
