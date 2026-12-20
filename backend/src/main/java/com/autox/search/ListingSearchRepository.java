package com.autox.search;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Public search, written as SQL.
 *
 * <p>Not JPA. Three reasons, in order of weight:
 * <ul>
 *   <li>The keyset predicate is a <b>row comparison</b> — {@code (published_at, id) < (?, ?)} —
 *       which PostgreSQL turns into a single index-only scan. Expressed as JPQL's
 *       {@code a < ? OR (a = ? AND b < ?)} the planner handles it far less well, and this is
 *       the hot path of the whole product.</li>
 *   <li>Search returns a projection, not entities. Loading managed entities to copy six
 *       columns out of each would be wasted work and a dirty-checking cost on a read path.</li>
 *   <li>Which index is used actually matters here, and SQL is where that is decided.</li>
 * </ul>
 *
 * <p>Every value is bound as a parameter; no filter value is ever concatenated into the
 * statement. The only string interpolation is of sort columns and comparison operators that
 * come from {@link SearchSort}, which is an enum.
 */
@Repository
public class ListingSearchRepository {

    /**
     * The visibility predicate, matching the partial indexes from the schema work so the
     * planner can use them. The expiry check is additional: the sweeper runs every ten
     * minutes, and a listing must not be publicly visible in the gap.
     */
    private static final String VISIBLE = visible("l");

    /**
     * {@link #VISIBLE} for a listing table under another alias: {@link MarketPrice}'s
     * comparables, and whether the listing a conversation is about is still online.
     *
     * <p>A suspended seller's listings are out of it, and that is all a suspension does to them:
     * nothing is written to the listing, so lifting it brings every one of them back as it was.
     */
    public static String visible(String alias) {
        return """
                %1$s.status = 'ACTIVE'
                  AND %1$s.moderation_status <> 'REJECTED'
                  AND %1$s.deleted_at IS NULL
                  AND (%1$s.expires_at IS NULL OR %1$s.expires_at > now())
                  AND NOT EXISTS (SELECT 1 FROM app_user listing_seller
                                   WHERE listing_seller.id = %1$s.seller_id
                                     AND listing_seller.status = 'SUSPENDED')
                """.formatted(alias);
    }

    /**
     * "Neuf": condition new, sold by a professional. The one definition the search, the /neuf
     * page's counts and the "Neuf / Occasion" filter share; {@code Listing.isSoldNew} is its
     * mirror for a single listing. A subquery rather than the seller join, so the count, which
     * leaves that join out, can use it too. A private seller's "new" car, from before the rule
     * was enforced, is used here.
     */
    public static String soldNew(String alias) {
        return """
                (%1$s.vehicle_condition = 'NEW'
                 AND EXISTS (SELECT 1 FROM app_user new_car_seller
                              WHERE new_car_seller.id = %1$s.seller_id
                                AND new_car_seller.role = 'PROFESSIONNEL'))""".formatted(alias);
    }

