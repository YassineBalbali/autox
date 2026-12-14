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
import org.springframework.stereotype.Component;

/** Reads the stored scores for the moderation lists, a page at a time. */
@Component
public class ListingRisks {

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper json;

    public ListingRisks(NamedParameterJdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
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
            reasons.add(new ListingRiskView.Reason(signal, signal.label(), row.path("weight").asInt(),
                    RiskWording.sentence(code, row.path("params")),
                    row.path("params").hasNonNull("phrase") ? row.path("params").path("phrase").asText() : null));
        }
        return reasons;
    }
}
