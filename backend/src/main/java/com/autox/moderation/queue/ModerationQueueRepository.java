package com.autox.moderation.queue;

import com.autox.moderation.risk.ListingRiskScorer;
import com.autox.user.UserRole;
import com.autox.user.UserStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The queue's reads. One query unites the three kinds of row, so that the order and the paging are
 * the database's: listings awaiting review or reported, messages reported, appeals undecided.
 */
@Repository
class ModerationQueueRepository {

    /** What an open report adds to a row's priority. */
    static final int PER_REPORT = 20;
    /** What a hold before publication adds: a held listing is off the site until someone decides (D3). */
    static final int HELD = 1000;
    /** What a trusted flagger's report adds (Art. 22): after held listings, before everything else. */
    static final int TRUSTED = 500;
    /**
     * What a row loses when its only reason to be here is reports from people whose reports are at the
     * bottom for now (Art. 23(2)): it goes after everything else, and is still decided.
     */
    static final int LOW = 1000;
    /** An appeal's priority: as a listing just flagged. */
    static final int APPEAL = ListingRiskScorer.FLAG_AT;
    /** A suggestion about an account: as an appeal. */
    static final int ACCOUNT = APPEAL;

    private static final String ITEMS = "WITH " + AccountSuggestions.CTES + """
            , rep AS (
                SELECT r.listing_id, count(*) AS n, min(r.created_at) AS first_at,
                       string_agg(DISTINCT r.reason, ',') AS reasons,
                       count(*) FILTER (WHERE r.trusted_flagger) AS trusted,
                       count(*) FILTER (WHERE NOT r.trusted_flagger
                                          AND r.reporter_id IN (SELECT user_id FROM deprioritised)) AS low
                  FROM listing_report r WHERE r.resolution IS NULL GROUP BY r.listing_id
            ), mrep AS (
                SELECT r.message_id, count(*) AS n, min(r.created_at) AS first_at,
                       string_agg(DISTINCT r.reason, ',') AS reasons,
                       count(*) FILTER (WHERE r.trusted_flagger) AS trusted,
                       count(*) FILTER (WHERE NOT r.trusted_flagger
                                          AND r.reporter_id IN (SELECT user_id FROM deprioritised)) AS low
                  FROM message_report r WHERE r.resolution IS NULL GROUP BY r.message_id
            ), listing_rows AS (
                SELECT l.*, s.display_name AS person_name, s.role AS person_role,
                       rep.n AS rep_n, rep.first_at AS rep_first_at, rep.reasons AS rep_reasons,
                       coalesce(rep.trusted, 0) AS rep_trusted, coalesce(rep.low, 0) AS rep_low, rk.score AS risk_score,
                       (l.status = 'ACTIVE' AND l.moderation_status = 'NOT_REVIEWED') AS is_pending,
                       (l.status = 'PENDING_REVIEW') AS is_held
                  FROM listing l
                  JOIN app_user s ON s.id = l.seller_id
                  LEFT JOIN rep ON rep.listing_id = l.id
                  LEFT JOIN listing_risk rk ON rk.listing_id = l.id
                 WHERE l.deleted_at IS NULL
                   AND ((l.status = 'ACTIVE' AND l.moderation_status = 'NOT_REVIEWED')
                        OR l.status = 'PENDING_REVIEW' OR rep.n > 0)
            ), items AS (
                SELECT 'LISTING' AS kind, l.id, l.id AS listing_id,
                       l.is_pending AS pending,
                       (l.is_pending
                            AND (SELECT ma.action FROM moderation_action ma WHERE ma.listing_id = l.id
                                  ORDER BY ma.created_at DESC, ma.id DESC LIMIT 1) IN ('APPROVE', 'REINSTATE'))
                           AS edited,
                       l.is_held AS held,
                       coalesce(l.rep_n, 0) AS reports, l.rep_reasons AS reasons, l.risk_score,
                       coalesce(l.risk_score, 0) + :perReport * (coalesce(l.rep_n, 0) - l.rep_low)
                           + CASE WHEN l.is_held THEN :held ELSE 0 END
                           + CASE WHEN l.rep_trusted > 0 THEN :trusted ELSE 0 END
                           - CASE WHEN l.rep_n > 0 AND l.rep_n = l.rep_low AND NOT l.is_held AND NOT l.is_pending
                                       AND coalesce(l.risk_score, 0) < :flagAt THEN :low ELSE 0 END AS priority,
                       least(l.rep_first_at, l.held_at,
                             CASE WHEN l.is_pending THEN coalesce(l.published_at, l.created_at) END) AS waiting_since,
                       l.title, l.price_amount, l.price_currency_code, l.leasing_monthly,
                       l.person_name, l.person_role, NULL::text AS excerpt,
                       l.rep_trusted > 0 AS trusted,
                       (l.rep_n > 0 AND l.rep_n = l.rep_low AND NOT l.is_held AND NOT l.is_pending
                            AND coalesce(l.risk_score, 0) < :flagAt) AS low,
                       NULL::text AS suggestion
                  FROM listing_rows l
                UNION ALL
                SELECT 'MESSAGE', m.id, c.listing_id, false, false, false,
                       mrep.n, mrep.reasons, NULL,
                       :perReport * (mrep.n - mrep.low) + CASE WHEN mrep.trusted > 0 THEN :trusted ELSE 0 END
                           - CASE WHEN mrep.n = mrep.low THEN :low ELSE 0 END,
                       mrep.first_at,
                       cl.title, NULL, NULL, NULL,
                       su.display_name, su.role, m.body,
                       mrep.trusted > 0, mrep.n = mrep.low, NULL
                  FROM mrep
                  JOIN message m ON m.id = mrep.message_id
                  JOIN conversation c ON c.id = m.conversation_id
                  JOIN listing cl ON cl.id = c.listing_id
                  JOIN app_user su ON su.id = m.sender_id
                UNION ALL
                SELECT 'APPEAL', a.id, coalesce(sl.id, lr.listing_id, c.listing_id), false, false, false,
                       0, NULL, NULL, :appeal, a.created_at,
                       coalesce(sl.title, ll.title, ml.title, ''), NULL, NULL, NULL,
                       coalesce(u.display_name, lr.reporter_name), u.role, a.text,
                       false, false, NULL
                  FROM moderation_appeal a
                  LEFT JOIN app_user u ON u.id = a.appellant_id
                  LEFT JOIN statement_of_reasons st ON st.id = a.statement_id
                  LEFT JOIN listing sl ON sl.id = st.subject_id
                       AND st.restriction IN ('LISTING_REJECTED', 'LISTING_REMOVED', 'LISTING_HELD')
                  LEFT JOIN listing_report lr ON lr.id = a.listing_report_id
                  LEFT JOIN listing ll ON ll.id = lr.listing_id
                  LEFT JOIN message_report mr ON mr.id = a.message_report_id
                  LEFT JOIN message m ON m.id = mr.message_id
                  LEFT JOIN conversation c ON c.id = m.conversation_id
                  LEFT JOIN listing ml ON ml.id = c.listing_id
                 WHERE a.decision IS NULL
                UNION ALL
                -- One row per account: the sellers' ladder before the reporters' rule when both apply.
                SELECT 'ACCOUNT', sg.user_id, NULL, false, false, false,
                       0, NULL, NULL, :account, sg.since,
                       au.display_name, NULL, NULL, NULL,
                       au.display_name, au.role, NULL,
                       false, false, sg.step
                  FROM (SELECT DISTINCT ON (user_id) user_id, step, since FROM suggestion
                         ORDER BY user_id, kind DESC) sg
                  JOIN app_user au ON au.id = sg.user_id
            )
            """;