    static final String SELECT = """
            SELECT l.id,
                   l.title,
                   l.price_amount,
                   l.price_currency_code,
                   l.price_negotiable,
                   l.first_registration_year,
                   l.first_registration_month,
                   l.mileage_km,
                   l.fuel_type,
                   l.gearbox,
                   l.body_type,
                   l.drivetrain,
                   l.power_hp,
                   l.vehicle_condition,
                   l.damaged,
                   l.damage_types,
                   l.damage_running,
                   l.damage_description,
                   l.offer_type,
                   l.leasing_type,
                   l.leasing_monthly,
                   l.leasing_first_payment,
                   l.leasing_duration_months,
                   l.leasing_mileage_per_year,
                   l.leasing_option_price,
                   l.leasing_total_cost,
                   l.published_at,
                   l.country_code,
                   COALESCE(gp.city, l.city)               AS city,
                   COALESCE(gp.postal_code, l.postal_code) AS postal_code,
                   COALESCE(mk.name, l.make_text)          AS make_name,
                   COALESCE(mo.name, l.model_text)         AS model_name,
                   l.version_text,
                   u.id                                    AS seller_id,
                   u.display_name                          AS seller_name,
                   u.role                                  AS seller_role,
                   (u.role = 'PROFESSIONNEL' AND EXISTS (SELECT 1 FROM pro_profile vp
                     WHERE vp.user_id = u.id AND vp.verification_status = 'APPROVED')) AS seller_verified
              FROM listing l
              JOIN app_user u ON u.id = l.seller_id
              LEFT JOIN vehicle_make mk  ON mk.id = l.make_id
              LEFT JOIN vehicle_model mo ON mo.id = l.model_id
              LEFT JOIN geo_place gp     ON gp.id = l.geo_place_id
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public ListingSearchRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** These listings, those live, as result rows; in no particular order. */
    public List<SearchRow> liveByIds(java.util.Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.query(SELECT + " WHERE l.id IN (:ids) AND " + visible("l"),
                new MapSqlParameterSource("ids", ids), ListingSearchRepository::mapRow);
    }

    public List<SearchRow> search(ListingSearchCriteria criteria, SearchSort sort, SearchCursor cursor, int limit) {
        MapSqlParameterSource parameters = new MapSqlParameterSource();
        StringBuilder sql = new StringBuilder(SELECT).append(marketJoin(criteria)).append(" WHERE ").append(VISIBLE);

        appendFilters(criteria, sql, parameters);
        appendKeyset(sort, cursor, sql, parameters);

        sql.append(" ORDER BY ").append(sort.orderByClause())
                .append(" LIMIT :limit");
        parameters.addValue("limit", limit);

        return jdbc.query(sql.toString(), parameters, ListingSearchRepository::mapRow);
    }

    /**
     * How many listings match, counted no further than {@code cap + 1}.
     *
     * <p>The bound is the point. An unbounded {@code COUNT(*)} over an arbitrary filter
     * combination scans every matching row, so its cost grows with the catalogue and the
     * broadest searches — no filters at all — are the most expensive. Counting inside a
     * {@code LIMIT} stops the scan at the cap: the work is bounded by a constant however
     * large the table becomes, and a buyer is no worse off being told "more than 10 000"
     * than "37 412".
     *
     * <p>One past the cap is fetched so the caller can tell "exactly the cap" from "more".
     * The seller join is omitted — nothing filters on it — but the catalogue and place
     * joins stay, because the make, model and location filters read through them.
     */
    public int countUpTo(ListingSearchCriteria criteria, int cap) {
        MapSqlParameterSource parameters = new MapSqlParameterSource();
        StringBuilder sql = countableMatches(criteria, parameters);
        sql.append(" LIMIT :limit) bounded");
        parameters.addValue("limit", cap + 1);

        Integer count = jdbc.queryForObject(sql.toString(), parameters, Integer.class);
        return count == null ? 0 : count;
    }

    /**
     * The catalogue makes among the listings these filters match, with how many each: by
     * {@link #appendFilters} and {@link #VISIBLE}, as the search, so a make's count is what the
     * search lists once that make is added. Makes typed as free text are left out: the search
     * finds them by name, which a catalogue make of the same name would also match, and a count
     * is only shown where it is exact.
     */
    public List<com.autox.search.dto.MakeMatchCount> makeCounts(ListingSearchCriteria criteria) {
        MapSqlParameterSource parameters = new MapSqlParameterSource();
        StringBuilder sql = new StringBuilder("""
                SELECT mk.slug, mk.name, count(*) AS listings
                  FROM listing l
                  JOIN vehicle_make mk       ON mk.id = l.make_id
                  LEFT JOIN vehicle_model mo ON mo.id = l.model_id
                  LEFT JOIN geo_place gp     ON gp.id = l.geo_place_id
                """).append(marketJoin(criteria)).append(" WHERE ").append(VISIBLE);
        appendFilters(criteria, sql, parameters);
        sql.append(" GROUP BY mk.slug, mk.name ORDER BY listings DESC, mk.name");
        return jdbc.query(sql.toString(), parameters, (rs, index) -> new com.autox.search.dto.MakeMatchCount(
                rs.getString("slug"), rs.getString("name"), rs.getLong("listings")));
    }

    private StringBuilder countableMatches(ListingSearchCriteria criteria, MapSqlParameterSource parameters) {
        StringBuilder sql = new StringBuilder("""
                SELECT count(*) FROM (
                    SELECT 1
                      FROM listing l
                      LEFT JOIN vehicle_make mk  ON mk.id = l.make_id
                      LEFT JOIN vehicle_model mo ON mo.id = l.model_id
                      LEFT JOIN geo_place gp     ON gp.id = l.geo_place_id
                    """).append(marketJoin(criteria)).append(" WHERE ").append(VISIBLE);
        appendFilters(criteria, sql, parameters);
        return sql;
    }

    /**
     * What is new in a saved search, by the very filters {@link #search} applies: same visibility,
     * same {@code appendFilters}. So an alert holds nothing the results page would not show, and a
     * new filter reaches alerts by itself. The rest is only "new": published after {@code since},
     * not the searcher's own, and not already sent for this search.
     *
     * @param sentFor the saved search whose sent listings to leave out, or {@code null}
     */
    public List<SearchRow> publishedSince(ListingSearchCriteria criteria, SearchSort sort, Instant since,
                                          UUID excludedSeller, UUID sentFor, int limit) {
        MapSqlParameterSource parameters = new MapSqlParameterSource();
        StringBuilder sql = new StringBuilder(SELECT).append(marketJoin(criteria)).append(" WHERE ").append(VISIBLE);
        appendFilters(criteria, sql, parameters);
        appendNew(since, excludedSeller, sentFor, sql, parameters);
        sql.append(" ORDER BY ").append(sort.orderByClause()).append(" LIMIT :limit");
        parameters.addValue("limit", limit);
        return jdbc.query(sql.toString(), parameters, ListingSearchRepository::mapRow);
    }

    /** How many {@link #publishedSince} would find, counted no further than {@code cap + 1}. */
    public int countPublishedSince(ListingSearchCriteria criteria, Instant since, UUID excludedSeller, UUID sentFor,
                                   int cap) {
        MapSqlParameterSource parameters = new MapSqlParameterSource();
        StringBuilder sql = countableMatches(criteria, parameters);
        appendNew(since, excludedSeller, sentFor, sql, parameters);
        sql.append(" LIMIT :limit) bounded");
        parameters.addValue("limit", cap + 1);
        Integer count = jdbc.queryForObject(sql.toString(), parameters, Integer.class);
        return count == null ? 0 : count;
    }

    private static void appendNew(Instant since, UUID excludedSeller, UUID sentFor, StringBuilder sql,
                                  MapSqlParameterSource parameters) {
        sql.append(" AND l.published_at > :since AND l.seller_id <> :excludedSeller");
        parameters.addValue("since", Timestamp.from(since));
        parameters.addValue("excludedSeller", excludedSeller);
        if (sentFor != null) {
            sql.append(" AND NOT EXISTS (SELECT 1 FROM saved_search_sent sent"
                    + " WHERE sent.saved_search_id = :sentFor AND sent.listing_id = l.id)");
            parameters.addValue("sentFor", sentFor);
        }
    }

    /** The statement the search would run, for diagnostics and plan checks. */
    public String explain(ListingSearchCriteria criteria, SearchSort sort, SearchCursor cursor, int limit) {
        MapSqlParameterSource parameters = new MapSqlParameterSource();
        StringBuilder sql = new StringBuilder(SELECT).append(marketJoin(criteria)).append(" WHERE ").append(VISIBLE);
        appendFilters(criteria, sql, parameters);
        appendKeyset(sort, cursor, sql, parameters);
        sql.append(" ORDER BY ").append(sort.orderByClause()).append(" LIMIT :limit");
        parameters.addValue("limit", limit);

        return jdbc.query("EXPLAIN (ANALYZE, COSTS OFF, TIMING OFF, SUMMARY OFF) " + sql, parameters,
                (ResultSet rs) -> {
                    StringBuilder plan = new StringBuilder();
                    while (rs.next()) {
                        plan.append(rs.getString(1)).append('\n');
                    }
                    return plan.toString();
                });
    }

    /**
     * What an unfiltered search for this offer matches, as a predicate on a listing aliased {@code l}:
     * the visibility rule and the search's defaults (sales or leasing, damaged vehicles left out).
     *
     * <p>Built by {@link #appendFilters} itself, not restated, so that a count shown next to the
     * search — a dealer's page and its directory card — is the number the search then lists, and
     * stays so when a default changes. A dealer's page said 36 listings over a list of 35 when it
     * counted with {@link #visible} alone: the damaged one was counted and not listed.
     */
    public static String unfilteredMatch(com.autox.listing.OfferType offer) {
        MapSqlParameterSource parameters = new MapSqlParameterSource();
        StringBuilder sql = new StringBuilder("(").append(VISIBLE);
        appendFilters(ListingSearchCriteria.unfiltered(offer), sql, parameters);
        if (parameters.getParameterNames().length > 0) {
            // A default that binds a value cannot be inlined into another statement as it is.
            throw new IllegalStateException("The unfiltered search binds parameters: " + sql);
        }
        return sql.append(")").toString();
    }

    private static void appendFilters(ListingSearchCriteria criteria, StringBuilder sql, MapSqlParameterSource parameters) {
        if (criteria.makeId() != null) {
            sql.append(" AND l.make_id = :makeId");
            parameters.addValue("makeId", criteria.makeId());
        }
        if (criteria.modelId() != null) {
            sql.append(" AND l.model_id = :modelId");
            parameters.addValue("modelId", criteria.modelId());
        }
        // Matches the displayed name whether it came from the catalogue or from free text.
        if (hasText(criteria.make())) {
            sql.append(" AND COALESCE(mk.name, l.make_text) ILIKE :make");
            parameters.addValue("make", criteria.make().trim());
        }
        if (hasText(criteria.model())) {
            sql.append(" AND COALESCE(mo.name, l.model_text) ILIKE :model");
            parameters.addValue("model", criteria.model().trim());
        }

        // The stored estimate (V30): an unknown class is NULL and an unclassified one 6, so neither passes.
        if (criteria.critAirMax() != null) {
            sql.append(" AND l.crit_air <= :critAirMax");
            parameters.addValue("critAirMax", criteria.critAirMax());
        }

        if (criteria.sellerId() != null) {
            sql.append(" AND l.seller_id = :sellerId");
            parameters.addValue("sellerId", criteria.sellerId());
        }

        appendFreeText(criteria.q(), sql, parameters);

        if (criteria.yearFrom() != null) {
            sql.append(" AND l.first_registration_year >= :yearFrom");
            parameters.addValue("yearFrom", criteria.yearFrom());
        }
        if (criteria.yearTo() != null) {
            sql.append(" AND l.first_registration_year <= :yearTo");
            parameters.addValue("yearTo", criteria.yearTo());
        }

        if (criteria.priceMin() != null) {
            sql.append(" AND l.price_amount >= :priceMin");
            parameters.addValue("priceMin", criteria.priceMin());
        }
        if (criteria.priceMax() != null) {
            sql.append(" AND l.price_amount <= :priceMax");
            parameters.addValue("priceMax", criteria.priceMax());
        }
        if (hasText(criteria.currency())) {
            sql.append(" AND l.price_currency_code = :currency");
            parameters.addValue("currency", criteria.currency().toUpperCase(Locale.ROOT));
        }

        if (criteria.mileageMin() != null) {
            sql.append(" AND l.mileage_km >= :mileageMin");
            parameters.addValue("mileageMin", criteria.mileageMin());
        }
        if (criteria.mileageMax() != null) {
            sql.append(" AND l.mileage_km <= :mileageMax");
            parameters.addValue("mileageMax", criteria.mileageMax());
        }

        appendEnumFilter(sql, parameters, "fuel_type", "fuelType", criteria.fuelType());
        appendEnumFilter(sql, parameters, "gearbox", "gearbox", criteria.gearbox());
        appendEnumFilter(sql, parameters, "body_type", "bodyType", criteria.bodyType());
        appendEnumFilter(sql, parameters, "drivetrain", "drivetrain", criteria.drivetrain());
        appendConditionFilter(sql, criteria.condition());

        // A search is for sales or for leasing offers, never both, and leaving it out means sales.
        if (criteria.offer() == com.autox.listing.OfferType.LEASING) {
            sql.append(" AND l.offer_type = 'LEASING'");
            appendEnumFilter(sql, parameters, "leasing_type", "leasingType", criteria.leasingType());
            appendBound(sql, parameters, "l.leasing_monthly >=", "monthlyMin", criteria.monthlyMin());
            appendBound(sql, parameters, "l.leasing_monthly <=", "monthlyMax", criteria.monthlyMax());
            appendBound(sql, parameters, "l.leasing_duration_months >=", "durationMin", criteria.durationMin());
            appendBound(sql, parameters, "l.leasing_duration_months <=", "durationMax", criteria.durationMax());
            appendBound(sql, parameters, "l.leasing_mileage_per_year >=", "allowanceMin", criteria.mileageAllowanceMin());
            appendBound(sql, parameters, "l.leasing_mileage_per_year <=", "allowanceMax", criteria.mileageAllowanceMax());
        } else {
            sql.append(" AND l.offer_type = 'SALE'");
        }

        // On the server, not left to each client: leaving it out excludes damaged vehicles.
        DamageFilter damage = criteria.damage() == null ? DamageFilter.UNDAMAGED : criteria.damage();
        if (damage == DamageFilter.UNDAMAGED) {
            sql.append(" AND NOT l.damaged");
        } else if (damage == DamageFilter.DAMAGED_ONLY) {
            sql.append(" AND l.damaged");
        }

        if (hasText(criteria.countryCode())) {
            sql.append(" AND l.country_code = :countryCode");
            parameters.addValue("countryCode", criteria.countryCode().toUpperCase(Locale.ROOT));
        }
        if (hasText(criteria.location())) {
            // Unaccent is not installed, so this matches what the seller typed. Exact-prefix
            // on the postal code, contains on the city.
            sql.append(" AND (COALESCE(gp.city, l.city) ILIKE :locationLike"
                    + " OR COALESCE(gp.postal_code, l.postal_code) LIKE :locationPrefix)");
            parameters.addValue("locationLike", "%" + criteria.location().trim() + "%");
            parameters.addValue("locationPrefix", criteria.location().trim() + "%");
        }

        if (filtersOnPriceLevel(criteria)) {
            sql.append(" AND ").append(MarketPrice.LEVEL).append(" IN (:priceLevels)");
            parameters.addValue("priceLevels", criteria.priceLevel().stream().map(Enum::name).toList());
        }

        if (criteria.hasBoundingBox()) {
            sql.append(" AND l.latitude BETWEEN :latMin AND :latMax"
                    + " AND l.longitude BETWEEN :lonMin AND :lonMax");
            parameters.addValue("latMin", criteria.latMin());
            parameters.addValue("latMax", criteria.latMax());
            parameters.addValue("lonMin", criteria.lonMin());
            parameters.addValue("lonMax", criteria.lonMax());
        }
    }

    /** More words than this are ignored: each one is another four-column comparison per row. */
    private static final int MAX_TERMS = 6;

    /**
     * One AND-ed clause per word, each matching the title, make, model or version.
     *
     * <p>The user's text is bound, never concatenated — the only thing interpolated is
     * the parameter name, {@code q0}…{@code q5}, which is built here from a counter. And
     * the LIKE wildcards in it are escaped: unescaped, a search for {@code %} would match
     * every listing and one for {@code 100%} would match "1000 km", because to LIKE a
     * percent sign means "anything".
     *
     * <p>This is a substring scan, not an index lookup. It runs over the rows the other
     * filters and the visibility predicate have already narrowed, which is fine at the
     * size of catalogue this serves today; a trigram index, or a search engine, is the
     * answer when it is not, and nothing here would have to change shape for either.
     */
    private static void appendFreeText(String q, StringBuilder sql, MapSqlParameterSource parameters) {
        if (!hasText(q)) {
            return;
        }
        String[] words = q.trim().split("\\s+");
        for (int index = 0; index < Math.min(words.length, MAX_TERMS); index++) {
            String name = "q" + index;
            sql.append(" AND (l.title ILIKE :").append(name).append(" ESCAPE '\\'")
                    .append(" OR COALESCE(mk.name, l.make_text) ILIKE :").append(name).append(" ESCAPE '\\'")
                    .append(" OR COALESCE(mo.name, l.model_text) ILIKE :").append(name).append(" ESCAPE '\\'")
                    .append(" OR l.version_text ILIKE :").append(name).append(" ESCAPE '\\')");
            parameters.addValue(name, "%" + escapeLike(words[index]) + "%");
        }
    }

    /** Makes {@code %}, {@code _} and the escape character itself match literally. */
    static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** Neuf, occasion, or both, which is no filter: by {@link #soldNew}, not the bare column. */
    private static void appendConditionFilter(StringBuilder sql, List<com.autox.listing.VehicleCondition> values) {
        if (values == null || values.isEmpty()) {
            return;
        }
        boolean wantsNew = values.contains(com.autox.listing.VehicleCondition.NEW);
        boolean wantsUsed = values.contains(com.autox.listing.VehicleCondition.USED);
        if (wantsNew && !wantsUsed) {
            sql.append(" AND ").append(soldNew("l"));
        } else if (wantsUsed && !wantsNew) {
            sql.append(" AND NOT ").append(soldNew("l"));
        }
    }

    private static <E extends Enum<E>> void appendEnumFilter(StringBuilder sql, MapSqlParameterSource parameters,
                                                             String column, String name, List<E> values) {
        if (values == null || values.isEmpty()) {
            return;
        }
        List<String> names = new ArrayList<>(values.size());
        values.forEach(value -> names.add(value.name()));
        sql.append(" AND l.").append(column).append(" IN (:").append(name).append(")");
        parameters.addValue(name, names);
    }

    /**
     * The keyset predicate, as a row comparison so PostgreSQL can satisfy it from the index
     * rather than filtering. This is what makes page 500 cost the same as page 1.
     */
    private static void appendKeyset(SearchSort sort, SearchCursor cursor,
                                     StringBuilder sql, MapSqlParameterSource parameters) {
        if (cursor == null) {
            return;
        }
        sql.append(" AND (").append(sort.column()).append(", l.id) ")
                .append(sort.keysetComparator())
                .append(" (:cursorValue, :cursorId)");
        parameters.addValue("cursorValue", cursor.typedSortValue());
        parameters.addValue("cursorId", cursor.id());
    }

    /**
     * The comparables join, only when the price level is filtered on: it is the one costly
     * part of the indicator, and a search that does not ask for it should not pay for it.
     * The levels of the rows returned are read separately, for the page alone.
     */
    private static String marketJoin(ListingSearchCriteria criteria) {
        return filtersOnPriceLevel(criteria) ? MarketPrice.LATERAL : "";
    }

    private static boolean filtersOnPriceLevel(ListingSearchCriteria criteria) {
        return criteria.priceLevel() != null && !criteria.priceLevel().isEmpty();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    static SearchRow mapRow(ResultSet rs, int rowNumber) throws SQLException {
        Timestamp publishedAt = rs.getTimestamp("published_at");
        return new SearchRow(
                rs.getObject("id", UUID.class),
                rs.getString("title"),
                rs.getLong("price_amount"),
                rs.getString("price_currency_code"),
                rs.getBoolean("price_negotiable"),
                rs.getShort("first_registration_year"),
                (Integer) rs.getObject("first_registration_month"),
                rs.getInt("mileage_km"),
                rs.getString("fuel_type"),
                rs.getString("gearbox"),
                rs.getString("body_type"),
                rs.getString("drivetrain"),
                (Integer) rs.getObject("power_hp"),
                rs.getString("vehicle_condition"),
                publishedAt == null ? null : publishedAt.toInstant(),
                rs.getString("country_code"),
                rs.getString("city"),
                rs.getString("postal_code"),
                rs.getString("make_name"),
                rs.getString("model_name"),
                rs.getString("version_text"),
                rs.getObject("seller_id", UUID.class),
                rs.getString("seller_name"),
                rs.getString("seller_role"),
                rs.getBoolean("seller_verified"),
                damageOf(rs),
                leasingOf(rs));
    }

    private static void appendBound(StringBuilder sql, MapSqlParameterSource parameters, String comparison,
                                    String name, Number value) {
        if (value != null) {
            sql.append(" AND ").append(comparison).append(" :").append(name);
            parameters.addValue(name, value);
        }
    }

    private static com.autox.listing.dto.LeasingView leasingOf(java.sql.ResultSet rs) throws java.sql.SQLException {
        if (!"LEASING".equals(rs.getString("offer_type"))) {
            return null;
        }
        return new com.autox.listing.dto.LeasingView(
                com.autox.listing.LeasingType.valueOf(rs.getString("leasing_type")),
                rs.getLong("leasing_monthly"),
                rs.getLong("leasing_first_payment"),
                rs.getInt("leasing_duration_months"),
                rs.getInt("leasing_mileage_per_year"),
                (Long) rs.getObject("leasing_option_price"),
                rs.getLong("leasing_total_cost"));
    }

    private static com.autox.listing.dto.DamageView damageOf(java.sql.ResultSet rs) throws java.sql.SQLException {
        boolean damaged = rs.getBoolean("damaged");
        return com.autox.listing.dto.DamageView.of(damaged,
                damaged ? (String[]) rs.getArray("damage_types").getArray() : null,
                (Boolean) rs.getObject("damage_running"),
                rs.getString("damage_description"));
    }

    /** One search result, straight from the projection. */
    public record SearchRow(
            UUID id,
            String title,
            long priceAmount,
            String currencyCode,
            boolean priceNegotiable,
            short firstRegistrationYear,
            Integer firstRegistrationMonth,
            int mileageKm,
            String fuelType,
            String gearbox,
            String bodyType,
            String drivetrain,
            Integer powerHp,
            String condition,
            Instant publishedAt,
            String countryCode,
            String city,
            String postalCode,
            String make,
            String model,
            String version,
            UUID sellerId,
            String sellerName,
            String sellerRole,
            /** « Pro vérifié par AutoX »: a professional an administrator has approved. */
            boolean sellerVerified,
            com.autox.listing.dto.DamageView damage,
            com.autox.listing.dto.LeasingView leasing) {
    }

    /**
     * Cover images for a page of results, in one query rather than one per row: each listing's
     * first <em>confirmed</em> photo, as {@code ListingImageRepository#findCoversByListings} has it.
     * Not "position 0": a failed upload keeps its place in the order, so a seller whose first
     * attempt was refused has the photo that worked at position 1 and nothing ready at 0.
     */
    public Map<UUID, Map<String, CoverVariant>> findCoverImages(List<UUID> listingIds) {
        if (listingIds.isEmpty()) {
            return Map.of();
        }

        String sql = """
                SELECT i.listing_id, v.variant, v.storage_key, v.width, v.height
                  FROM listing_image i
                  JOIN listing_image_variant v ON v.image_id = i.id
                 WHERE i.listing_id IN (:ids)
                   AND i.status = 'READY'
                   AND i.position = (SELECT min(j.position) FROM listing_image j
                                      WHERE j.listing_id = i.listing_id
                                        AND j.status = 'READY')
                """;

        Map<UUID, Map<String, CoverVariant>> covers = new java.util.HashMap<>();
        jdbc.query(sql, new MapSqlParameterSource("ids", listingIds), rs -> {
            UUID listingId = rs.getObject("listing_id", UUID.class);
            covers.computeIfAbsent(listingId, key -> new java.util.LinkedHashMap<>())
                    .put(rs.getString("variant"), new CoverVariant(
                            rs.getString("storage_key"), rs.getInt("width"), rs.getInt("height")));
        });
        return covers;
    }

    public record CoverVariant(String storageKey, int width, int height) {
    }

    /**
     * How many confirmed photos each listing on a page has, in one query. A listing with none
     * is absent from the map. Served by {@code ix_listing_image_listing}.
     */
    public Map<UUID, Integer> countPhotos(List<UUID> listingIds) {
        if (listingIds.isEmpty()) {
            return Map.of();
        }

        String sql = """
                SELECT listing_id, count(*) AS photos
                  FROM listing_image
                 WHERE listing_id IN (:ids)
                   AND status = 'READY'
                 GROUP BY listing_id
                """;

        Map<UUID, Integer> counts = new java.util.HashMap<>();
        jdbc.query(sql, new MapSqlParameterSource("ids", listingIds), rs -> {
            counts.put(rs.getObject("listing_id", UUID.class), rs.getInt("photos"));
        });
        return counts;
    }
}
