package com.autox.moderation.risk;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import com.autox.storage.ObjectStorage;
import org.springframework.stereotype.Component;

/** Reads the stored scores for the moderation lists, a page at a time. */
@Component
public class ListingRisks {

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ObjectStorage storage;

    public ListingRisks(NamedParameterJdbcTemplate jdbc, ObjectMapper json, ObjectStorage storage) {
        this.jdbc = jdbc;
        this.json = json;
        this.storage = storage;
    }

    /** The scores of those of these listings that have one. */
    public Map<UUID, ListingRiskView> find(Collection<UUID> listingIds) {
        Map<UUID, ListingRiskView> found = new HashMap<>();
        if (listingIds.isEmpty()) {
            return found;
        }
        jdbc.query("SELECT listing_id, score, reasons::text AS reasons, computed_at FROM listing_risk"
                        + " WHERE listing_id IN (:ids)",
                new MapSqlParameterSource("ids", listingIds),
                rs -> {
                    int score = rs.getInt("score");
                    found.put(rs.getObject("listing_id", UUID.class), new ListingRiskView(
                            score,
                            score >= ListingRiskScorer.FLAG_AT,
                            reasons(rs.getString("reasons")),
                            rs.getTimestamp("computed_at").toInstant()));
                });
        return found;
    }

    /** Both photos of a copy, as small images, and the other listing as it stands now. */
    private ListingRiskView.PhotoEvidence photo(JsonNode params) {
        UUID theirListing = UUID.fromString(params.path("theirListingId").asText());
        List<String> titles = jdbc.queryForList(
                "SELECT title FROM listing WHERE id = :id AND deleted_at IS NULL",
                new MapSqlParameterSource("id", theirListing), String.class);
        return new ListingRiskView.PhotoEvidence(
                thumbnail(params.path("ourImageId").asText()),
                titles.isEmpty() ? null : thumbnail(params.path("theirImageId").asText()),
                theirListing,
                titles.isEmpty() ? null : titles.get(0),
                titles.isEmpty() || params.path("theirListingGone").asBoolean(),
                params.path("distance").asInt());
    }

    private String thumbnail(String imageId) {
        if (imageId.isBlank()) {
            return null;
        }
        List<String> keys = jdbc.queryForList("""
                SELECT v.storage_key FROM listing_image_variant v
                  JOIN listing_image i ON i.id = v.image_id
                 WHERE v.image_id = :id AND i.status = 'READY' AND v.variant IN ('THUMBNAIL', 'CARD')
                 ORDER BY v.variant DESC""", new MapSqlParameterSource("id", UUID.fromString(imageId)), String.class);
        return keys.isEmpty() ? null : storage.readUrl(keys.get(0));
    }

    /** The accounts named when the listing was scored, as they stand now. */
    private List<ListingRiskView.SharedAccount> accounts(JsonNode params) {
        List<UUID> ids = new ArrayList<>();
        params.path("accountIds").forEach(id -> ids.add(UUID.fromString(id.asText())));
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<UUID, ListingRiskView.SharedAccount> found = new HashMap<>();
        jdbc.query("""
                SELECT u.id, u.display_name, u.status, u.deleted_at IS NOT NULL AS deleted,
                       EXISTS (SELECT 1 FROM contact_fingerprint f
                                WHERE f.user_id = u.id AND f.account_deleted_at IS NOT NULL) AS deleted_suspended
                  FROM app_user u WHERE u.id IN (:ids)""", new MapSqlParameterSource("ids", ids), rs -> {
            boolean deleted = rs.getBoolean("deleted");
            found.put(rs.getObject("id", UUID.class), new ListingRiskView.SharedAccount(
                    rs.getObject("id", UUID.class),
                    deleted ? null : rs.getString("display_name"),
                    "SUSPENDED".equals(rs.getString("status")) || rs.getBoolean("deleted_suspended"),
                    deleted));
        });
        return ids.stream().map(found::get).filter(java.util.Objects::nonNull).toList();
    }

    /** Erases a listing's score: its seller deleted it. */
    public void forget(UUID listingId) {
        jdbc.update("DELETE FROM listing_risk WHERE listing_id = :id", new MapSqlParameterSource("id", listingId));
    }

    private List<ListingRiskView.Reason> reasons(String body) {
        JsonNode rows;
        try {
            rows = json.readTree(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("A stored risk reason is not JSON", e);
        }
        List<ListingRiskView.Reason> reasons = new ArrayList<>();
        for (JsonNode row : rows) {
            String code = row.path("code").asText();
            RiskSignal signal;
            try {
                signal = RiskSignal.valueOf(code);
            } catch (IllegalArgumentException retired) {
                continue; // a signal that a later version dropped: the next scoring rewrites the row
            }
            JsonNode params = row.path("params");
            reasons.add(new ListingRiskView.Reason(signal, signal.label(), row.path("weight").asInt(),
                    RiskWording.sentence(code, params),
                    params.hasNonNull("phrase") ? params.path("phrase").asText() : null,
                    signal == RiskSignal.PHOTO_REUSED ? photo(params) : null,
                    signal == RiskSignal.SHARED_CONTACT ? accounts(params) : List.of()));
        }
        return reasons;
    }
}
