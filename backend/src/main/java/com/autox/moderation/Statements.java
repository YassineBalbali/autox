package com.autox.moderation;

import com.autox.api.error.ApiException;
import com.autox.common.UuidV7;
import com.autox.listing.ModerationReason;
import com.autox.mail.EmailOutbox;
import com.autox.mail.EmailTemplates;
import com.autox.mail.EmailType;
import com.autox.mail.MailProperties;
import com.autox.messaging.MessageReportReason;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.Period;
import java.time.ZoneOffset;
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
 * Statements of reasons (DSA Art. 17): one for every restriction a moderator imposes, written to
 * {@code statement_of_reasons} and e-mailed to the person concerned in the decision's transaction
 * (the outbox sends it once that commits). The person reads them in their account.
 *
 * <p>Callers: {@code ListingModerationService} (a listing refused or taken down),
 * {@code MessagingService} (a message hidden), {@code AdminUserService} (an account suspended, a
 * dealer page hidden). Undoing a decision marks its statement reversed; nothing is deleted then.
 */
@Service
public class Statements {

    private static final Logger log = LoggerFactory.getLogger(Statements.class);

    /** How long a decision can be contested (Art. 20(1): at least six months). */
    public static final Period CONTEST_PERIOD = Period.ofMonths(6);

    /** The column's bound (ck_sor_facts). */
    static final int MAX_FACTS = 2000;

    private final NamedParameterJdbcTemplate jdbc;
    private final EmailOutbox outbox;
    private final String decisionsLink;

    public Statements(NamedParameterJdbcTemplate jdbc, EmailOutbox outbox, MailProperties mail) {
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.decisionsLink = mail.siteUrl() + "/mon-compte/decisions/";
    }

    /** What led to a decision: the first open report, when there was one. */
    public record Trigger(DecisionSource source, Instant noticeReceivedAt) {

        public static Trigger of(Optional<Instant> firstReport) {
            return firstReport.map(at -> new Trigger(DecisionSource.USER_NOTICE, at))
                    .orElse(new Trigger(DecisionSource.OWN_INITIATIVE, null));
        }
    }

    /** A listing refused or taken down. {@code facts}: what the moderator wrote for the seller, or null. */
    public StatementOfReasons listing(UUID moderatorId, UUID sellerId, UUID listingId, String title, boolean rejected,
                                      ModerationReason reason, String facts, Trigger trigger, Instant at) {
        return issue(moderatorId, sellerId, rejected ? Restriction.LISTING_REJECTED : Restriction.LISTING_REMOVED, listingId,
                title, reason.name(), StatementWording.LISTING_REASONS.get(reason), facts,
                StatementWording.listingRule(reason), trigger, at);
    }

    /**
     * A message hidden, its sender told. {@code reason}: the first report's; the label names the
     * message by its date and the listing its conversation is about.
     */
    public Optional<StatementOfReasons> message(UUID moderatorId, UUID messageId, MessageReportReason reason,
                                                Trigger trigger, Instant at) {
        return jdbc.query("""
                        SELECT m.sender_id, m.created_at, l.title
                          FROM message m JOIN conversation c ON c.id = m.conversation_id
                          LEFT JOIN listing l ON l.id = c.listing_id
                         WHERE m.id = :id""", new MapSqlParameterSource("id", messageId),
                        (rs, n) -> {
                            String title = rs.getString("title");
                            String label = "du " + StatementWording.day(rs.getTimestamp("created_at").toInstant())
                                    + (title == null ? "" : ", dans la conversation à propos de « " + title + " »");
                            return new Object[] {rs.getObject("sender_id", UUID.class), label};
                        })
                .stream().findFirst()
                .map(found -> issue(moderatorId, (UUID) found[0], Restriction.MESSAGE_HIDDEN, messageId, (String) found[1],
                        reason.name(), StatementWording.MESSAGE_REASONS.get(reason), null,
                        StatementWording.messageRule(), trigger, at));
    }

