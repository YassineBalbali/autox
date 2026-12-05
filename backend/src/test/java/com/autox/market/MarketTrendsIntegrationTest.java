package com.autox.market;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.support.AbstractIntegrationTest;
import com.autox.support.ListingTestFixtures;
import com.autox.user.UserRole;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Tendances du marché against a real PostgreSQL, switched on, with no cache so each question sees
 * the listings as they are. The market is Peugeot 208s at 10 000 € unless said otherwise.
 */
@TestPropertySource(properties = {"autox.market-trends.enabled = true", "autox.market-trends.cache-ttl = PT0S"})
class MarketTrendsIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ListingTestFixtures fixtures;

    private JsonNode seller;
    private ListingTestFixtures.Catalogue catalogue;

    @BeforeEach
    void setUp() throws Exception {
        catalogue = fixtures.ensureCatalogue();
        seller = register(uniqueEmail("trends"), UserRole.PROFESSIONNEL);
    }

    @AfterEach
    void dropTheLedger() {
        jdbcTemplate.execute("DROP TABLE IF EXISTS demo_seed_ledger");
    }

    @Test
    @DisplayName("on, the capabilities say so")
    void capabilities() throws Exception {
        mockMvc.perform(get("/api/v1/market/capabilities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));
    }

    @Test
    @DisplayName("a year's median and quartiles, as percentile_cont gives them; a year under five listings is left out")
    void yearPoints() throws Exception {
        for (long price : new long[] {900_000L, 950_000L, 1_000_000L, 1_050_000L, 1_100_000L}) {
            listing(Map.of("priceAmount", price, "firstRegistrationYear", 2020));
        }
        for (long price : new long[] {1_100_000L, 1_200_000L, 1_300_000L, 1_400_000L, 1_500_000L, 1_600_000L}) {
            listing(Map.of("priceAmount", price, "firstRegistrationYear", 2022));
        }
        for (int i = 0; i < 4; i++) {
            listing(Map.of("firstRegistrationYear", 2018));
        }

        model(null)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=900, public"))
                .andExpect(jsonPath("$.make").value("Peugeot"))
                .andExpect(jsonPath("$.model").value("208"))
                .andExpect(jsonPath("$.listingCount").value(15))
                .andExpect(jsonPath("$.demoCount").value(0))
                .andExpect(jsonPath("$.enough").value(true))
                .andExpect(jsonPath("$.years.length()").value(2))
                .andExpect(jsonPath("$.years[0].year").value(2020))
                .andExpect(jsonPath("$.years[0].count").value(5))
                .andExpect(jsonPath("$.years[0].medianAmount").value(1_000_000))
                .andExpect(jsonPath("$.years[0].lowAmount").value(950_000))
                .andExpect(jsonPath("$.years[0].highAmount").value(1_050_000))
                .andExpect(jsonPath("$.years[1].year").value(2022))
                .andExpect(jsonPath("$.years[1].medianAmount").value(1_350_000))
                .andExpect(jsonPath("$.years[1].lowAmount").value(1_225_000))
                .andExpect(jsonPath("$.years[1].highAmount").value(1_475_000))
                .andExpect(jsonPath("$.histogram").doesNotExist())
                .andExpect(jsonPath("$.minimums.point").value(5))
                .andExpect(jsonPath("$.minimums.histogram").value(20));
    }

    @Test
    @DisplayName("new cars, models typed as text and listings not live are not in a model's prices")
    void population() throws Exception {
        for (int i = 0; i < 5; i++) {
            listing(Map.of("firstRegistrationYear", 2020));
            listing(Map.of("firstRegistrationYear", 2021));
        }
        listing(Map.of("condition", "NEW", "mileageKm", 10, "firstRegistrationYear", 2021, "priceAmount", 9_000_000L));
        String paused = listing(Map.of("firstRegistrationYear", 2021, "priceAmount", 9_000_000L));
        act(paused, "unpublish");
        Map<String, Object> typed = new HashMap<>(ListingTestFixtures.freeTextListingPayload());
        typed.put("makeText", "Peugeot");
        typed.put("modelText", "208");
        create(typed);

        model(null)
                .andExpect(jsonPath("$.listingCount").value(10))
                .andExpect(jsonPath("$.years[1].medianAmount").value(1_000_000));
    }

    @Test
    @DisplayName("a model needs ten listings over two years of five for a page, and the picker lists only those")
    void enough() throws Exception {
        for (int i = 0; i < 9; i++) {
            listing(Map.of("firstRegistrationYear", 2020 + i % 2));
        }
        model(null)
                .andExpect(jsonPath("$.enough").value(false))
                .andExpect(jsonPath("$.years.length()").value(0));
        mockMvc.perform(get("/api/v1/market/models")).andExpect(jsonPath("$.length()").value(0));

        listing(Map.of("firstRegistrationYear", 2021));
        model(null).andExpect(jsonPath("$.enough").value(true));
        mockMvc.perform(get("/api/v1/market/models"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].modelId").value(catalogue.twoOhEight().getId().toString()))
                .andExpect(jsonPath("$[0].make").value("Peugeot"))
                .andExpect(jsonPath("$[0].listingCount").value(10));
    }

    @Test
    @DisplayName("from twenty listings, the spread of prices, every listing in one bar; one fuel narrows everything")
    void histogramAndFuel() throws Exception {
        for (int i = 0; i < 20; i++) {
            listing(Map.of("priceAmount", 800_000L + i * 50_000L, "firstRegistrationYear", 2019 + i % 2));
        }
        for (int i = 0; i < 3; i++) {
            listing(Map.of("fuelType", "DIESEL", "firstRegistrationYear", 2019));
        }

        model(null)
                .andExpect(jsonPath("$.listingCount").value(23))
                .andExpect(jsonPath("$.histogram[0].fromAmount").doesNotExist())
                .andExpect(jsonPath("$.fuels[0].code").value("PETROL"))
                .andExpect(jsonPath("$.fuels[0].count").value(20))
                .andExpect(jsonPath("$.fuels[1].code").value("DIESEL"))
                .andExpect(jsonPath("$.fuels[1].count").value(3));
        JsonNode trend = json(model(null).andReturn());
        int counted = 0;
        for (JsonNode bin : trend.get("histogram")) {
            counted += bin.get("count").asInt();
        }
        org.assertj.core.api.Assertions.assertThat(counted).isEqualTo(23);
        // Open at the top: no upper end is sent.
        org.assertj.core.api.Assertions.assertThat(trend.get("histogram").get(trend.get("histogram").size() - 1).has("toAmount"))
                .isFalse();

        model("DIESEL")
                .andExpect(jsonPath("$.fuel").value("DIESEL"))
                .andExpect(jsonPath("$.listingCount").value(3))
                .andExpect(jsonPath("$.enough").value(false))
                .andExpect(jsonPath("$.histogram").doesNotExist())
                // The fuels to choose from stay the model's.
                .andExpect(jsonPath("$.fuels.length()").value(2));
    }

    @Test
    @DisplayName("the overview counts live sale listings by fuel and body type, the small ones as « Autres »")
    void overview() throws Exception {
        for (int i = 0; i < 4; i++) {
            listing(Map.of("bodyType", "HATCHBACK"));
        }
        listing(Map.of("fuelType", "ELECTRIC", "bodyType", "SUV"));

        mockMvc.perform(get("/api/v1/market/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.listingCount").value(5))
                .andExpect(jsonPath("$.sharesShown").value(false))
                .andExpect(jsonPath("$.fuels[0].code").value("PETROL"))
                .andExpect(jsonPath("$.fuels[0].count").value(4))
                .andExpect(jsonPath("$.fuels[1].code").value("OTHER"))
                .andExpect(jsonPath("$.fuels[1].count").value(1))
                .andExpect(jsonPath("$.bodyTypes[0].code").value("HATCHBACK"))
                .andExpect(jsonPath("$.minimums.shares").value(30));
        mockMvc.perform(get("/api/v1/market/overview").param("makeId", catalogue.bmw().getId().toString()))
                .andExpect(jsonPath("$.listingCount").value(0));
    }

    @Test
    @DisplayName("listings in the demo seed's ledger are counted as demo")
    void demo() throws Exception {
        String seeded = null;
        for (int i = 0; i < 5; i++) {
            seeded = listing(Map.of("firstRegistrationYear", 2020));
        }
        jdbcTemplate.execute("""
                CREATE TABLE demo_seed_ledger (
                    entity_type VARCHAR(20) NOT NULL,
                    entity_id   UUID        NOT NULL,
                    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
                    PRIMARY KEY (entity_type, entity_id))""");
        jdbcTemplate.update("INSERT INTO demo_seed_ledger (entity_type, entity_id) VALUES ('LISTING', ?::uuid)", seeded);

        model(null).andExpect(jsonPath("$.demoCount").value(1));
        mockMvc.perform(get("/api/v1/market/overview")).andExpect(jsonPath("$.demoCount").value(1));
    }

    @Test
    @DisplayName("an unknown model or make is 404")
    void unknown() throws Exception {
        mockMvc.perform(get("/api/v1/market/models/" + UUID.randomUUID())).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/market/overview").param("makeId", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound());
    }

    private ResultActions model(String fuel) throws Exception {
        var request = get("/api/v1/market/models/" + catalogue.twoOhEight().getId());
        return mockMvc.perform(fuel == null ? request : request.param("fuel", fuel));
    }

    private String listing(Map<String, Object> overrides) throws Exception {
        Map<String, Object> payload = new HashMap<>(ListingTestFixtures.freeTextListingPayload());
        payload.remove("makeText");
        payload.remove("modelText");
        payload.put("makeId", catalogue.peugeot().getId().toString());
        payload.put("modelId", catalogue.twoOhEight().getId().toString());
        payload.put("title", "Peugeot 208");
        payload.put("fuelType", "PETROL");
        payload.put("powerHp", 100);
        payload.put("firstRegistrationYear", 2020);
        payload.put("mileageKm", 40_000);
        payload.put("priceAmount", 1_000_000L);
        payload.putAll(overrides);
        return create(payload);
    }

    private String create(Map<String, Object> payload) throws Exception {
        String body = mockMvc.perform(post("/api/v1/listings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(seller))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = objectMapper.readTree(body).get("id").asText();
        attachReadyPhoto(id);
        act(id, "publish");
        return id;
    }

    private void act(String listingId, String action) throws Exception {
        mockMvc.perform(post("/api/v1/listings/" + listingId + "/" + action)
                        .header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                .andExpect(status().isOk());
    }
}
