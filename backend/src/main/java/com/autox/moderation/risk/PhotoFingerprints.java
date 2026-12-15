package com.autox.moderation.risk;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * S2's store: one perceptual hash per listing photo ({@code photo_fingerprint}, V38), written when
 * the photo is processed, and kept {@link #KEPT_AFTER_LISTING} after its listing goes, so that a
 * scammer cannot delete a listing and post its copied photos again.
 */
@Component
public class PhotoFingerprints {

    /** How long a deleted listing's fingerprints are kept (docs/trust-safety-plan.md §4.1). */
    public static final Duration KEPT_AFTER_LISTING = Duration.ofDays(90);

    private final NamedParameterJdbcTemplate jdbc;

    public PhotoFingerprints(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** A photo of another seller's listing that is the same picture as one of ours. */
    public record Match(UUID ourImageId, UUID theirImageId, UUID theirListingId, UUID theirSellerId, int distance,
                        boolean theirListingGone) {
    }

    /** A photo was processed: its fingerprint, dated when the photo was uploaded. */
    public void record(UUID imageId, UUID listingId, UUID sellerId, long phash, Instant uploadedAt) {
        jdbc.update("""
                INSERT INTO photo_fingerprint (image_id, listing_id, seller_id, phash, created_at)
                VALUES (:image, :listing, :seller, :phash, :at)
                ON CONFLICT (image_id) DO UPDATE SET phash = EXCLUDED.phash""",
                new MapSqlParameterSource("image", imageId).addValue("listing", listingId)
                        .addValue("seller", sellerId).addValue("phash", phash)
                        .addValue("at", Timestamp.from(uploadedAt)));
    }

    /** The seller removed the photo from a listing that stays: it is no longer anything to compare with. */
    public void forgetImage(UUID imageId) {
        jdbc.update("DELETE FROM photo_fingerprint WHERE image_id = :image", new MapSqlParameterSource("image", imageId));
    }

    /** The listings were deleted, or their rows purged: their fingerprints are kept from now, not from later. */
    public void listingsGone(Collection<UUID> listingIds, Instant at) {
        if (listingIds.isEmpty()) {
            return;
        }
        jdbc.update("""
                UPDATE photo_fingerprint SET listing_gone_at = :at
                 WHERE listing_id IN (:ids) AND listing_gone_at IS NULL""",
                new MapSqlParameterSource("ids", listingIds).addValue("at", Timestamp.from(at)));
    }

    /** Deletes the fingerprints of listings gone more than {@link #KEPT_AFTER_LISTING} ago. Returns how many. */
    public int purge(Instant now) {
        return jdbc.update("DELETE FROM photo_fingerprint WHERE listing_gone_at < :before",
                new MapSqlParameterSource("before", Timestamp.from(now.minus(KEPT_AFTER_LISTING))));
    }

    /**
     * The photos of other sellers' listings that this listing's photos copy: the same picture within
     * {@link PerceptualHash#SAME_AT_MOST} bits, uploaded before ours (the earlier one is the
     * original; the other way round, the honest seller would be flagged for being copied), on a
     * listing that still exists or went within {@link #KEPT_AFTER_LISTING}. Closest first.
     *
     * <p>Two listings of the demo seed are never a copy of each other: the seed gives every car of
     * a model the same photo, a shortcut of the demo and not a scam. A real seller's listing that
     * copies a demo photo still is.
     */
    public List<Match> copiedBy(UUID listingId, Instant now) {
        boolean demoSeeded = Boolean.TRUE.equals(jdbc.getJdbcTemplate().queryForObject(
                "SELECT to_regclass('public.demo_seed_ledger') IS NOT NULL", Boolean.class));
        String notTwoDemoListings = demoSeeded ? """
                   AND NOT (EXISTS (SELECT 1 FROM demo_seed_ledger d
                                     WHERE d.entity_type = 'LISTING' AND d.entity_id = ours.listing_id)
                            AND EXISTS (SELECT 1 FROM demo_seed_ledger d
                                         WHERE d.entity_type = 'LISTING' AND d.entity_id = theirs.listing_id))
                """ : "";
        return jdbc.query("""
                SELECT ours.image_id AS our_image, theirs.image_id AS their_image,
                       theirs.listing_id AS their_listing, theirs.seller_id AS their_seller,
                       bit_count((ours.phash # theirs.phash)::bit(64)) AS distance,
                       theirs.listing_gone_at IS NOT NULL AS gone
                  FROM photo_fingerprint ours
                  JOIN photo_fingerprint theirs
                    ON theirs.seller_id <> ours.seller_id
                   AND theirs.created_at < ours.created_at
                   AND bit_count((ours.phash # theirs.phash)::bit(64)) <= :within
                   AND (theirs.listing_gone_at IS NULL OR theirs.listing_gone_at >= :since)
                 WHERE ours.listing_id = :listing
                """ + notTwoDemoListings + " ORDER BY distance, theirs.created_at, theirs.image_id",
                new MapSqlParameterSource("listing", listingId)
                        .addValue("within", PerceptualHash.SAME_AT_MOST)
                        .addValue("since", Timestamp.from(now.minus(KEPT_AFTER_LISTING))),
                (rs, n) -> new Match(rs.getObject("our_image", UUID.class), rs.getObject("their_image", UUID.class),
                        rs.getObject("their_listing", UUID.class), rs.getObject("their_seller", UUID.class),
                        rs.getInt("distance"), rs.getBoolean("gone")));
    }

    /** Ready photos without a fingerprint, oldest first: the backfill's work. */
    public List<UnhashedPhoto> unhashed(int limit) {
        return jdbc.query("""
                SELECT i.id, i.listing_id, l.seller_id, i.storage_key, i.uploaded_at, l.deleted_at
                  FROM listing_image i
                  JOIN listing l ON l.id = i.listing_id
                 WHERE i.status = 'READY'
                   AND NOT EXISTS (SELECT 1 FROM photo_fingerprint f WHERE f.image_id = i.id)
                 ORDER BY i.uploaded_at NULLS LAST, i.id
                 LIMIT :limit""",
                new MapSqlParameterSource("limit", limit),
                (rs, n) -> new UnhashedPhoto(rs.getObject("id", UUID.class), rs.getObject("listing_id", UUID.class),
                        rs.getObject("seller_id", UUID.class), rs.getString("storage_key"),
                        rs.getTimestamp("uploaded_at") == null ? Instant.EPOCH : rs.getTimestamp("uploaded_at").toInstant(),
                        rs.getTimestamp("deleted_at") == null ? null : rs.getTimestamp("deleted_at").toInstant()));
    }

    /** A photo the backfill has to read and hash; {@code listingDeletedAt} when its seller deleted the listing. */
    public record UnhashedPhoto(UUID imageId, UUID listingId, UUID sellerId, String storageKey, Instant uploadedAt,
                                Instant listingDeletedAt) {
    }
}