    /** An account suspended. {@code reason}: the administrator's, as typed: it is the facts. */
    public StatementOfReasons suspension(UUID adminId, UUID userId, String reason, Instant at) {
        return issue(adminId, userId, Restriction.ACCOUNT_SUSPENDED, userId, null, null, null, reason,
                StatementWording.accountRule(), new Trigger(DecisionSource.OWN_INITIATIVE, null), at);
    }

    /**
     * A suspension the repeat-offender ladder suggested and a moderator decided (D11): for 30 days
     * ({@code endsAt} set), or definitively ({@code endsAt} null). {@code facts}: what the person reads.
     */
    public StatementOfReasons ladderSuspension(UUID adminId, UUID userId, String facts, Instant endsAt, Instant at) {
        return ladder(adminId, userId, Restriction.ACCOUNT_SUSPENDED, facts, endsAt, endsAt == null, at);
    }

    /** The ladder's first step: a warning, the account not restricted (D11). */
    public StatementOfReasons warning(UUID adminId, UUID userId, String facts, Instant at) {
        return ladder(adminId, userId, Restriction.ACCOUNT_WARNED, facts, null, false, at);
    }

    /** Someone whose reports are mostly unfounded, warned (Art. 23(2)). */
    public StatementOfReasons reporterWarning(UUID adminId, UUID userId, String facts, Instant at) {
        return issue(adminId, userId, Restriction.REPORTER_WARNED, userId, null, null, StatementWording.UNFOUNDED_REPORTS,
                facts, StatementWording.reporterRule(), new Trigger(DecisionSource.AUTOMATED_DETECTION, null),
                StatementWording.reporterTrigger(), false, null, false, at);
    }

    /** Their reports examined after the others until {@code endsAt} (Art. 23(2)). Not a ban. */
    public StatementOfReasons reportsDeprioritised(UUID adminId, UUID userId, String facts, Instant endsAt, Instant at) {
        return issue(adminId, userId, Restriction.REPORTS_DEPRIORITISED, userId, null, null,
                StatementWording.UNFOUNDED_REPORTS, facts, StatementWording.reporterRule(),
                new Trigger(DecisionSource.AUTOMATED_DETECTION, null), StatementWording.reporterTrigger(), false,
                endsAt, false, at);
    }

    private StatementOfReasons ladder(UUID adminId, UUID userId, Restriction restriction, String facts, Instant endsAt,
                                      boolean definitive, Instant at) {
        // The count that suggested it is automatic; the decision is a moderator's (Art. 17(3)(c)).
        return issue(adminId, userId, restriction, userId, null, null, StatementWording.REPEATED_REMOVALS, facts,
                StatementWording.ladderRule(), new Trigger(DecisionSource.AUTOMATED_DETECTION, null),
                StatementWording.ladderTrigger(), false, endsAt, definitive, at);
    }

    /** A dealer page hidden. {@code reason}: the administrator's, as typed. */
    public StatementOfReasons dealerPage(UUID adminId, UUID userId, String reason, Instant at) {
        return issue(adminId, userId, Restriction.DEALER_PAGE_HIDDEN, userId, null, null, null, reason,
                StatementWording.dealerPageRule(), new Trigger(DecisionSource.OWN_INITIATIVE, null), at);
    }

    /**
     * A listing held by detection for over 24 hours (decision D3): its seller is told it is being
     * checked, and how to contest the hold. Not why: that would teach the scam (plan §1.2).
     */
    public StatementOfReasons held(UUID sellerId, UUID listingId, String title, Instant at) {
        return issue(null, sellerId, Restriction.LISTING_HELD, listingId, title, null, "Vérification avant publication",
                null, StatementWording.heldRule(), new Trigger(DecisionSource.AUTOMATED_DETECTION, null),
                StatementWording.heldTrigger(), true, null, false, at);
    }

    /** The decision on this subject was undone: its open statements say so. */
    public int reversed(UUID subjectId, Set<Restriction> restrictions, Instant at) {
        return jdbc.update("""
                UPDATE statement_of_reasons SET reversed_at = :at
                 WHERE subject_id = :subject AND reversed_at IS NULL AND restriction IN (:restrictions)
                """, new MapSqlParameterSource("subject", subjectId).addValue("at", Timestamp.from(at))
                .addValue("restrictions", restrictions.stream().map(Enum::name).toList()));
    }