    /** Where a row comes from, as SQL over {@code items}. */
    private static String source(QueueItem.Source source) {
        return switch (source) {
            case HELD -> "kind = 'LISTING' AND held";
            case REVIEW -> "kind = 'LISTING' AND pending";
            case REPORTS -> "kind = 'LISTING' AND reports > 0";
            case FLAGGED -> "kind = 'LISTING' AND risk_score >= " + ListingRiskScorer.FLAG_AT;
            case MESSAGES -> "kind = 'MESSAGE'";
            case APPEALS -> "kind = 'APPEAL'";
            case ACCOUNTS -> "kind = 'ACCOUNT'";
        };
    }

    record Row(QueueItem.Kind kind, UUID id, UUID listingId, boolean pending, boolean edited, boolean held,
               int reports,
               List<String> reasons, Integer riskScore, int priority, Instant waitingSince, String title,
               Long priceAmount, String currencyCode, Long leasingMonthly, String personName,
               UserRole personRole, String excerpt, boolean trusted, boolean low, AccountStep suggestion) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    ModerationQueueRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<Row> page(QueueFilter filter, int limit, long offset) {
        MapSqlParameterSource params = params(filter).addValue("limit", limit).addValue("offset", offset);
        return jdbc.query(ITEMS + "SELECT * FROM items WHERE " + where(filter)
                        + " ORDER BY priority DESC, waiting_since, id LIMIT :limit OFFSET :offset",
                params, ModerationQueueRepository::row);
    }

