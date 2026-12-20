package com.autox.recommendation;

import com.autox.search.ListingLabel;
import com.autox.search.ListingSearchRepository;
import com.autox.search.SimilarListings;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * « Pour vous » (docs/features-plan.md, section 6): listings close to what a person kept or looked
 * at, from the ids their device sends. Stateless: nothing is read about the person and nothing is
 * kept. Candidates come from SQL, the score from {@link Scoring}.
 */
@Component
public class Recommender {

    /** At most this many favourites and views are read, the most recent: the plan's 50 and 20. */
    public static final int MAX_FAVOURITES = 50;
    public static final int MAX_VIEWED = 20;

    /** At most this many candidates are scored. */
    static final int MAX_CANDIDATES = 300;

    /** A candidate of another model may be priced this far from a seed of its body type. */
    static final double PRICE_SPAN = 0.30;

    private static final String FEATURES = """
            l.id, l.seller_id, l.title, l.version_text, l.body_type, l.fuel_type, l.gearbox, l.price_amount,
            l.price_currency_code, l.first_registration_year, l.mileage_km, l.power_hp,
            COALESCE(mk.name, l.make_text) AS make_name, COALESCE(mo.name, l.model_text) AS model_name,
            COALESCE(l.make_id::text, lower(btrim(l.make_text))) AS make_key,
            COALESCE(l.model_id::text, lower(btrim(l.make_text)) || '/' || lower(btrim(l.model_text))) AS model_key,
            l.model_id, l.damaged, %s AS car
            """.formatted(SimilarListings.sameCar("l"));