    /** The person's own statements, newest first. */
    @Transactional(readOnly = true)
    public List<StatementOfReasons> of(UUID userId) {
        return jdbc.query(SELECT + " WHERE s.user_id = :user ORDER BY s.decided_at DESC, s.id DESC",
                new MapSqlParameterSource("user", userId), Statements::row);
    }

    /** One of the person's own statements; 404 for anyone else's. */
    @Transactional(readOnly = true)
    public StatementOfReasons get(UUID userId, UUID id) {
        return jdbc.query(SELECT + " WHERE s.user_id = :user AND s.id = :id",
                        new MapSqlParameterSource("user", userId).addValue("id", id), Statements::row)
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Statement " + id));
    }

    /** Every statement decided in [from, to), oldest first: the administrators' export. */
    @Transactional(readOnly = true)
    public List<StatementOfReasons> decidedBetween(Instant from, Instant to) {
        return jdbc.query(SELECT + " WHERE s.decided_at >= :from AND s.decided_at < :to ORDER BY s.decided_at, s.id",
                new MapSqlParameterSource("from", Timestamp.from(from)).addValue("to", Timestamp.from(to)),
                Statements::row);
    }

    public static Instant contestableUntil(Instant decidedAt) {
        return decidedAt.atOffset(ZoneOffset.UTC).plus(CONTEST_PERIOD).toInstant();
    }

    private StatementOfReasons issue(UUID moderatorId, UUID userId, Restriction restriction, UUID subjectId, String subjectLabel,
                                     String reasonCode, String reasonLabel, String facts, String rule,
                                     Trigger trigger, Instant at) {
        return issue(moderatorId, userId, restriction, subjectId, subjectLabel, reasonCode, reasonLabel, facts, rule,
                trigger, StatementWording.trigger(trigger.source(), trigger.noticeReceivedAt(), false), false, null,
                false, at);
    }

    /**
     * {@code automatedDecision}: the restriction itself was applied by automatic means (a hold).
     * {@code endsAt}: when a time-limited restriction ends. {@code definitive}: a suspension said to be final.
     */
    private StatementOfReasons issue(UUID moderatorId, UUID userId, Restriction restriction, UUID subjectId, String subjectLabel,
                                     String reasonCode, String reasonLabel, String facts, String rule,
                                     Trigger trigger, String triggerText, boolean automatedDecision, Instant endsAt,
                                     boolean definitive, Instant at) {
        String stripped = facts == null || facts.isBlank() ? null : facts.strip();
        String kept = stripped == null || stripped.length() <= MAX_FACTS ? stripped : stripped.substring(0, MAX_FACTS - 1) + "…";
        UUID id = UuidV7.generate();
        String summary = StatementWording.summary(restriction, subjectLabel, endsAt, definitive);
        boolean automatedDetection = trigger.source() == DecisionSource.AUTOMATED_DETECTION;
        jdbc.update("""
                INSERT INTO statement_of_reasons
                       (id, user_id, restriction, subject_id, subject_label, reason_code, summary_text, reason_label,
                        trigger_text, facts, ground, rule_text, source, automated_detection, automated_decision,
                        notice_received_at, decided_at, decided_by, ends_at)
                VALUES (:id, :user, :restriction, :subject, :label, :reason, :summary, :reasonLabel,
                        :trigger, :facts, 'CONTRACTUAL', :rule, :source, :automatedDetection, :automatedDecision,
                        :notice, :at, :moderator, :endsAt)
                """, new MapSqlParameterSource("id", id)
                .addValue("user", userId).addValue("restriction", restriction.name())
                .addValue("subject", subjectId).addValue("label", subjectLabel).addValue("reason", reasonCode)
                .addValue("summary", summary).addValue("reasonLabel", reasonLabel).addValue("trigger", triggerText)
                .addValue("facts", kept).addValue("rule", rule).addValue("source", trigger.source().name())
                .addValue("automatedDetection", automatedDetection).addValue("automatedDecision", automatedDecision)
                .addValue("notice", trigger.noticeReceivedAt() == null ? null : Timestamp.from(trigger.noticeReceivedAt()))
                .addValue("at", Timestamp.from(at)).addValue("moderator", moderatorId)
                .addValue("endsAt", endsAt == null ? null : Timestamp.from(endsAt)));

        StatementOfReasons statement = new StatementOfReasons(id, restriction, subjectId, subjectLabel, summary,
                reasonCode, reasonLabel, kept, triggerText, DecisionGround.CONTRACTUAL, rule, trigger.source(),
                automatedDetection, automatedDecision, trigger.noticeReceivedAt(), at, null, endsAt, contestableUntil(at), null);
        // The address as it is now; an account already deleted has none to write to.
        jdbc.query("SELECT email FROM app_user WHERE id = :id AND deleted_at IS NULL",
                        new MapSqlParameterSource("id", userId), (rs, n) -> rs.getString("email"))
                .stream().findFirst()
                .ifPresent(address -> outbox.enqueue(new EmailOutbox.Draft(address, EmailType.STATEMENT_OF_REASONS,
                        EmailTemplates.statementOfReasons(statement.summary(), statement.reasonLabel(),
                                statement.facts(), statement.trigger(), statement.rule(),
                                StatementWording.contest(statement.contestableUntil()), decisionsLink + id,
                                subject(restriction)))));
        log.info("Statement of reasons {} ({}) issued to user {} for {}", id, restriction, userId, subjectId);
        return statement;
    }

