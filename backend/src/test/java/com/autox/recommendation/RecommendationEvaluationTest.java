package com.autox.recommendation;

import static org.assertj.core.api.Assertions.assertThat;

import com.autox.demo.DemoSetForMeasurement;
import com.autox.support.AbstractIntegrationTest;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * How good « Pour vous » is, measured on the demo set (docs/features-plan.md 6.5): buyer profiles
 * written before the scoring existed (src/test/resources/recommendations), each with what that
 * buyer would call relevant. The rule against two baselines: the newest listings, and the newest
 * of the seeds' own models.
 *
 * <p>Precision@5: the share of the first five cards shown that are relevant, averaged over the
 * profiles that get a row. Coverage: the profiles that get a row (three cards or more), and the
 * share of live listings recommended to at least one profile. Figures printed as « EVAL » lines for
 * the plan.
 */
class RecommendationEvaluationTest extends AbstractIntegrationTest {

    static final int AT = 5;

    @Autowired DemoSetForMeasurement demoSet;
    @Autowired Recommender recommender;

    record Seed(String role, String make, String model, int year, String fuel) {
    }

    record Relevant(Set<String> bodies, Set<String> fuels, Long priceMin, Long priceMax) {
        boolean matches(Card card) {
            return (bodies == null || bodies.contains(card.body()))
                    && (fuels == null || fuels.stream().anyMatch(fuel -> fuelMatches(fuel, card.fuel())))
                    && (priceMin == null || card.euros() >= priceMin)
                    && (priceMax == null || card.euros() <= priceMax);
        }
    }

    /**
     * The profiles say « HYBRID » for a hybrid, which the catalogue splits in two: either counts. Found
     * on the first tuning run, before the held-out set was run.
     */
    static boolean fuelMatches(String wanted, String fuel) {
        return "HYBRID".equals(wanted) ? "HYBRID_PETROL".equals(fuel) || "HYBRID_DIESEL".equals(fuel)
                : wanted.equals(fuel);
    }

    record Profile(String name, String intent, List<Seed> seeds, List<Relevant> relevant, boolean mixed) {
        boolean relevant(Card card) {
            return relevant.stream().anyMatch(criterion -> criterion.matches(card));
        }
    }

    record Profiles(String about, List<Profile> profiles) {
    }

    record Card(UUID id, String body, String fuel, long euros, UUID modelId) {
    }

    /** One method's result on a set: mean precision@5 over the profiles shown, profiles shown, listings reached. */
    record Figures(String method, double precision, int shown, int profiles, double reach, double mixedPrecision) {
        String line(String set) {
            return "EVAL %s %-12s precision@5 %.2f (mixed %.2f), rows %d/%d, listings reached %.0f %%".formatted(
                    set, method, precision, mixedPrecision, shown, profiles, 100 * reach);
        }
    }

    @BeforeEach
    @AfterEach
    void emptyCatalogue() {
        cleaner.truncateTransactionalTables();
        jdbcTemplate.update("DELETE FROM vehicle_trim");
        jdbcTemplate.update("DELETE FROM vehicle_model");
        jdbcTemplate.update("DELETE FROM vehicle_make");
    }

    @Test
    @DisplayName("the tuning profiles: the rule beats both baselines, and is no worse than the same model on mixed tastes")
    void tuning() throws IOException {
        demoSet.seed();
        List<Figures> figures = evaluate("tuning", load("profiles-tuning.json"));
        Figures rule = figures.get(0);
        Figures newest = figures.get(1);
        Figures sameModel = figures.get(2);
        assertThat(rule.shown()).as("profiles with a row").isGreaterThanOrEqualTo(rule.profiles() * 4 / 5);
        assertThat(rule.precision()).as("rule vs newest").isGreaterThan(newest.precision() + 0.2);
        assertThat(rule.precision()).as("rule vs same model").isGreaterThan(sameModel.precision());
        assertThat(rule.mixedPrecision()).as("rule vs same model on mixed profiles")
                .isGreaterThanOrEqualTo(sameModel.mixedPrecision());
    }

    /** Run once the weights were final; its figures are in the plan whatever they are. */
    @Test
    @DisplayName("the held-out profiles, measured as the rule stands")
    void heldOut() throws IOException {
        demoSet.seed();
        List<Figures> figures = evaluate("held-out", load("profiles-held-out.json"));
        assertThat(figures.get(0).precision()).as("rule vs newest").isGreaterThan(figures.get(1).precision());
    }

