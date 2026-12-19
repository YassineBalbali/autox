package com.autox.favourite;

import com.autox.api.error.ApiException;
import com.autox.search.ListingSearchRepository;
import io.swagger.v3.oas.annotations.media.Schema;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A signed-in person's favourites, {@code favourite}: 200 at most, the newest kept (as on a
 * device). Every change locks the account's row first, so two devices merging at once are
 * serialised, as saved searches' limit is.
 */
@Service
public class FavouriteStore {

    /** The devices' own limit (the web's {@code FAVOURITES_LIMIT}, the app's {@code favouritesLimit}). */
    public static final int LIMIT = 200;

    private static final RowMapper<Favourite> ROW = (rs, row) -> new Favourite(rs.getObject("listing_id", UUID.class),
            rs.getTimestamp("saved_at").toInstant(), rs.getLong("saved_price_amount"), rs.getString("saved_currency_code"));

    private final NamedParameterJdbcTemplate jdbc;

    public FavouriteStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Schema(name = "AccountFavourite", description = "A listing the signed-in person follows: when, and at what price.")
    public record Favourite(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID listingId,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant savedAt,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "Minor units, as listing prices") long savedPriceAmount,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String savedCurrencyCode) {
    }

    /** One device favourite to merge: its date and, when the device kept it, the price it was saved at. */
    @Schema(name = "FavouriteMergeItem")
    public record MergeItem(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID listingId, Instant savedAt,
                            Long savedPriceAmount, String savedCurrencyCode) {
    }

    /** Newest first. */
    @Transactional(readOnly = true)
    public List<Favourite> of(UUID userId) {
        return jdbc.query("""
                SELECT listing_id, saved_at, saved_price_amount, saved_currency_code
                  FROM favourite WHERE user_id = :user ORDER BY saved_at DESC, listing_id""",
                new MapSqlParameterSource("user", userId), ROW);
    }

    /**
     * Follows a listing at its current price; idempotent. A listing that is not online is 404. Past
     * {@link #LIMIT}, the oldest goes.
     */
    @Transactional
    public Favourite add(UUID userId, UUID listingId) {
        lock(userId);
        int added = jdbc.update("""
                INSERT INTO favourite (user_id, listing_id, saved_price_amount, saved_currency_code)
                SELECT :user, l.id, l.price_amount, l.price_currency_code
                  FROM listing l WHERE l.id = :listing AND %s
                ON CONFLICT (user_id, listing_id) DO NOTHING""".formatted(ListingSearchRepository.visible("l")),
                new MapSqlParameterSource("user", userId).addValue("listing", listingId));
        List<Favourite> found = jdbc.query("""
                SELECT listing_id, saved_at, saved_price_amount, saved_currency_code
                  FROM favourite WHERE user_id = :user AND listing_id = :listing""",
                new MapSqlParameterSource("user", userId).addValue("listing", listingId), ROW);
        if (found.isEmpty()) {
            throw ApiException.notFound("Listing");
        }
        if (added > 0) {
            trim(userId);
        }
        return found.getFirst();
    }

    @Transactional
    public void remove(UUID userId, UUID listingId) {
        jdbc.update("DELETE FROM favourite WHERE user_id = :user AND listing_id = :listing",
                new MapSqlParameterSource("user", userId).addValue("listing", listingId));
    }

    /**
     * At sign-in: the device's favourites join the account's. A union by listing; for one on both
     * sides the earlier date is kept, with its price; then the newest {@link #LIMIT}. A listing
     * that no longer exists at all is skipped; one that is merely offline is kept, as on the device.
     * The price is the device's when it kept one in the listing's currency, otherwise the listing's
     * own. Idempotent.
     */
    @Transactional
    public List<Favourite> merge(UUID userId, List<MergeItem> items, Instant now) {
        lock(userId);
        Map<UUID, MergeItem> unique = new LinkedHashMap<>();
        for (MergeItem item : items) {
            if (item.listingId() != null) {
                unique.merge(item.listingId(), item, (a, b) -> earlier(a, b, now));
            }
        }
        for (MergeItem item : unique.values()) {
            Instant savedAt = item.savedAt() == null || item.savedAt().isAfter(now) ? now : item.savedAt();
            jdbc.update("""
                    INSERT INTO favourite (user_id, listing_id, saved_at, saved_price_amount, saved_currency_code)
                    SELECT :user, l.id, :savedAt,
                           CASE WHEN CAST(:price AS bigint) IS NOT NULL AND CAST(:currency AS varchar) = l.price_currency_code
                                THEN CAST(:price AS bigint) ELSE l.price_amount END,
                           l.price_currency_code
                      FROM listing l WHERE l.id = :listing AND l.deleted_at IS NULL
                    ON CONFLICT (user_id, listing_id) DO UPDATE
                          SET saved_price_amount = CASE WHEN EXCLUDED.saved_at < favourite.saved_at
                                                        THEN EXCLUDED.saved_price_amount ELSE favourite.saved_price_amount END,
                              saved_at = LEAST(favourite.saved_at, EXCLUDED.saved_at)""",
                    new MapSqlParameterSource("user", userId).addValue("listing", item.listingId())
                            .addValue("savedAt", Timestamp.from(savedAt))
                            .addValue("price", item.savedPriceAmount(), Types.BIGINT)
                            .addValue("currency", item.savedCurrencyCode(), Types.VARCHAR));
        }
        trim(userId);
        return of(userId);
    }

    private void lock(UUID userId) {
        List<UUID> found = jdbc.queryForList("SELECT id FROM app_user WHERE id = :user AND deleted_at IS NULL FOR UPDATE",
                new MapSqlParameterSource("user", userId), UUID.class);
        if (found.isEmpty()) {
            throw ApiException.notFound("User");
        }
    }

    private void trim(UUID userId) {
        jdbc.update("""
                DELETE FROM favourite f
                 WHERE f.user_id = :user
                   AND f.listing_id NOT IN (SELECT listing_id FROM favourite WHERE user_id = :user
                                             ORDER BY saved_at DESC, listing_id LIMIT :limit)""",
                new MapSqlParameterSource("user", userId).addValue("limit", LIMIT));
    }

    private static MergeItem earlier(MergeItem a, MergeItem b, Instant now) {
        Instant first = a.savedAt() == null ? now : a.savedAt();
        Instant second = b.savedAt() == null ? now : b.savedAt();
        return second.isBefore(first) ? b : a;
    }
}
