package com.autox.moderation.transparency;

import com.autox.moderation.transparency.TransparencyFigures.Count;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** The figures' queries, each over [from, to). */
@Repository
class TransparencyRepository {

    private final NamedParameterJdbcTemplate jdbc;

    TransparencyRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static MapSqlParameterSource period(Instant from, Instant to) {
        return new MapSqlParameterSource("from", Timestamp.from(from)).addValue("to", Timestamp.from(to));
    }

    /** Reports on listings and on messages made in the period, whoever made them. */
    private static final String NOTICES = """
            WITH notice AS (
                SELECT reason, reporter_id IS NOT NULL AS account, trusted_flagger,
                       resolution = 'REMOVED' AS upheld, resolution = 'DISMISSED' AS dismissed,
                       created_at, resolved_at
                  FROM listing_report WHERE created_at >= :from AND created_at < :to
                UNION ALL
                SELECT reason, true, trusted_flagger, resolution = 'HIDDEN', resolution = 'DISMISSED',
                       created_at, resolved_at
                  FROM message_report WHERE created_at >= :from AND created_at < :to
            )
            """;

    TransparencyFigures.Notices notices(Instant from, Instant to) {
        MapSqlParameterSource params = period(from, to);
        List<Count> listingReasons = jdbc.query("""
                SELECT reason AS code, count(*) AS n FROM listing_report
                 WHERE created_at >= :from AND created_at < :to GROUP BY reason ORDER BY 2 DESC, 1""",
                params, (rs, i) -> new Count(rs.getString("code"), rs.getLong("n")));
        List<Count> messageReasons = jdbc.query("""
                SELECT reason AS code, count(*) AS n FROM message_report
                 WHERE created_at >= :from AND created_at < :to GROUP BY reason ORDER BY 2 DESC, 1""",
                params, (rs, i) -> new Count(rs.getString("code"), rs.getLong("n")));
        return jdbc.queryForObject(NOTICES + """
                SELECT count(*) AS total,
                       count(*) FILTER (WHERE account AND NOT trusted_flagger) AS accounts,
                       count(*) FILTER (WHERE NOT account) AS without_account,
                       count(*) FILTER (WHERE trusted_flagger) AS trusted,
                       count(*) FILTER (WHERE upheld) AS upheld,
                       count(*) FILTER (WHERE dismissed) AS dismissed,
                       count(*) FILTER (WHERE resolved_at IS NULL) AS open,
                       percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM resolved_at - created_at))
                           FILTER (WHERE resolved_at IS NOT NULL) / 3600 AS median_hours
                  FROM notice""", params, (rs, i) -> new TransparencyFigures.Notices(rs.getLong("total"),
                listingReasons, messageReasons, rs.getLong("accounts"), rs.getLong("without_account"),
                rs.getLong("trusted"), rs.getLong("upheld"), rs.getLong("dismissed"), rs.getLong("open"),
                rs.getObject("median_hours", Double.class)));
    }

    TransparencyFigures.Actions actions(Instant from, Instant to) {
        MapSqlParameterSource params = period(from, to);
        List<Count> byRestriction = jdbc.query("""
                SELECT restriction AS code, count(*) AS n FROM statement_of_reasons
                 WHERE decided_at >= :from AND decided_at < :to GROUP BY restriction ORDER BY 2 DESC, 1""",
                params, (rs, i) -> new Count(rs.getString("code"), rs.getLong("n")));
        List<Count> bySource = jdbc.query("""
                SELECT source AS code, count(*) AS n FROM statement_of_reasons
                 WHERE decided_at >= :from AND decided_at < :to GROUP BY source ORDER BY 2 DESC, 1""",
                params, (rs, i) -> new Count(rs.getString("code"), rs.getLong("n")));
        return jdbc.queryForObject("""
                SELECT count(*) AS total, count(*) FILTER (WHERE automated_decision) AS automated,
                       count(*) FILTER (WHERE reversed_at IS NOT NULL) AS reversed
                  FROM statement_of_reasons WHERE decided_at >= :from AND decided_at < :to""", params,
                (rs, i) -> new TransparencyFigures.Actions(rs.getLong("total"), byRestriction, bySource,
                        rs.getLong("automated"), rs.getLong("reversed")));
    }