    private List<Figures> evaluate(String set, Profiles profiles) {
        Map<UUID, Card> live = liveCards();
        List<Figures> figures = new ArrayList<>();
        for (String method : List.of("rule", "newest", "same-model")) {
            double precisionSum = 0;
            double mixedSum = 0;
            int shown = 0;
            int mixedShown = 0;
            Set<UUID> reached = new HashSet<>();
            for (Profile profile : profiles.profiles()) {
                List<UUID> favourites = new ArrayList<>();
                List<UUID> viewed = new ArrayList<>();
                for (Seed seed : profile.seeds()) {
                    UUID id = resolve(seed);
                    if ("rule".equals(method)) {
                        Card card = live.get(id);
                        System.out.printf("EVAL %s seed %s: %s %s %s/%s/%d%n", set, profile.name(), seed.model(),
                                seed.year(), card.body(), card.fuel(), card.euros());
                    }
                    ("FAVOURITE".equals(seed.role()) ? favourites : viewed).add(id);
                }
                List<UUID> cards = switch (method) {
                    case "rule" -> recommender.recommend(favourites, viewed, null).stream()
                            .map(Recommender.Pick::listingId).toList();
                    case "newest" -> newest(union(favourites, viewed), null);
                    default -> newest(union(favourites, viewed), seedModels(union(favourites, viewed)));
                };
                List<UUID> top = cards.subList(0, Math.min(AT, cards.size()));
                reached.addAll(cards);
                if (cards.size() < Scoring.MIN_SHOWN) {
                    System.out.printf("EVAL %s %s %s: no row%n", set, method, profile.name());
                    continue;
                }
                long hits = top.stream().map(live::get).filter(profile::relevant).count();
                double precision = (double) hits / top.size();
                precisionSum += precision;
                shown++;
                if (profile.mixed()) {
                    mixedSum += precision;
                    mixedShown++;
                }
                System.out.printf("EVAL %s %s %s: %d/%d %s%n", set, method, profile.name(), hits, top.size(),
                        top.stream().map(id -> describe(live.get(id), profile)).collect(Collectors.joining(", ")));
            }
            Figures result = new Figures(method, shown == 0 ? 0 : precisionSum / shown, shown,
                    profiles.profiles().size(), (double) reached.size() / live.size(),
                    mixedShown == 0 ? 0 : mixedSum / mixedShown);
            System.out.println(result.line(set));
            figures.add(result);
        }
        return figures;
    }

    private String describe(Card card, Profile profile) {
        return "%s/%s/%d%s".formatted(card.body(), card.fuel(), card.euros(), profile.relevant(card) ? "" : "✗");
    }

    /**
     * The demo listing of that make and model nearest in year, then of that fuel, then the middle one
     * by price: a typical car of that model and year. (The cheapest, first used, made every seed an
     * outlier; changed on the first tuning run, before the held-out set was run.) Never a damaged
     * one, which no profile describes.
     */
    private UUID resolve(Seed seed) {
        List<UUID> found = jdbcTemplate.queryForList("""
                WITH matched AS (
                SELECT l.id, l.price_amount,
                       abs(l.first_registration_year - ?) AS years,
                       (l.fuel_type = ? OR (? = 'HYBRID' AND l.fuel_type IN ('HYBRID_PETROL', 'HYBRID_DIESEL'))) AS fuel
                  FROM listing l
                  JOIN vehicle_make mk ON mk.id = l.make_id
                  JOIN vehicle_model mo ON mo.id = l.model_id
                 WHERE mk.slug = ? AND mo.slug = ? AND l.offer_type = 'SALE' AND l.status = 'ACTIVE'
                   AND NOT l.damaged),
                best AS (
                SELECT * FROM matched
                 WHERE (years, NOT fuel) = (SELECT years, NOT fuel FROM matched ORDER BY years, NOT fuel LIMIT 1))
                SELECT id FROM best ORDER BY price_amount, id
                OFFSET (SELECT (count(*) - 1) / 2 FROM best) LIMIT 1""", UUID.class, seed.year(),
                String.valueOf(seed.fuel()), String.valueOf(seed.fuel()), seed.make(), seed.model());
        assertThat(found).as("a demo listing for %s", seed).hasSize(1);
        return found.get(0);
    }

    private Map<UUID, Card> liveCards() {
        return jdbcTemplate.query("""
                SELECT id, body_type, fuel_type, price_amount, model_id FROM listing
                 WHERE status = 'ACTIVE' AND offer_type = 'SALE' AND price_currency_code = 'EUR'""",
                (rs, row) -> new Card(rs.getObject("id", UUID.class), rs.getString("body_type"),
                        rs.getString("fuel_type"), rs.getLong("price_amount") / 100, rs.getObject("model_id", UUID.class)))
                .stream().collect(Collectors.toMap(Card::id, card -> card));
    }

    private List<UUID> seedModels(List<UUID> seeds) {
        return jdbcTemplate.queryForList("SELECT DISTINCT model_id FROM listing WHERE id IN (%s)".formatted(
                seeds.stream().map(id -> "'" + id + "'").collect(Collectors.joining(","))), UUID.class);
    }

    /** The baselines: the newest live sales, of these models when given, never a seed. */
    private List<UUID> newest(List<UUID> seeds, List<UUID> models) {
        String exclude = seeds.stream().map(id -> "'" + id + "'").collect(Collectors.joining(","));
        String ofModels = models == null ? "" : " AND model_id IN (%s)".formatted(
                models.stream().map(id -> "'" + id + "'").collect(Collectors.joining(",")));
        return jdbcTemplate.queryForList("""
                SELECT id FROM listing
                 WHERE status = 'ACTIVE' AND offer_type = 'SALE' AND price_currency_code = 'EUR'
                   AND id NOT IN (%s)%s
                 ORDER BY published_at DESC, id LIMIT %d""".formatted(exclude, ofModels, Scoring.MAX_SHOWN),
                UUID.class);
    }

    private static List<UUID> union(List<UUID> a, List<UUID> b) {
        Set<UUID> all = new LinkedHashSet<>(a);
        all.addAll(b);
        return List.copyOf(all);
    }

    private static Profiles load(String name) throws IOException {
        try (InputStream in = RecommendationEvaluationTest.class.getResourceAsStream("/recommendations/" + name)) {
            return new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                    .readValue(in, Profiles.class);
        }
    }
}