    private static final String JOINS = """
              LEFT JOIN vehicle_make mk ON mk.id = l.make_id
              LEFT JOIN vehicle_model mo ON mo.id = l.model_id
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public Recommender(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** One recommendation: the listing, and the seed that gave its score. */
    public record Pick(UUID listingId, UUID becauseId, String becauseLabel, boolean becauseFavourite, double score) {
    }

    /**
     * The recommendations for these ids, best first: three to twelve, or none.
     *
     * @param requester the signed-in person, whose own listings are never recommended; null signed out
     */
    @Transactional(readOnly = true)
    public List<Pick> recommend(List<UUID> favourites, List<UUID> viewed, UUID requester) {
        List<UUID> favouriteIds = distinct(favourites, MAX_FAVOURITES);
        List<UUID> viewedIds = distinct(viewed, MAX_VIEWED);
        Map<UUID, Seeded> found = seeds(union(favouriteIds, viewedIds));
        List<Scoring.Features> favouriteSeeds = ordered(favouriteIds, found);
        List<Scoring.Features> viewedSeeds = ordered(viewedIds, found);
        List<Scoring.Seed> seeds = Scoring.seeds(favouriteSeeds, viewedSeeds);
        if (seeds.isEmpty()) {
            return List.of();
        }
        List<Seeded> seedRows = seeds.stream().map(seed -> found.get(seed.listing().id())).toList();
        List<Scoring.Features> candidates = candidates(seedRows, requester);
        return Scoring.select(candidates, seeds).stream()
                .map(chosen -> new Pick(chosen.candidate().id(), chosen.because().listing().id(),
                        chosen.because().listing().label(), chosen.because().role() == Scoring.Role.FAVOURITE,
                        chosen.score()))
                .toList();
    }

    /** A seed as read: its features, and what the candidates' SQL needs of it. */
    record Seeded(Scoring.Features features, UUID modelId, String body, long price, String currency, String car,
                  boolean damaged) {
    }

    /** The seeds, whatever their status: a sold car still says what the person was looking for. Sales in euros only. */
    private Map<UUID, Seeded> seeds(List<UUID> ids) {
        Map<UUID, Seeded> found = new HashMap<>();
        if (ids.isEmpty()) {
            return found;
        }
        jdbc.query("SELECT " + FEATURES + " FROM listing l " + JOINS + """
                 WHERE l.id IN (:ids) AND l.deleted_at IS NULL AND l.offer_type = 'SALE'
                   AND l.price_currency_code = 'EUR'""",
                new MapSqlParameterSource("ids", ids), rs -> {
                    Scoring.Features features = features(rs);
                    found.put(features.id(), new Seeded(features, rs.getObject("model_id", UUID.class),
                            rs.getString("body_type"), rs.getLong("price_amount"), rs.getString("price_currency_code"),
                            rs.getString("car"), rs.getBoolean("damaged")));
                });
        return found;
    }

    /**
     * Live sales in euros sharing a catalogue model with a seed, or its body type within
     * {@link #PRICE_SPAN} of its price. Never a seed, a copy of a seed's car, nor the requester's
     * own; one card per seller's identical cars, the newest.
     */
    private List<Scoring.Features> candidates(List<Seeded> seeds, UUID requester) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("seeds", seeds.stream().map(seed -> seed.features().id()).toList())
                .addValue("cars", seeds.stream().map(Seeded::car).toList())
                .addValue("limit", MAX_CANDIDATES);
        List<String> matches = new ArrayList<>();
        List<UUID> models = seeds.stream().map(Seeded::modelId).filter(java.util.Objects::nonNull).distinct().toList();
        if (!models.isEmpty()) {
            params.addValue("models", models);
            matches.add("l.model_id IN (:models)");
        }
        int index = 0;
        for (Seeded seed : seeds) {
            if (seed.body() == null) {
                continue;
            }
            params.addValue("body" + index, seed.body())
                    .addValue("low" + index, Math.round(seed.price() * (1 - PRICE_SPAN)))
                    .addValue("high" + index, Math.round(seed.price() * (1 + PRICE_SPAN)));
            matches.add("(l.body_type = :body%1$d AND l.price_amount BETWEEN :low%1$d AND :high%1$d)".formatted(index));
            index++;
        }
        if (matches.isEmpty()) {
            return List.of();
        }
        // A damaged car only for someone who looked at one, as the similar listings do.
        String damaged = seeds.stream().anyMatch(Seeded::damaged) ? "" : "AND NOT l.damaged";
        String own = "";
        if (requester != null) {
            params.addValue("requester", requester);
            own = "AND l.seller_id <> :requester";
        }
        String sql = """
                SELECT * FROM (
                    SELECT DISTINCT ON (car) * FROM (
                        SELECT %1$s, l.published_at FROM listing l %2$s
                         WHERE %3$s
                           AND l.offer_type = 'SALE' AND l.price_currency_code = 'EUR'
                           AND l.id NOT IN (:seeds) %4$s %6$s
                           AND (%5$s)
                    ) matched
                     WHERE car NOT IN (:cars)
                     ORDER BY car, published_at DESC, id
                ) one_per_car
                 ORDER BY published_at DESC, id
                 LIMIT :limit""".formatted(FEATURES, JOINS, ListingSearchRepository.visible("l"), own,
                String.join(" OR ", matches), damaged);
        return jdbc.query(sql, params, (rs, row) -> features(rs));
    }

    private static Scoring.Features features(ResultSet rs) throws SQLException {
        int horsepower = rs.getInt("power_hp");
        Integer power = rs.wasNull() || horsepower == 0 ? null : horsepower;
        return new Scoring.Features(
                rs.getObject("id", UUID.class),
                rs.getString("make_key"),
                rs.getString("model_key"),
                ListingLabel.of(rs.getString("make_name"), rs.getString("model_name"), null, rs.getString("title")),
                rs.getString("body_type"),
                rs.getString("fuel_type"),
                rs.getString("gearbox"),
                rs.getLong("price_amount"),
                rs.getInt("first_registration_year"),
                rs.getInt("mileage_km"),
                power);
    }

    private static List<UUID> distinct(List<UUID> ids, int limit) {
        Set<UUID> kept = new LinkedHashSet<>();
        for (UUID id : ids == null ? List.<UUID>of() : ids) {
            if (id != null && kept.size() < limit) {
                kept.add(id);
            }
        }
        return List.copyOf(kept);
    }

    private static List<UUID> union(List<UUID> a, List<UUID> b) {
        Set<UUID> all = new LinkedHashSet<>(a);
        all.addAll(b);
        return List.copyOf(all);
    }

    private static List<Scoring.Features> ordered(List<UUID> ids, Map<UUID, Seeded> found) {
        return ids.stream().map(found::get).filter(java.util.Objects::nonNull).map(Seeded::features).toList();
    }
}