    TransparencyFigures.Appeals appeals(Instant from, Instant to) {
        return jdbc.queryForObject("""
                SELECT count(*) AS received,
                       count(*) FILTER (WHERE decision = 'UPHELD') AS upheld,
                       count(*) FILTER (WHERE decision = 'REVERSED') AS reversed,
                       count(*) FILTER (WHERE decision IS NULL) AS open,
                       percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM decided_at - created_at))
                           FILTER (WHERE decided_at IS NOT NULL) / 3600 AS median_hours
                  FROM moderation_appeal WHERE created_at >= :from AND created_at < :to""", period(from, to),
                (rs, i) -> new TransparencyFigures.Appeals(rs.getLong("received"), rs.getLong("upheld"),
                        rs.getLong("reversed"), rs.getLong("open"), rs.getObject("median_hours", Double.class)));
    }

    TransparencyFigures.Detection detection(Instant from, Instant to) {
        return jdbc.queryForObject("""
                WITH event AS (
                    SELECT listing_id, kind, min(at) AS at FROM detection_event
                     WHERE at >= :from AND at < :to GROUP BY listing_id, kind
                ), judged AS (
                    SELECT e.kind, EXISTS (SELECT 1 FROM statement_of_reasons s
                                            WHERE s.subject_id = e.listing_id AND s.reversed_at IS NULL
                                              AND s.restriction IN ('LISTING_REJECTED', 'LISTING_REMOVED')
                                              AND s.decided_at >= e.at) AS removed
                      FROM event e
                )
                SELECT count(*) FILTER (WHERE kind = 'FLAGGED') AS flagged,
                       count(*) FILTER (WHERE kind = 'FLAGGED' AND removed) AS flagged_removed,
                       count(*) FILTER (WHERE kind = 'HELD') AS held,
                       count(*) FILTER (WHERE kind = 'HELD' AND removed) AS held_removed
                  FROM judged""", period(from, to),
                (rs, i) -> new TransparencyFigures.Detection(rs.getLong("flagged"), rs.getLong("flagged_removed"),
                        rs.getLong("held"), rs.getLong("held_removed")));
    }

    TransparencyFigures.Accounts accounts(Instant from, Instant to) {
        return jdbc.queryForObject("""
                SELECT count(*) FILTER (WHERE restriction = 'ACCOUNT_WARNED') AS warnings,
                       count(*) FILTER (WHERE restriction = 'ACCOUNT_SUSPENDED' AND ends_at IS NOT NULL) AS temporary,
                       count(*) FILTER (WHERE restriction = 'ACCOUNT_SUSPENDED' AND ends_at IS NULL) AS without_end,
                       count(*) FILTER (WHERE restriction = 'REPORTER_WARNED') AS reporter_warnings,
                       count(*) FILTER (WHERE restriction = 'REPORTS_DEPRIORITISED') AS deprioritised
                  FROM statement_of_reasons WHERE decided_at >= :from AND decided_at < :to""", period(from, to),
                (rs, i) -> new TransparencyFigures.Accounts(rs.getLong("warnings"), rs.getLong("temporary"),
                        rs.getLong("without_end"), rs.getLong("reporter_warnings"), rs.getLong("deprioritised")));
    }

    /** The first moment anything was recorded: the first year the page can show. */
    Optional<Instant> firstActivity() {
        Timestamp first = jdbc.getJdbcTemplate().queryForObject("""
                SELECT least((SELECT min(created_at) FROM listing_report), (SELECT min(created_at) FROM message_report),
                             (SELECT min(decided_at) FROM statement_of_reasons), (SELECT min(at) FROM detection_event),
                             (SELECT min(created_at) FROM moderation_appeal))""", Timestamp.class);
        return Optional.ofNullable(first).map(Timestamp::toInstant);
    }

    // ---- the stored years ----------------------------------------------------------------------

    record Stored(int year, String figures, boolean finalised) {
    }

    Optional<Stored> stored(int year) {
        return jdbc.query("SELECT year, figures::text AS figures, final FROM transparency_report WHERE year = :year",
                        new MapSqlParameterSource("year", year),
                        (rs, i) -> new Stored(rs.getInt("year"), rs.getString("figures"), rs.getBoolean("final")))
                .stream().findFirst();
    }

    List<Integer> storedYears() {
        return jdbc.queryForList("SELECT year FROM transparency_report ORDER BY year", new MapSqlParameterSource(),
                Integer.class);
    }

    void store(int year, String figures, Instant at, boolean finalised) {
        jdbc.update("""
                INSERT INTO transparency_report (year, figures, computed_at, final)
                VALUES (:year, CAST(:figures AS jsonb), :at, :final)
                ON CONFLICT (year) DO UPDATE SET figures = EXCLUDED.figures, computed_at = EXCLUDED.computed_at,
                                                 final = EXCLUDED.final""",
                new MapSqlParameterSource("year", year).addValue("figures", figures)
                        .addValue("at", Timestamp.from(at)).addValue("final", finalised));
    }
}
