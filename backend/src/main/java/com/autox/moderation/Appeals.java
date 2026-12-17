package com.autox.moderation;

import com.autox.admin.AdminUserService;
import com.autox.api.error.ApiException;
import com.autox.common.UuidV7;
import com.autox.listing.ListingModerationService;
import com.autox.mail.EmailOutbox;
import com.autox.mail.EmailTemplates;
import com.autox.mail.EmailType;
import com.autox.mail.MailProperties;
import com.autox.throttle.ThrottleCounters;
import com.autox.throttle.ThrottleScope;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The internal complaint-handling system (DSA Art. 20): the person a decision restricted, or the
 * author of a report that was dismissed, contests it within six months; another moderator decides,
 * where there is one; the answer is e-mailed with its reasons.
 *
 * <ul>
 *   <li>One appeal per decision. A decision already undone, or older than six months, cannot be
 *       contested.</li>
 *   <li>A seller contests from their account (the statement of reasons); a reporter from the link in
 *       the outcome e-mail, signed in or not: the token is the authority.</li>
 *   <li>Reversing a restriction undoes it with the usual tools (the listing put back, the message
 *       shown, the account reactivated, the page shown), which marks the statement reversed.
 *       Reversing a dismissal puts the report back in the queue, where a moderator acts on it and
 *       the seller receives a statement of reasons as for any report.</li>
 *   <li>The moderator who took the contested decision cannot decide the appeal while another
 *       administrator could; with nobody else, they may, and the appeal records it.</li>
 * </ul>
 */
@Service
public class Appeals {

    private static final Logger log = LoggerFactory.getLogger(Appeals.class);

    /** Appeals an account or a link can send in a day: enough for every decision, not for a flood. */
    static final int PER_DAY = 10;

    private final NamedParameterJdbcTemplate jdbc;
    private final Statements statements;
    private final ReportNotices notices;
    private final ListingModerationService listings;
    private final AdminUserService users;
    private final ThrottleCounters counters;
    private final EmailOutbox outbox;
    private final String decisionsLink;
    private final String termsLink;

    public Appeals(NamedParameterJdbcTemplate jdbc, Statements statements, ReportNotices notices,
                   ListingModerationService listings, AdminUserService users, ThrottleCounters counters,
                   EmailOutbox outbox, MailProperties mail) {
        this.jdbc = jdbc;
        this.statements = statements;
        this.notices = notices;
        this.listings = listings;
        this.users = users;
        this.counters = counters;
        this.outbox = outbox;
        this.decisionsLink = mail.siteUrl() + "/mon-compte/decisions/";
        this.termsLink = mail.siteUrl() + "/conditions-generales#moderation";
    }

    // ---- the person a decision restricted --------------------------------------------------------

    /** Contests one of the caller's statements of reasons. */
    @Transactional
    public AppealSummary contestDecision(UUID userId, UUID statementId, String text) {
        StatementOfReasons statement = statements.get(userId, statementId);
        if (statement.reversedAt() != null) {
            throw ApiException.conflict("This decision has been undone: there is nothing to contest.");
        }
        Instant now = Instant.now();
        if (!now.isBefore(statement.contestableUntil())) {
            throw ApiException.conflict("The six months to contest this decision are over.");
        }
        allow(userId.toString());
        UUID original = jdbc.queryForObject("SELECT decided_by FROM statement_of_reasons WHERE id = :id",
                new MapSqlParameterSource("id", statementId), UUID.class);
        insert("statement_id", statementId, userId, null, text, original, now);
        log.info("Appeal against statement {} by user {}", statementId, userId);
        return new AppealSummary(AppealStatus.PENDING, now, null, null);
    }

    // ---- the author of a dismissed report ----------------------------------------------------------

    /** What a link from an outcome e-mail lets its holder contest. 404 for an unknown link. */
    @Transactional(readOnly = true)
    public ReportAppealView report(String token) {
        DismissedReport report = dismissed(token);
        return report.view();
    }