    long count(QueueFilter filter) {
        Long count = jdbc.queryForObject(ITEMS + "SELECT count(*) FROM items WHERE " + where(filter),
                params(filter), Long.class);
        return count == null ? 0 : count;
    }

    /** Rows per source, whatever the filters; and all of them. */
    Map<QueueItem.Source, Long> bySource(long[] all) {
        StringBuilder sql = new StringBuilder(ITEMS).append("SELECT count(*) AS all_rows");
        for (QueueItem.Source source : QueueItem.Source.values()) {
            sql.append(", count(*) FILTER (WHERE ").append(source(source)).append(") AS ").append(source.name());
        }
        sql.append(" FROM items");
        Map<QueueItem.Source, Long> counts = new EnumMap<>(QueueItem.Source.class);
        jdbc.query(sql.toString(), params(QueueFilter.NONE), rs -> {
            all[0] = rs.getLong("all_rows");
            for (QueueItem.Source source : QueueItem.Source.values()) {
                counts.put(source, rs.getLong(source.name()));
            }
        });
        return counts;
    }

    private static String where(QueueFilter filter) {
        List<String> clauses = new ArrayList<>();
        clauses.add("true");
        if (filter.source() != null) {
            clauses.add("(" + source(filter.source()) + ")");
        }
        if (filter.reason() != null) {
            clauses.add("(',' || reasons || ',') LIKE ('%,' || :reason || ',%')");
        }
        if (filter.personRole() != null) {
            clauses.add("person_role = :role");
        }
        return String.join(" AND ", clauses);
    }

    private static MapSqlParameterSource params(QueueFilter filter) {
        return new MapSqlParameterSource("perReport", PER_REPORT).addValue("appeal", APPEAL).addValue("held", HELD)
                .addValue("trusted", TRUSTED).addValue("low", LOW).addValue("account", ACCOUNT)
                .addValue("flagAt", ListingRiskScorer.FLAG_AT)
                .addValue("reason", filter.reason())
                .addValue("role", filter.personRole() == null ? null : filter.personRole().name());
    }

    private static Row row(ResultSet rs, int n) throws SQLException {
        String reasons = rs.getString("reasons");
        String role = rs.getString("person_role");
        long price = rs.getLong("price_amount");
        boolean noPrice = rs.wasNull();
        return new Row(
                QueueItem.Kind.valueOf(rs.getString("kind")),
                rs.getObject("id", UUID.class),
                rs.getObject("listing_id", UUID.class),
                rs.getBoolean("pending"),
                rs.getBoolean("edited"),
                rs.getBoolean("held"),
                rs.getInt("reports"),
                reasons == null ? List.of() : Arrays.stream(reasons.split(",")).sorted().toList(),
                rs.getObject("risk_score", Integer.class),
                rs.getInt("priority"),
                rs.getTimestamp("waiting_since").toInstant(),
                rs.getString("title"),
                noPrice ? null : price,
                rs.getString("price_currency_code"),
                rs.getObject("leasing_monthly", Long.class),
                rs.getString("person_name"),
                role == null ? null : UserRole.valueOf(role),
                rs.getString("excerpt"),
                rs.getBoolean("trusted"),
                rs.getBoolean("low"),
                rs.getString("suggestion") == null ? null : AccountStep.valueOf(rs.getString("suggestion")));
    }

