package com.autox.market;

import com.autox.search.ListingSearchRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The listings the trends are computed from. Read-only, nothing stored: every figure is computed
 * when asked, as the price indicator's are, then cached for a while by {@link MarketTrends}.
 */
@Repository
class MarketTrendsRepository {

    /**
     * The price indicator's population (docs/price-indicator.md), without its narrowing to one
     * engine and one mileage band: live, for sale, used, not damaged, a catalogue model, in euros.
     */
    private static final String PRICED = ListingSearchRepository.visible("l") + """
               AND l.offer_type = 'SALE'
               AND l.vehicle_condition <> 'NEW'
               AND NOT l.damaged
               AND l.model_id IS NOT NULL
               AND l.price_currency_code = 'EUR'
            """;

    private final NamedParameterJdbcTemplate jdbc;

    MarketTrendsRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    record Named(UUID makeId, String make, UUID modelId, String model) {
    }

    record PricedListing(int year, String fuel, long priceAmount, boolean demo) {
    }

    record Category(String fuel, String bodyType, int count, int demoCount) {
    }

    Optional<Named> model(UUID modelId) {
        return jdbc.query("""
                SELECT mk.id AS make_id, mk.name AS make, mo.id AS model_id, mo.name AS model
                  FROM vehicle_model mo JOIN vehicle_make mk ON mk.id = mo.make_id
                 WHERE mo.id = :model
                """, new MapSqlParameterSource("model", modelId),
                (rs, i) -> new Named(rs.getObject("make_id", UUID.class), rs.getString("make"),
                        rs.getObject("model_id", UUID.class), rs.getString("model")))
                .stream().findFirst();
    }

    boolean makeExists(UUID makeId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM vehicle_make WHERE id = :make)",
                new MapSqlParameterSource("make", makeId), Boolean.class));
    }

    /** The model's listings in the population, with their year, fuel and price. */
    List<PricedListing> priced(UUID modelId) {
        return jdbc.query("""
                SELECT l.first_registration_year AS year, l.fuel_type, l.price_amount, %s AS demo
                  FROM listing l
                 WHERE l.model_id = :model AND %s
                """.formatted(demo(), PRICED), new MapSqlParameterSource("model", modelId),
                (rs, i) -> new PricedListing(rs.getInt("year"), rs.getString("fuel_type"),
                        rs.getLong("price_amount"), rs.getBoolean("demo")));
    }

    /**
     * The models with a page: at least {@code minimum} listings in the population, and at least
     * {@code minimumYears} years each with {@code minimumPerYear} of them. By make, then model.
     */
    List<MarketModel> modelsWithPages(int minimum, int minimumYears, int minimumPerYear) {
        return jdbc.query("""
                WITH per_year AS (
                    SELECT l.model_id, l.first_registration_year, count(*) AS listings
                      FROM listing l
                     WHERE %s
                     GROUP BY l.model_id, l.first_registration_year)
                SELECT mk.id AS make_id, mk.name AS make, mo.id AS model_id, mo.name AS model,
                       sum(py.listings) AS listings
                  FROM per_year py
                  JOIN vehicle_model mo ON mo.id = py.model_id
                  JOIN vehicle_make mk ON mk.id = mo.make_id
                 GROUP BY mk.id, mk.name, mo.id, mo.name
                HAVING sum(py.listings) >= :minimum
                   AND count(*) FILTER (WHERE py.listings >= :perYear) >= :years
                 ORDER BY mk.name, mo.name
                """.formatted(PRICED), new MapSqlParameterSource()
                        .addValue("minimum", minimum)
                        .addValue("years", minimumYears)
                        .addValue("perYear", minimumPerYear),
                (rs, i) -> new MarketModel(rs.getObject("make_id", UUID.class), rs.getString("make"),
                        rs.getObject("model_id", UUID.class), rs.getString("model"), rs.getInt("listings")));
    }

    /**
     * Live sale listings by fuel and body type, every make or one: all of them, new and damaged
     * cars included, since this is what is on sale rather than a price.
     */
    List<Category> categories(UUID makeId) {
        MapSqlParameterSource parameters = new MapSqlParameterSource("make", makeId);
        return jdbc.query("""
                SELECT l.fuel_type, l.body_type, count(*) AS listings, count(*) FILTER (WHERE %s) AS demo
                  FROM listing l
                 WHERE %s
                   AND l.offer_type = 'SALE'
                   AND (CAST(:make AS uuid) IS NULL OR l.make_id = :make)
                 GROUP BY l.fuel_type, l.body_type
                """.formatted(demo(), ListingSearchRepository.visible("l")), parameters,
                (rs, i) -> new Category(rs.getString("fuel_type"), rs.getString("body_type"),
                        rs.getInt("listings"), rs.getInt("demo")));
    }

    /**
     * Whether the listing {@code l} is the demo seed's, as SQL. The ledger exists only where the
     * seed has run (the admin dashboard reads it the same way); elsewhere nothing is demo.
     */
    private String demo() {
        Boolean ledger = jdbc.getJdbcTemplate().queryForObject(
                "SELECT to_regclass('public.demo_seed_ledger') IS NOT NULL", Boolean.class);
        return Boolean.TRUE.equals(ledger)
                ? "EXISTS (SELECT 1 FROM demo_seed_ledger d WHERE d.entity_type = 'LISTING' AND d.entity_id = l.id)"
                : "FALSE";
    }
}
