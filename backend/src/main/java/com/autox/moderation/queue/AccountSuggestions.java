package com.autox.moderation.queue;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * What the queue suggests about accounts (DSA Art. 23, decision D11), computed from the decision log
 * each time it is read. Nothing is applied here; only a moderator's « Ne rien faire » is stored, and it
 * holds until something new happens (a later removal, a later dismissed report).
 *
 * <p>Only refusals and removals that still stand count: one reversed on appeal, or the listing put
 * back, does not. A step reversed on appeal does not count either.
 */
@Repository
public class AccountSuggestions {

    /** Within this window, refusals and removals count towards the ladder, and its steps hold. */
    public static final String LADDER_WINDOW = "12 months";
    /** Refusals or removals for fraud that call for a warning. */
    public static final int FRAUD_REMOVALS = 2;
    /** Refusals or removals for any reason that call for a warning. */
    public static final int ANY_REMOVALS = 3;
    /** The ladder's suspension before the definitive one. */
    public static final Duration SUSPENSION = Duration.ofDays(30);

    /** The window a reporter's reports are judged over. */
    public static final String REPORTER_WINDOW = "90 days";
    /** Reports decided in the window before anything is suggested. */
    public static final int REPORTS_DECIDED = 10;
    /** Under this share upheld, in percent, the reports are mostly unfounded. */
    public static final int UPHELD_PERCENT = 10;
    /** How long reports stay at the bottom of the queue. */
    public static final Duration DEPRIORITISED = Duration.ofDays(90);

    /**
     * The suggestions as common table expressions, ending with {@code suggestion (user_id, kind, step,
     * since)}; {@code since} is what the suggestion rests on most recently. Also used by the queue's
     * own query, after a {@code WITH}.
     */
    public static final String CTES = """
            ladder_removal AS (
                SELECT s.user_id, s.reason_code, s.decided_at
                  FROM statement_of_reasons s
                 WHERE s.restriction IN ('LISTING_REJECTED', 'LISTING_REMOVED') AND s.reversed_at IS NULL
                   AND s.decided_at > now() - interval '%1$s'
            ), ladder_rung AS (
                SELECT DISTINCT ON (s.user_id) s.user_id, s.restriction, s.ends_at, s.decided_at
                  FROM statement_of_reasons s
                 WHERE s.restriction IN ('ACCOUNT_WARNED', 'ACCOUNT_SUSPENDED') AND s.reversed_at IS NULL
                   AND s.decided_at > now() - interval '%1$s'
                 ORDER BY s.user_id, s.decided_at DESC, s.id DESC
            ), ladder_step AS (
                SELECT r.user_id,
                       CASE WHEN g.user_id IS NULL THEN 'WARN'
                            WHEN g.restriction = 'ACCOUNT_WARNED' THEN 'SUSPEND_30_DAYS'
                            WHEN g.ends_at IS NOT NULL THEN 'SUSPEND_PERMANENTLY' END AS step,
                       max(r.decided_at) AS since
                  FROM ladder_removal r
                  LEFT JOIN ladder_rung g ON g.user_id = r.user_id
                 WHERE g.user_id IS NULL OR r.decided_at > g.decided_at
                 GROUP BY r.user_id, g.user_id, g.restriction, g.ends_at
                HAVING g.user_id IS NOT NULL
                    OR count(*) FILTER (WHERE r.reason_code = 'SUSPECTED_FRAUD') >= %2$d
                    OR count(*) >= %3$d
            ), reporter_report AS (
                SELECT reporter_id AS user_id, resolution = 'REMOVED' AS upheld, created_at, resolved_at
                  FROM listing_report
                 WHERE reporter_id IS NOT NULL AND resolution IS NOT NULL AND created_at > now() - interval '%4$s'
                UNION ALL
                SELECT reporter_id, resolution = 'HIDDEN', created_at, resolved_at
                  FROM message_report
                 WHERE resolution IS NOT NULL AND created_at > now() - interval '%4$s'
            ), reporter_rung AS (
                SELECT DISTINCT ON (s.user_id) s.user_id, s.ends_at, s.decided_at
                  FROM statement_of_reasons s
                 WHERE s.restriction IN ('REPORTER_WARNED', 'REPORTS_DEPRIORITISED') AND s.reversed_at IS NULL
                   AND s.decided_at > now() - interval '%1$s'
                 ORDER BY s.user_id, s.decided_at DESC, s.id DESC
            ), reporter_step AS (
                SELECT r.user_id,
                       CASE WHEN g.user_id IS NULL THEN 'WARN_REPORTER' ELSE 'DEPRIORITISE_REPORTS' END AS step,
                       max(r.resolved_at) AS since
                  FROM reporter_report r
                  LEFT JOIN reporter_rung g ON g.user_id = r.user_id
                 WHERE g.ends_at IS NULL OR g.ends_at <= now()
                 GROUP BY r.user_id, g.user_id, g.decided_at
                HAVING count(*) >= %5$d AND 100 * count(*) FILTER (WHERE r.upheld) < %6$d * count(*)
                   AND (g.user_id IS NULL
                        OR count(*) FILTER (WHERE NOT r.upheld AND r.created_at > g.decided_at) > 0)
            ), suggestion AS (
                SELECT x.user_id, x.kind, x.step, x.since
                  FROM (SELECT user_id, 'SELLER' AS kind, step, since FROM ladder_step WHERE step IS NOT NULL
                        UNION ALL
                        SELECT user_id, 'REPORTER', step, since FROM reporter_step) x
                  JOIN app_user su ON su.id = x.user_id
                 WHERE su.deleted_at IS NULL AND su.status NOT IN ('SUSPENDED', 'DELETED')
                   AND NOT EXISTS (SELECT 1 FROM account_suggestion_dismissal d
                                    WHERE d.user_id = x.user_id AND d.step = x.step AND d.dismissed_at >= x.since)
            ), deprioritised AS (
                SELECT DISTINCT user_id FROM statement_of_reasons
                 WHERE restriction = 'REPORTS_DEPRIORITISED' AND reversed_at IS NULL AND ends_at > now()
            )
            """.formatted(LADDER_WINDOW, FRAUD_REMOVALS, ANY_REMOVALS, REPORTER_WINDOW, REPORTS_DECIDED, UPHELD_PERCENT);

