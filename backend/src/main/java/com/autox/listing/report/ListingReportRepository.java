package com.autox.listing.report;

import com.autox.common.UuidV7;
import com.autox.search.ListingSearchRepository;
import com.autox.user.UserRole;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Listing reports, in plain SQL like the message reports. */
@Repository
public class ListingReportRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ListingReportRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The listing's seller, if the public can see it now; empty otherwise. */
    public Optional<UUID> visibleListingSeller(UUID listingId) {
        return jdbc.query("SELECT l.seller_id FROM listing l WHERE l.id = :id AND " + ListingSearchRepository.visible("l"),
                new MapSqlParameterSource("id", listingId),
                (rs, row) -> rs.getObject(1, UUID.class)).stream().findFirst();
    }

    /** Files a report. False when this person has already reported this listing. */
    public boolean insert(UUID listingId, UUID reporterId, ListingReportReason reason, String note, Instant now) {
        return jdbc.update("""
                INSERT INTO listing_report (id, listing_id, reporter_id, reason, note, created_at, good_faith,
                                            trusted_flagger)
                     VALUES (:id, :listing, :reporter, :reason, :note, :now, TRUE,
                             (SELECT trusted_flagger FROM app_user WHERE id = :reporter))
                ON CONFLICT (listing_id, reporter_id) DO NOTHING
                """, new MapSqlParameterSource("id", UuidV7.generate())
                .addValue("listing", listingId).addValue("reporter", reporterId)
                .addValue("reason", reason.name()).addValue("note", note).addValue("now", Timestamp.from(now))) == 1;
    }

    /** A notice from someone not signed in, once its address is confirmed. False when that address already reported it. */
    public boolean insertNotice(UUID listingId, String name, String email, ListingReportReason reason, String note,
                                Instant now) {
        return jdbc.update("""
                INSERT INTO listing_report (id, listing_id, reporter_name, reporter_email, reason, note, created_at,
                                            good_faith)
                     VALUES (:id, :listing, :name, :email, :reason, :note, :now, TRUE)
                ON CONFLICT DO NOTHING
                """, new MapSqlParameterSource("id", UuidV7.generate()).addValue("listing", listingId)
                .addValue("name", name).addValue("email", email).addValue("reason", reason.name())
                .addValue("note", note).addValue("now", Timestamp.from(now))) == 1;
    }

    /** A notice waiting for its address to be confirmed. */
    public void insertPending(UUID listingId, String name, String email, ListingReportReason reason, String note,
                              String tokenHash, Instant now, Instant expiresAt) {
        jdbc.update("""
                INSERT INTO pending_notice (id, listing_id, reporter_name, reporter_email, reason, note, token_hash,
                                            created_at, expires_at)
                     VALUES (:id, :listing, :name, :email, :reason, :note, :hash, :now, :expires)
                """, new MapSqlParameterSource("id", UuidV7.generate()).addValue("listing", listingId)
                .addValue("name", name).addValue("email", email).addValue("reason", reason.name())
                .addValue("note", note).addValue("hash", tokenHash).addValue("now", Timestamp.from(now))
                .addValue("expires", Timestamp.from(expiresAt)));
    }

    /** The waiting notice a link opens, and removes it: a link works once. Empty when expired or unknown. */
    public Optional<Pending> takePending(String tokenHash, Instant now) {
        return jdbc.query("""
                DELETE FROM pending_notice WHERE token_hash = :hash AND expires_at > :now
                RETURNING listing_id, reporter_name, reporter_email, reason, note
                """, new MapSqlParameterSource("hash", tokenHash).addValue("now", Timestamp.from(now)),
                (rs, n) -> new Pending(rs.getObject("listing_id", UUID.class), rs.getString("reporter_name"),
                        rs.getString("reporter_email"), ListingReportReason.valueOf(rs.getString("reason")),
                        rs.getString("note"))).stream().findFirst();
    }

    public record Pending(UUID listingId, String name, String email, ListingReportReason reason, String note) {
    }

    public boolean reportedBy(UUID listingId, UUID reporterId) {
        Boolean reported = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM listing_report WHERE listing_id = :listing AND reporter_id = :reporter)",
                new MapSqlParameterSource("listing", listingId).addValue("reporter", reporterId), Boolean.class);
        return Boolean.TRUE.equals(reported);
    }

    /** Open reports, oldest first, with the listing as it is now and how many open reports it has. */
    public List<Row> open(int limit, long offset) {
        return jdbc.query("""
                SELECT r.id, r.reason, r.note, r.created_at, r.listing_id,
                       l.title, l.status, l.price_amount, l.price_currency_code, l.leasing_monthly,
                       s.id AS seller_id, s.display_name AS seller_name, s.role AS seller_role,
                       u.id AS reporter_id, u.display_name AS reporter_name, u.role AS reporter_role,
                       r.reporter_name AS notifier_name, r.reporter_email AS notifier_email, r.good_faith,
                       (SELECT count(*) FROM listing_report o WHERE o.listing_id = r.listing_id AND o.resolution IS NULL)
                           AS open_on_listing
                  FROM listing_report r
                  JOIN listing l ON l.id = r.listing_id
                  JOIN app_user s ON s.id = l.seller_id
                  LEFT JOIN app_user u ON u.id = r.reporter_id
                 WHERE r.resolution IS NULL
                 ORDER BY r.created_at, r.id
                 LIMIT :limit OFFSET :offset
                """, new MapSqlParameterSource("limit", limit).addValue("offset", offset),
                (rs, row) -> new Row(
                        rs.getObject("id", UUID.class),
                        ListingReportReason.valueOf(rs.getString("reason")),
                        rs.getString("note"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getObject("listing_id", UUID.class),
                        rs.getString("title"),
                        rs.getString("status"),
                        rs.getLong("price_amount"),
                        rs.getString("price_currency_code"),
                        rs.getObject("leasing_monthly", Long.class),
                        new Party(rs.getObject("seller_id", UUID.class), rs.getString("seller_name"),
                                UserRole.valueOf(rs.getString("seller_role"))),
                        rs.getObject("reporter_id", UUID.class) == null ? null
                                : new Party(rs.getObject("reporter_id", UUID.class), rs.getString("reporter_name"),
                                        UserRole.valueOf(rs.getString("reporter_role"))),
                        rs.getString("notifier_name"),
                        rs.getString("notifier_email"),
                        rs.getBoolean("good_faith"),
                        rs.getInt("open_on_listing")));
    }

    public long countOpen() {
        Long count = jdbc.queryForObject("SELECT count(*) FROM listing_report WHERE resolution IS NULL",
                new MapSqlParameterSource(), Long.class);
        return count == null ? 0 : count;
    }

    /** The listing a report is about, and whether it is still open. */
    public Optional<Target> target(UUID reportId) {
        return jdbc.query("SELECT listing_id, reason, resolution IS NULL AS open FROM listing_report WHERE id = :id",
                new MapSqlParameterSource("id", reportId),
                (rs, row) -> new Target(rs.getObject("listing_id", UUID.class),
                        ListingReportReason.valueOf(rs.getString("reason")), rs.getBoolean("open")))
                .stream().findFirst();
    }

        public record Party(UUID id, String displayName, UserRole role) {
    }

    public record Row(UUID id, ListingReportReason reason, String note, Instant reportedAt, UUID listingId,
                      String title, String status, long priceAmount, String currencyCode, Long leasingMonthly,
                      Party seller, Party reporter, String notifierName, String notifierEmail, boolean goodFaith,
                      int openOnListing) {
    }

    public record Target(UUID listingId, ListingReportReason reason, boolean open) {
    }
}