    // ---- the detail panel ------------------------------------------------------------------------

    /** The open reports on a listing, oldest first. */
    List<QueueReport> listingReports(UUID listingId) {
        return jdbc.query("""
                SELECT r.id, r.reason, r.note, r.created_at, r.good_faith, r.reporter_id, r.trusted_flagger,
                       coalesce(u.display_name, r.reporter_name) AS reporter_name, r.reporter_email, """ + LOW_UNTIL + """
                  FROM listing_report r
                  LEFT JOIN app_user u ON u.id = r.reporter_id
                 WHERE r.listing_id = :id AND r.resolution IS NULL
                 ORDER BY r.created_at, r.id""", new MapSqlParameterSource("id", listingId),
                (rs, n) -> report(rs, rs.getBoolean("good_faith"), rs.getString("reporter_email")));
    }

    /** The open reports on a message, oldest first. */
    List<QueueReport> messageReports(UUID messageId) {
        return jdbc.query("""
                SELECT r.id, r.reason, r.note, r.created_at, r.reporter_id, r.trusted_flagger,
                       u.display_name AS reporter_name, """ + LOW_UNTIL + """
                  FROM message_report r
                  JOIN app_user u ON u.id = r.reporter_id
                 WHERE r.message_id = :id AND r.resolution IS NULL
                 ORDER BY r.created_at, r.id""", new MapSqlParameterSource("id", messageId),
                (rs, n) -> report(rs, true, null));
    }

    /** Until when the reporter's reports are at the bottom of the queue, as a column. */
    private static final String LOW_UNTIL = """
            (SELECT max(d.ends_at) FROM statement_of_reasons d
              WHERE d.user_id = r.reporter_id AND d.restriction = 'REPORTS_DEPRIORITISED'
                AND d.reversed_at IS NULL AND d.ends_at > now()) AS low_until""";

    private QueueReport report(ResultSet rs, boolean goodFaith, String email) throws SQLException {
        UUID reporterId = rs.getObject("reporter_id", UUID.class);
        Timestamp lowUntil = rs.getTimestamp("low_until");
        return new QueueReport(rs.getObject("id", UUID.class), rs.getString("reason"), rs.getString("note"),
                rs.getTimestamp("created_at").toInstant(), rs.getString("reporter_name"), reporterId != null,
                goodFaith, reporterId != null ? recordOf(reporterId) : recordOfNotices(email),
                rs.getBoolean("trusted_flagger"), lowUntil == null ? null : lowUntil.toInstant());
    }

    /** An account's reports, on listings and on messages. */
    private QueueReport.ReporterRecord recordOf(UUID reporterId) {
        return jdbc.queryForObject("""
                SELECT count(*) AS total,
                       count(*) FILTER (WHERE resolution IN ('REMOVED', 'HIDDEN')) AS upheld,
                       count(*) FILTER (WHERE resolution = 'DISMISSED') AS dismissed
                  FROM (SELECT resolution FROM listing_report WHERE reporter_id = :id
                        UNION ALL
                        SELECT resolution FROM message_report WHERE reporter_id = :id) x""",
                new MapSqlParameterSource("id", reporterId), ModerationQueueRepository::record);
    }

    /** Notices from someone not signed in, by the address they confirmed. */
    private QueueReport.ReporterRecord recordOfNotices(String email) {
        return jdbc.queryForObject("""
                SELECT count(*) AS total,
                       count(*) FILTER (WHERE resolution = 'REMOVED') AS upheld,
                       count(*) FILTER (WHERE resolution = 'DISMISSED') AS dismissed
                  FROM listing_report WHERE reporter_id IS NULL AND lower(reporter_email) = lower(:email)""",
                new MapSqlParameterSource("email", email), ModerationQueueRepository::record);
    }