    /** Contests a dismissed report, from the link in its outcome e-mail. */
    @Transactional
    public AppealSummary contestReport(String token, String text) {
        DismissedReport report = dismissed(token);
        if (report.appeal() != null) {
            throw ApiException.conflict("This decision has already been contested.");
        }
        Instant now = Instant.now();
        if (!now.isBefore(Statements.contestableUntil(report.decidedAt()))) {
            throw ApiException.conflict("The six months to contest this decision are over.");
        }
        allow(report.id().toString());
        insert(report.subject() == ReportNotices.Subject.LISTING ? "listing_report_id" : "message_report_id",
                report.id(), report.reporterId(), report.reporterId() == null ? report.reporterEmail() : null, text,
                report.moderatorId(), now);
        log.info("Appeal against the dismissal of {} report {}", report.subject(), report.id());
        return new AppealSummary(AppealStatus.PENDING, now, null, null);
    }

    // ---- the administrators --------------------------------------------------------------------------

    /** Open appeals, oldest first. */
    @Transactional(readOnly = true)
    public List<AdminAppeal> open(UUID adminId, int limit, long offset) {
        boolean others = otherAdministrators(adminId);
        return jdbc.query(ADMIN_SELECT + " WHERE a.decision IS NULL ORDER BY a.created_at, a.id LIMIT :limit OFFSET :offset",
                new MapSqlParameterSource("limit", limit).addValue("offset", offset),
                (rs, n) -> adminAppeal(rs, adminId, others));
    }

    /** One open appeal, for the moderation queue's detail. 404 when it is decided or unknown. */
    @Transactional(readOnly = true)
    public AdminAppeal openOne(UUID adminId, UUID appealId) {
        boolean others = otherAdministrators(adminId);
        return jdbc.query(ADMIN_SELECT + " WHERE a.decision IS NULL AND a.id = :id",
                        new MapSqlParameterSource("id", appealId), (rs, n) -> adminAppeal(rs, adminId, others))
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Open appeal " + appealId));
    }

    @Transactional(readOnly = true)
    public long countOpen() {
        Long count = jdbc.queryForObject("SELECT count(*) FROM moderation_appeal WHERE decision IS NULL",
                new MapSqlParameterSource(), Long.class);
        return count == null ? 0 : count;
    }

    /** Decides an appeal, undoes the decision if it is reversed, and tells the person. */
    @Transactional
    public void decide(UUID adminId, UUID appealId, AppealDecision decision, String reasons) {
        Row appeal = jdbc.query("""
                        SELECT id, statement_id, listing_report_id, message_report_id, appellant_id, appellant_email,
                               original_moderator_id, decision
                          FROM moderation_appeal WHERE id = :id FOR UPDATE""",
                new MapSqlParameterSource("id", appealId), Appeals::row).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Appeal " + appealId));
        if (appeal.decided()) {
            throw ApiException.conflict("This appeal has already been decided.");
        }
        boolean same = adminId.equals(appeal.originalModeratorId());
        if (same && otherAdministrators(adminId)) {
            throw ApiException.conflict("You took the contested decision: another moderator decides the appeal.");
        }
        Instant now = Instant.now();
        String what;
        String outcome;
        String link;
        String linkLabel;
        if (appeal.statementId() != null) {
            StatementRef statement = statementRef(appeal.statementId());
            what = "la décision du " + StatementWording.day(statement.decidedAt()) + " : "
                    + lowerFirst(statement.summary());
            if (decision == AppealDecision.REVERSE) {
                undo(adminId, statement, now);
                outcome = undone(statement.restriction());
            } else {
                outcome = "Après un nouvel examen, nous maintenons cette décision.";
            }
            link = decisionsLink + appeal.statementId();
            linkLabel = "Voir la décision";
        } else {
            boolean listing = appeal.listingReportId() != null;
            UUID reportId = listing ? appeal.listingReportId() : appeal.messageReportId();
            String table = listing ? "listing_report" : "message_report";
            ReportNotices.Subject subject = listing ? ReportNotices.Subject.LISTING : ReportNotices.Subject.MESSAGE;
            UUID subjectId = jdbc.queryForObject("SELECT " + (listing ? "listing_id" : "message_id") + " FROM " + table
                    + " WHERE id = :id", new MapSqlParameterSource("id", reportId), UUID.class);
            what = "notre décision sur votre signalement de " + ReportNotices.what(subject, notices.titleOf(subject, subjectId));
            if (decision == AppealDecision.REVERSE) {
                // Back in the queue, where it is acted on like any report.
                jdbc.update("UPDATE " + table + " SET resolution = NULL, resolved_at = NULL, resolved_by = NULL"
                        + " WHERE id = :id", new MapSqlParameterSource("id", reportId));
                outcome = "Après un nouvel examen, nous revenons sur notre décision : votre signalement est de nouveau "
                        + "examiné par l’équipe de modération, qui prendra les mesures nécessaires. Nous vous "
                        + "tiendrons informé.";
            } else {
                outcome = "Après un nouvel examen, nous maintenons notre décision : le contenu reste visible.";
            }
            link = termsLink;
            linkLabel = "Nos conditions d’utilisation";
        }
        jdbc.update("""
                UPDATE moderation_appeal
                   SET decision = :decision, reasons = :reasons, decided_by = :admin, decided_at = :now,
                       same_moderator = :same
                 WHERE id = :id""", new MapSqlParameterSource("id", appealId)
                .addValue("decision", decision == AppealDecision.REVERSE ? "REVERSED" : "UPHELD")
                .addValue("reasons", reasons.strip()).addValue("admin", adminId).addValue("now", Timestamp.from(now))
                .addValue("same", same));
        Optional<String> address = appeal.appellantId() != null ? addressOf(appeal.appellantId())
                : Optional.ofNullable(appeal.appellantEmail());
        String finalOutcome = outcome;
        address.ifPresent(to -> outbox.enqueue(new EmailOutbox.Draft(to, EmailType.APPEAL_DECIDED,
                EmailTemplates.appealDecided(what, finalOutcome, reasons.strip(), OTHER_REMEDIES, link, linkLabel))));
        log.info("Appeal {} decided by admin {}: {}{}", appealId, adminId, decision, same ? " (same moderator)" : "");
    }

