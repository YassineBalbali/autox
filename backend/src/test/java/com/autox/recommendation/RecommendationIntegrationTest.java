package com.autox.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.privacy.DataRetentionSweeper;
import com.autox.support.AbstractIntegrationTest;
import com.autox.support.ListingTestFixtures;
import com.autox.user.UserRole;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

/** « Pour vous » through the API (docs/features-plan.md, section 6), switch on. */
@TestPropertySource(properties = "autox.recommendations.enabled = true")
class RecommendationIntegrationTest extends AbstractIntegrationTest {

    @Autowired DataRetentionSweeper sweeper;

    JsonNode seller;
    JsonNode buyer;

    @BeforeEach
    void setUp() throws Exception {
        seller = register(uniqueEmail("reco-seller"), UserRole.PROFESSIONNEL);
        buyer = register(uniqueEmail("reco-buyer"), UserRole.PARTICULIER);
        jdbcTemplate.update("DELETE FROM recommendation_click_day");
    }

    @Test
    @DisplayName("the capabilities say « Pour vous » is on, without an account")
    void capabilities() throws Exception {
        mockMvc.perform(get("/api/v1/listings/recommendations/capabilities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));
    }

    @Test
    @DisplayName("close cars with their reason: never a seed, nothing not live, two per model, one per seller's car")
    void recommends() throws Exception {
        String seed = listing(Map.of());
        List<String> sameModel = new ArrayList<>();
        for (int year : new int[] {2017, 2018, 2020}) {
            sameModel.add(listing(Map.of("firstRegistrationYear", year)));
        }
        String audi = listing(Map.of("makeText", "Audi", "modelText", "A4", "title", "Audi A4 TDI"));
        String copy = copyOf(audi);
        String mercedes = listing(Map.of("makeText", "Mercedes-Benz", "modelText", "Classe C", "title", "C 220 d",
                "priceAmount", 1950000L));
        String draft = draft(Map.of("makeText", "Volvo", "modelText", "S60", "title", "Volvo S60"));
        String van = listing(Map.of("makeText", "Citroën", "modelText", "Jumpy", "title", "Jumpy",
                "bodyType", "VAN", "priceAmount", 3500000L, "firstRegistrationYear", 2012));

        JsonNode cards = recommend(null, List.of(seed), List.of()).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString().transform(this::json).get("listings");
        List<String> ids = new ArrayList<>();
        cards.forEach(card -> ids.add(card.get("listing").get("id").asText()));
        assertThat(ids).hasSizeBetween(3, 12)
                .doesNotContain(seed, draft, van)
                .contains(mercedes);
        assertThat(ids.stream().filter(sameModel::contains)).hasSize(2);
        assertThat(ids.stream().filter(id -> id.equals(audi) || id.equals(copy))).hasSize(1);
        cards.forEach(card -> {
            assertThat(card.get("becauseListingId").asText()).isEqualTo(seed);
            assertThat(card.get("reason").asText()).isEqualTo("Comme la BMW 3 Series que vous avez aimée");
        });

        JsonNode again = recommend(null, List.of(seed), List.of()).andReturn().getResponse().getContentAsString()
                .transform(this::json).get("listings");
        assertThat(again.toString()).as("deterministic").isEqualTo(cards.toString());

        recommend(null, List.of(), List.of(seed))
                .andExpect(jsonPath("$.listings[0].reason").value("Proche de la BMW 3 Series que vous avez consultée"));
    }

    @Test
    @DisplayName("never the requester's own listings; fewer than three is none")
    void ownAndTooFew() throws Exception {
        String seed = listing(Map.of());
        listing(Map.of("firstRegistrationYear", 2017));
        listing(Map.of("firstRegistrationYear", 2018));
        String audi = listing(Map.of("makeText", "Audi", "modelText", "A4", "title", "Audi A4 TDI"));
        recommend(seller, List.of(seed), List.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.listings.length()").value(0));
        recommend(buyer, List.of(seed), List.of()).andExpect(jsonPath("$.listings.length()").value(3));

        jdbcTemplate.update("UPDATE listing SET status = 'PAUSED' WHERE id = ?::uuid", audi);
        recommend(buyer, List.of(seed), List.of()) // two left: none
                .andExpect(jsonPath("$.listings.length()").value(0));
        recommend(null, List.of(), List.of()).andExpect(jsonPath("$.listings.length()").value(0));
    }

    @Test
    @DisplayName("clicks: one counter per day and kind of card, kept thirteen months")
    void clicks() throws Exception {
        click("FOR_YOU").andExpect(status().isNoContent());
        click("FOR_YOU").andExpect(status().isNoContent());
        click("SIMILAR").andExpect(status().isNoContent());
        click("ELSEWHERE").andExpect(status().isBadRequest());
        assertThat(jdbcTemplate.queryForList("SELECT surface || ' ' || clicks FROM recommendation_click_day ORDER BY 1",
                String.class)).containsExactly("FOR_YOU 2", "SIMILAR 1");
        assertThat(jdbcTemplate.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_name = 'recommendation_click_day' ORDER BY 1", String.class))
                .as("nothing about the person").containsExactly("clicks", "day", "surface");

        jdbcTemplate.update("INSERT INTO recommendation_click_day (day, surface, clicks) VALUES (current_date - 400, 'FOR_YOU', 5)");
        sweeper.apply(Instant.now());
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM recommendation_click_day", Integer.class)).isEqualTo(2);
    }

    private ResultActions recommend(JsonNode who, List<String> favourites, List<String> viewed) throws Exception {
        var request = post("/api/v1/listings/recommendations").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("favourites", favourites, "viewed", viewed)));
        if (who != null) {
            request.header(HttpHeaders.AUTHORIZATION, bearer(who));
        }
        return mockMvc.perform(request);
    }

    private ResultActions click(String surface) throws Exception {
        return mockMvc.perform(post("/api/v1/listings/recommendations/clicks").contentType(MediaType.APPLICATION_JSON)
                .content("{\"surface\":\"" + surface + "\"}"));
    }

    private JsonNode json(String body) {
        try {
            return objectMapper.readTree(body);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String draft(Map<String, Object> overrides) throws Exception {
        Map<String, Object> payload = new HashMap<>(ListingTestFixtures.freeTextListingPayload());
        payload.putAll(overrides);
        String body = mockMvc.perform(post("/api/v1/listings").header(HttpHeaders.AUTHORIZATION, bearer(seller))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json(body).get("id").asText();
    }

    private String listing(Map<String, Object> overrides) throws Exception {
        String id = draft(overrides);
        attachReadyPhoto(id);
        mockMvc.perform(post("/api/v1/listings/" + id + "/publish").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                .andExpect(status().isOk());
        return id;
    }

    /** The same car again from the same seller, straight in the table. */
    private String copyOf(String listing) {
        List<String> columns = jdbcTemplate.queryForList("""
                SELECT column_name FROM information_schema.columns
                 WHERE table_name = 'listing' AND column_name <> 'id' AND is_generated = 'NEVER'
                   AND identity_generation IS NULL""", String.class);
        String list = String.join(", ", columns);
        return jdbcTemplate.queryForObject("INSERT INTO listing (id, " + list + ") SELECT gen_random_uuid(), " + list
                + " FROM listing WHERE id = ?::uuid RETURNING id::text", String.class, listing);
    }
}