    private static QueueReport.ReporterRecord record(ResultSet rs, int n) throws SQLException {
        return new QueueReport.ReporterRecord(rs.getInt("total"), rs.getInt("upheld"), rs.getInt("dismissed"));
    }

    /** The author of a message. */
    Optional<UUID> senderOf(UUID messageId) {
        return jdbc.query("SELECT sender_id FROM message WHERE id = :id", new MapSqlParameterSource("id", messageId),
                (rs, n) -> rs.getObject("sender_id", UUID.class)).stream().findFirst();
    }

    /** A seller's, or a message author's, history. */
    Optional<SellerHistory> history(UUID userId) {
        MapSqlParameterSource id = new MapSqlParameterSource("id", userId);
        List<SellerHistory.Removal> removals = jdbc.query("""
                SELECT coalesce(ma.reason_code, 'OTHER') AS reason, count(*) AS n
                  FROM moderation_action ma
                  JOIN listing x ON x.id = ma.listing_id
                 WHERE x.seller_id = :id AND ma.action IN ('REJECT', 'REMOVE')
                   AND NOT EXISTS (SELECT 1 FROM moderation_action back
                                    WHERE back.listing_id = ma.listing_id AND back.action = 'REINSTATE'
                                      AND back.created_at > ma.created_at)
                 GROUP BY 1 ORDER BY 2 DESC, 1""", id,
                (rs, n) -> new SellerHistory.Removal(rs.getString("reason"), rs.getInt("n")));
        return jdbc.query("""
                SELECT u.id, u.display_name, u.role, u.status, u.created_at, p.verification_status,
                       (SELECT count(*) FROM listing x WHERE x.seller_id = u.id AND x.published_at IS NOT NULL)
                           AS published,
                       (SELECT count(*) FROM listing x WHERE x.seller_id = u.id AND x.deleted_at IS NULL
                               AND x.status = 'ACTIVE') AS online,
                       (SELECT count(*) FROM listing_report r JOIN listing x ON x.id = r.listing_id
                         WHERE x.seller_id = u.id AND r.resolution = 'REMOVED')
                     + (SELECT count(*) FROM message_report r JOIN message m ON m.id = r.message_id
                         WHERE m.sender_id = u.id AND r.resolution = 'HIDDEN') AS upheld,
                       (SELECT count(*) FROM listing_report r JOIN listing x ON x.id = r.listing_id
                         WHERE x.seller_id = u.id AND r.resolution = 'DISMISSED')
                     + (SELECT count(*) FROM message_report r JOIN message m ON m.id = r.message_id
                         WHERE m.sender_id = u.id AND r.resolution = 'DISMISSED') AS dismissed,
                       (SELECT count(*) FROM admin_user_action a
                         WHERE a.target_user_id = u.id AND a.action = 'SUSPEND') AS suspensions,
                       (SELECT max(a.created_at) FROM admin_user_action a
                         WHERE a.target_user_id = u.id AND a.action = 'SUSPEND') AS last_suspended
                  FROM app_user u
                  LEFT JOIN pro_profile p ON p.user_id = u.id
                 WHERE u.id = :id""", id, (rs, n) -> {
            Timestamp last = rs.getTimestamp("last_suspended");
            return new SellerHistory(rs.getObject("id", UUID.class), rs.getString("display_name"),
                    UserRole.valueOf(rs.getString("role")), UserStatus.valueOf(rs.getString("status")),
                    rs.getTimestamp("created_at").toInstant(), rs.getString("verification_status"),
                    rs.getInt("published"), rs.getInt("online"), removals, rs.getInt("upheld"),
                    rs.getInt("dismissed"), rs.getInt("suspensions"), last == null ? null : last.toInstant());
        }).stream().findFirst();
    }
}