    static final String OTHER_REMEDIES = "Si vous n’êtes toujours pas d’accord, vous pouvez vous adresser à un "
            + "organisme de règlement extrajudiciaire des litiges certifié (article 21 du règlement sur les services "
            + "numériques), ou saisir le juge.";

    // ---- undoing a restriction -------------------------------------------------------------------

    private void undo(UUID adminId, StatementRef statement, Instant now) {
        if (statement.reversedAt() != null) {
            return;
        }
        String note = "Décision annulée à la suite d’une contestation.";
        switch (statement.restriction()) {
            case LISTING_REJECTED, LISTING_REMOVED -> {
                String status = jdbc.query("SELECT status FROM listing WHERE id = :id",
                        new MapSqlParameterSource("id", statement.subjectId()), (rs, n) -> rs.getString(1))
                        .stream().findFirst().orElse(null);
                if ("REMOVED".equals(status)) {
                    listings.reinstate(adminId, statement.subjectId(), note);
                } else {
                    // Deleted by its seller since, or put back already: the statement alone says it.
                    statements.reversed(statement.subjectId(), Set.of(statement.restriction()), now);
                }
            }
            case LISTING_HELD -> {
                String status = jdbc.query("SELECT status FROM listing WHERE id = :id",
                        new MapSqlParameterSource("id", statement.subjectId()), (rs, n) -> rs.getString(1))
                        .stream().findFirst().orElse(null);
                if ("PENDING_REVIEW".equals(status)) {
                    // Contested and upheld: the listing is published, as a moderator's approval would.
                    listings.approve(adminId, statement.subjectId(), note);
                } else {
                    // Decided meanwhile, or deleted by its seller: the statement alone says it.
                    statements.reversed(statement.subjectId(), Set.of(Restriction.LISTING_HELD), now);
                }
            }
            case MESSAGE_HIDDEN -> {
                jdbc.update("UPDATE message SET hidden_at = NULL, hidden_by = NULL WHERE id = :id",
                        new MapSqlParameterSource("id", statement.subjectId()));
                statements.reversed(statement.subjectId(), Set.of(Restriction.MESSAGE_HIDDEN), now);
            }
            case ACCOUNT_SUSPENDED -> {
                String status = jdbc.query("SELECT status FROM app_user WHERE id = :id",
                        new MapSqlParameterSource("id", statement.subjectId()), (rs, n) -> rs.getString(1))
                        .stream().findFirst().orElse(null);
                if ("SUSPENDED".equals(status)) {
                    users.reactivate(adminId, statement.subjectId(), note);
                } else {
                    // A 30-day suspension already over: the statement alone says it, and the ladder forgets the step.
                    statements.reversed(statement.subjectId(), Set.of(Restriction.ACCOUNT_SUSPENDED), now);
                }
            }
            case DEALER_PAGE_HIDDEN -> users.showDealerPage(adminId, statement.subjectId(), note);
            // Nothing else to undo: the statement reversed, the step no longer counts (and reports
            // deprioritised go back to their usual place at once).
            case ACCOUNT_WARNED, REPORTER_WARNED, REPORTS_DEPRIORITISED ->
                    statements.reversed(statement.subjectId(), Set.of(statement.restriction()), now);
        }
    }