    private final NamedParameterJdbcTemplate jdbc;

    AccountSuggestions(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** What is suggested about this account now, sellers' ladder first. */
    public List<QueueAccount.Suggestion> of(UUID userId) {
        return jdbc.query("WITH " + CTES + """
                        SELECT step, since FROM suggestion WHERE user_id = :id ORDER BY kind DESC""",
                new MapSqlParameterSource("id", userId),
                (rs, n) -> new QueueAccount.Suggestion(AccountStep.valueOf(rs.getString("step")),
                        rs.getTimestamp("since").toInstant()));
    }

    /** The step suggested now, if it is this one. */
    public Optional<QueueAccount.Suggestion> current(UUID userId, AccountStep step) {
        return of(userId).stream().filter(suggestion -> suggestion.step() == step).findFirst();
    }

    /**
     * The refusals and removals the ladder counts now: those within the window that still stand, after
     * the latest step still in force. Oldest first.
     */
    public List<QueueAccount.CountedRemoval> countedRemovals(UUID userId) {
        return jdbc.query("WITH " + CTES + """
                        SELECT s.id, s.restriction, s.subject_id, s.subject_label, s.reason_code, s.decided_at
                          FROM statement_of_reasons s
                          LEFT JOIN ladder_rung g ON g.user_id = s.user_id
                         WHERE s.user_id = :id AND s.restriction IN ('LISTING_REJECTED', 'LISTING_REMOVED')
                           AND s.reversed_at IS NULL AND s.decided_at > now() - interval '%s'
                           AND (g.user_id IS NULL OR s.decided_at > g.decided_at)
                         ORDER BY s.decided_at, s.id""".formatted(LADDER_WINDOW),
                new MapSqlParameterSource("id", userId),
                (rs, n) -> new QueueAccount.CountedRemoval(rs.getObject("id", UUID.class),
                        "LISTING_REJECTED".equals(rs.getString("restriction")), rs.getObject("subject_id", UUID.class),
                        rs.getString("subject_label"), rs.getString("reason_code"),
                        rs.getTimestamp("decided_at").toInstant()));
    }

    /** Their reports decided in the window, and how many were upheld. */
    public QueueAccount.ReportsDecided reportsDecided(UUID userId) {
        return jdbc.queryForObject("WITH " + CTES + """
                        SELECT count(*) AS decided, count(*) FILTER (WHERE upheld) AS upheld
                          FROM reporter_report WHERE user_id = :id""",
                new MapSqlParameterSource("id", userId),
                (rs, n) -> new QueueAccount.ReportsDecided(rs.getInt("decided"), rs.getInt("upheld")));
    }

    /** The steps taken about this account within the window, reversed ones included, newest first. */
    public List<QueueAccount.StepTaken> steps(UUID userId) {
        return jdbc.query("""
                        SELECT id, restriction, decided_at, ends_at, reversed_at FROM statement_of_reasons
                         WHERE user_id = :id AND decided_at > now() - interval '%s'
                           AND restriction IN ('ACCOUNT_WARNED', 'ACCOUNT_SUSPENDED', 'REPORTER_WARNED',
                                               'REPORTS_DEPRIORITISED')
                         ORDER BY decided_at DESC, id DESC""".formatted(LADDER_WINDOW),
                new MapSqlParameterSource("id", userId),
                (rs, n) -> {
                    Timestamp ends = rs.getTimestamp("ends_at");
                    Timestamp reversed = rs.getTimestamp("reversed_at");
                    return new QueueAccount.StepTaken(rs.getObject("id", UUID.class),
                            com.autox.moderation.Restriction.valueOf(rs.getString("restriction")),
                            rs.getTimestamp("decided_at").toInstant(), ends == null ? null : ends.toInstant(),
                            reversed == null ? null : reversed.toInstant());
                });
    }

    /** Until when this person's reports are at the bottom of the queue; empty when they are not. */
    public Optional<Instant> deprioritisedUntil(UUID userId) {
        return Optional.ofNullable(jdbc.queryForObject("""
                SELECT max(ends_at) FROM statement_of_reasons
                 WHERE user_id = :id AND restriction = 'REPORTS_DEPRIORITISED' AND reversed_at IS NULL
                   AND ends_at > now()""", new MapSqlParameterSource("id", userId), Timestamp.class))
                .map(Timestamp::toInstant);
    }

    /** « Ne rien faire »: this suggestion, as it stands now, is not shown again. */
    void dismiss(UUID id, UUID userId, AccountStep step, UUID moderatorId, Instant at, String note) {
        jdbc.update("""
                INSERT INTO account_suggestion_dismissal (id, user_id, step, dismissed_by, dismissed_at, note)
                VALUES (:id, :user, :step, :by, :at, :note)""", new MapSqlParameterSource("id", id)
                .addValue("user", userId).addValue("step", step.name()).addValue("by", moderatorId)
                .addValue("at", Timestamp.from(at)).addValue("note", note));
    }
}