    private static String subject(Restriction restriction) {
        return switch (restriction) {
            case LISTING_REJECTED -> "Votre annonce a été refusée";
            case LISTING_REMOVED -> "Votre annonce a été retirée";
            case LISTING_HELD -> "Votre annonce est en cours de vérification";
            case MESSAGE_HIDDEN -> "Un de vos messages a été masqué";
            case ACCOUNT_SUSPENDED -> "Votre compte AutoX est suspendu";
            case DEALER_PAGE_HIDDEN -> "Votre page professionnelle est masquée";
            case ACCOUNT_WARNED -> "Avertissement concernant votre compte AutoX";
            case REPORTER_WARNED -> "Avertissement concernant vos signalements";
            case REPORTS_DEPRIORITISED -> "Vos signalements seront examinés après les autres";
        };
    }

    private static final String SELECT = """
            SELECT s.id, s.restriction, s.subject_id, s.subject_label, s.summary_text, s.reason_code, s.reason_label,
                   s.facts, s.trigger_text, s.ground, s.rule_text, s.source, s.automated_detection,
                   s.automated_decision, s.notice_received_at, s.decided_at, s.reversed_at, s.ends_at,
                   a.created_at AS appeal_at, a.decision AS appeal_decision, a.decided_at AS appeal_decided_at,
                   a.reasons AS appeal_reasons
              FROM statement_of_reasons s
              LEFT JOIN moderation_appeal a ON a.statement_id = s.id""";

    private static StatementOfReasons row(ResultSet rs, int n) throws SQLException {
        Instant decided = rs.getTimestamp("decided_at").toInstant();
        Timestamp notice = rs.getTimestamp("notice_received_at");
        Timestamp reversed = rs.getTimestamp("reversed_at");
        Timestamp ends = rs.getTimestamp("ends_at");
        return new StatementOfReasons(rs.getObject("id", UUID.class), Restriction.valueOf(rs.getString("restriction")),
                rs.getObject("subject_id", UUID.class), rs.getString("subject_label"), rs.getString("summary_text"),
                rs.getString("reason_code"), rs.getString("reason_label"), rs.getString("facts"),
                rs.getString("trigger_text"), DecisionGround.valueOf(rs.getString("ground")), rs.getString("rule_text"),
                DecisionSource.valueOf(rs.getString("source")), rs.getBoolean("automated_detection"),
                rs.getBoolean("automated_decision"), notice == null ? null : notice.toInstant(), decided,
                reversed == null ? null : reversed.toInstant(), ends == null ? null : ends.toInstant(),
                contestableUntil(decided), Appeals.summary(rs));
    }
}