    private static String undone(Restriction restriction) {
        return "Après un nouvel examen, nous annulons cette décision : " + switch (restriction) {
            case LISTING_REJECTED, LISTING_REMOVED -> "votre annonce est de nouveau visible, si elle n’a pas expiré entre-temps.";
            case LISTING_HELD -> "votre annonce est publiée.";
            case MESSAGE_HIDDEN -> "votre message est de nouveau visible.";
            case ACCOUNT_SUSPENDED -> "votre compte est réactivé.";
            case DEALER_PAGE_HIDDEN -> "votre page professionnelle est de nouveau visible.";
            case ACCOUNT_WARNED, REPORTER_WARNED -> "l’avertissement est retiré de votre dossier.";
            case REPORTS_DEPRIORITISED -> "vos signalements sont de nouveau examinés dans l’ordre habituel.";
        };
    }

    // ---- helpers ------------------------------------------------------------------------------------

    private void insert(String column, UUID subjectId, UUID appellantId, String appellantEmail, String text,
                        UUID originalModerator, Instant now) {
        int inserted = jdbc.update("INSERT INTO moderation_appeal (id, " + column + ", appellant_id, appellant_email,"
                        + " text, created_at, original_moderator_id)"
                        + " VALUES (:id, :subject, :appellant, :email, :text, :now, :moderator) ON CONFLICT DO NOTHING",
                new MapSqlParameterSource("id", UuidV7.generate()).addValue("subject", subjectId)
                        .addValue("appellant", appellantId).addValue("email", appellantEmail)
                        .addValue("text", text.strip()).addValue("now", Timestamp.from(now))
                        .addValue("moderator", originalModerator));
        if (inserted == 0) {
            throw ApiException.conflict("This decision has already been contested.");
        }
    }

    private void allow(String key) {
        Instant now = Instant.now();
        ThrottleCounters.WindowCount count = counters.recordInFixedWindow(ThrottleScope.APPEAL, key, now,
                Duration.ofDays(1));
        if (count.eventCount() > PER_DAY) {
            throw ApiException.rateLimited(Math.max(1, Duration.between(now, count.windowEndsAt()).toSeconds() + 1));
        }
    }

    private boolean otherAdministrators(UUID adminId) {
        Boolean any = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM app_user
                                WHERE role = 'ADMIN' AND id <> :id AND deleted_at IS NULL
                                  AND status NOT IN ('SUSPENDED', 'DELETED'))""",
                new MapSqlParameterSource("id", adminId), Boolean.class);
        return Boolean.TRUE.equals(any);
    }

    private Optional<String> addressOf(UUID userId) {
        return jdbc.query("SELECT email FROM app_user WHERE id = :id AND deleted_at IS NULL",
                new MapSqlParameterSource("id", userId), (rs, n) -> rs.getString(1)).stream().findFirst();
    }

    private StatementRef statementRef(UUID id) {
        return jdbc.query("SELECT restriction, subject_id, summary_text, decided_at, reversed_at FROM statement_of_reasons"
                        + " WHERE id = :id", new MapSqlParameterSource("id", id),
                (rs, n) -> new StatementRef(Restriction.valueOf(rs.getString("restriction")),
                        rs.getObject("subject_id", UUID.class), rs.getString("summary_text"),
                        rs.getTimestamp("decided_at").toInstant(),
                        rs.getTimestamp("reversed_at") == null ? null : rs.getTimestamp("reversed_at").toInstant()))
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Statement " + id));
    }

    private static String lowerFirst(String text) {
        return text == null || text.isEmpty() ? "" : Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }

    /** A dismissed report a link opens, listing or message. */
    private DismissedReport dismissed(String token) {
        String hash = LinkTokens.hash(token);
        List<DismissedReport> found = jdbc.query("""
                SELECT 'LISTING' AS subject, r.id, r.listing_id AS subject_id, r.reason, r.reporter_id, r.reporter_email,
                       r.resolved_at, r.resolved_by, r.resolution
                  FROM listing_report r WHERE r.appeal_token_hash = :hash
                UNION ALL
                SELECT 'MESSAGE', r.id, r.message_id, r.reason, r.reporter_id, NULL, r.resolved_at, r.resolved_by,
                       r.resolution
                  FROM message_report r WHERE r.appeal_token_hash = :hash""",
                new MapSqlParameterSource("hash", hash), (rs, n) -> {
                    ReportNotices.Subject subject = ReportNotices.Subject.valueOf(rs.getString("subject"));
                    UUID id = rs.getObject("id", UUID.class);
                    Timestamp resolved = rs.getTimestamp("resolved_at");
                    return new DismissedReport(subject, id, rs.getObject("subject_id", UUID.class),
                            rs.getString("reason"), rs.getObject("reporter_id", UUID.class),
                            rs.getString("reporter_email"), resolved == null ? null : resolved.toInstant(),
                            rs.getObject("resolved_by", UUID.class), null, null);
                });
        if (found.isEmpty()) {
            throw ApiException.notFound("Appeal link");
        }
        DismissedReport report = found.get(0);
        String column = report.subject() == ReportNotices.Subject.LISTING ? "listing_report_id" : "message_report_id";
        AppealSummary appeal = jdbc.query("SELECT created_at AS appeal_at, decision AS appeal_decision,"
                        + " decided_at AS appeal_decided_at, reasons AS appeal_reasons FROM moderation_appeal WHERE "
                        + column + " = :id", new MapSqlParameterSource("id", report.id()), (rs, n) -> summary(rs))
                .stream().findFirst().orElse(null);
        // Back in the queue after an appeal: no decision to show, but the appeal is.
        if (report.decidedAt() == null && appeal == null) {
            throw ApiException.notFound("Appeal link");
        }
        String title = notices.titleOf(report.subject(), report.subjectId());
        return new DismissedReport(report.subject(), report.id(), report.subjectId(), report.reason(),
                report.reporterId(), report.reporterEmail(), report.decidedAt(), report.moderatorId(), appeal,
                ReportNotices.what(report.subject(), title));
    }

    private record DismissedReport(ReportNotices.Subject subject, UUID id, UUID subjectId, String reason,
                                   UUID reporterId, String reporterEmail, Instant decidedAt, UUID moderatorId,
                                   AppealSummary appeal, String what) {

        ReportAppealView view() {
            return new ReportAppealView(what, decidedAt,
                    decidedAt == null ? null : Statements.contestableUntil(decidedAt), appeal);
        }
    }

    private record StatementRef(Restriction restriction, UUID subjectId, String summary, Instant decidedAt,
                                Instant reversedAt) {
    }

    private record Row(UUID id, UUID statementId, UUID listingReportId, UUID messageReportId, UUID appellantId,
                       String appellantEmail, UUID originalModeratorId, boolean decided) {
    }

    private static Row row(ResultSet rs, int n) throws SQLException {
        return new Row(rs.getObject("id", UUID.class), rs.getObject("statement_id", UUID.class),
                rs.getObject("listing_report_id", UUID.class), rs.getObject("message_report_id", UUID.class),
                rs.getObject("appellant_id", UUID.class), rs.getString("appellant_email"),
                rs.getObject("original_moderator_id", UUID.class), rs.getString("decision") != null);
    }

    /** The appeal columns of a row, aliased {@code appeal_*}; null when there is none. */
    static AppealSummary summary(ResultSet rs) throws SQLException {
        Timestamp at = rs.getTimestamp("appeal_at");
        if (at == null) {
            return null;
        }
        String decision = rs.getString("appeal_decision");
        Timestamp decided = rs.getTimestamp("appeal_decided_at");
        return new AppealSummary(decision == null ? AppealStatus.PENDING : AppealStatus.valueOf(decision),
                at.toInstant(), decided == null ? null : decided.toInstant(), rs.getString("appeal_reasons"));
    }

    private static final String ADMIN_SELECT = """
            SELECT a.id, a.created_at, a.text, a.original_moderator_id,
                   coalesce(u.display_name, lr.reporter_name) AS appellant_name,
                   om.display_name AS original_moderator_name,
                   s.restriction, s.subject_id AS statement_subject_id, s.summary_text, s.reason_label, s.facts,
                   s.decided_at AS statement_decided_at,
                   lr.listing_id, lr.reason AS listing_reason, lr.note AS listing_note, lr.resolved_at AS listing_resolved_at,
                   mr.message_id, mr.reason AS message_reason, mr.note AS message_note, mr.resolved_at AS message_resolved_at,
                   coalesce(sl.title, ll.title, ml.title) AS listing_title
              FROM moderation_appeal a
              LEFT JOIN app_user u ON u.id = a.appellant_id
              LEFT JOIN app_user om ON om.id = a.original_moderator_id
              LEFT JOIN statement_of_reasons s ON s.id = a.statement_id
              LEFT JOIN listing sl ON sl.id = s.subject_id AND s.restriction IN ('LISTING_REJECTED', 'LISTING_REMOVED')
              LEFT JOIN listing_report lr ON lr.id = a.listing_report_id
              LEFT JOIN listing ll ON ll.id = lr.listing_id
              LEFT JOIN message_report mr ON mr.id = a.message_report_id
              LEFT JOIN message m ON m.id = mr.message_id
              LEFT JOIN conversation c ON c.id = m.conversation_id
              LEFT JOIN listing ml ON ml.id = c.listing_id""";

    private static AdminAppeal adminAppeal(ResultSet rs, UUID adminId, boolean others) throws SQLException {
        UUID original = rs.getObject("original_moderator_id", UUID.class);
        boolean mine = adminId.equals(original);
        String restriction = rs.getString("restriction");
        AdminAppeal.Kind kind;
        UUID listingId;
        String contested;
        String reason;
        String details;
        Instant decidedAt;
        if (restriction != null) {
            kind = AdminAppeal.Kind.DECISION;
            Restriction r = Restriction.valueOf(restriction);
            listingId = r == Restriction.LISTING_REJECTED || r == Restriction.LISTING_REMOVED
                    || r == Restriction.LISTING_HELD
                    ? rs.getObject("statement_subject_id", UUID.class) : null;
            contested = rs.getString("summary_text");
            reason = rs.getString("reason_label");
            details = rs.getString("facts");
            decidedAt = rs.getTimestamp("statement_decided_at").toInstant();
        } else if (rs.getObject("listing_id", UUID.class) != null) {
            kind = AdminAppeal.Kind.LISTING_REPORT;
            listingId = rs.getObject("listing_id", UUID.class);
            contested = "Signalement classé sans suite : " + ReportNotices.what(ReportNotices.Subject.LISTING,
                    rs.getString("listing_title")) + ".";
            reason = com.autox.listing.report.ListingReportService.REASONS.get(
                    com.autox.listing.report.ListingReportReason.valueOf(rs.getString("listing_reason")));
            details = rs.getString("listing_note");
            Timestamp resolved = rs.getTimestamp("listing_resolved_at");
            decidedAt = resolved == null ? null : resolved.toInstant();
        } else {
            kind = AdminAppeal.Kind.MESSAGE_REPORT;
            listingId = null;
            contested = "Signalement classé sans suite : " + ReportNotices.what(ReportNotices.Subject.MESSAGE,
                    rs.getString("listing_title")) + ".";
            reason = StatementWording.MESSAGE_REASONS.get(
                    com.autox.messaging.MessageReportReason.valueOf(rs.getString("message_reason")));
            details = rs.getString("message_note");
            Timestamp resolved = rs.getTimestamp("message_resolved_at");
            decidedAt = resolved == null ? null : resolved.toInstant();
        }
        return new AdminAppeal(rs.getObject("id", UUID.class), kind,
                restriction == null ? null : Restriction.valueOf(restriction), rs.getTimestamp("created_at").toInstant(),
                rs.getString("appellant_name"), rs.getString("text"), contested, reason, details, decidedAt, listingId,
                rs.getString("original_moderator_name"), mine, mine && others);
    }
}
