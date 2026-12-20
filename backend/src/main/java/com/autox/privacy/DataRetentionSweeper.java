package com.autox.privacy;

import com.autox.scheduling.ScheduledTaskCoordinator;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import com.autox.moderation.risk.ContactFingerprints;
import com.autox.moderation.risk.PhotoFingerprints;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * How long deleted listings, conversations, the administration log and the « Pro vérifié » decision log are kept, applied once a day. The privacy page
 * states these rules; a change here is a change there.
 *
 * <ul>
 *   <li><b>A listing its seller deleted</b> is hidden at once, and erased with its photos
 *       {@link #DELETED_LISTINGS} later: time to undo a mistake on request, and for a moderator to
 *       look into a report about it.</li>
 *   <li><b>A conversation</b>, with its messages, is erased {@link #CONVERSATIONS} after its last
 *       message: a sale is long over by then. Not while one of its messages is under an open
 *       report: the moderator decides first.</li>
 *   <li><b>The text of a deleted account's messages</b> is erased once no open report holds it
 *       back ({@link AccountDeletionService} erases the rest at the deletion itself).</li>
 *   <li><b>The administration log</b> (admin_user_action: suspensions, reactivations, role changes)
 *       is deleted {@link #ADMIN_ACTIONS} after each action: long enough to answer for a decision,
 *       not kept for ever. Moderation decisions on listings are not concerned: they carry no
 *       personal data and belong to the listing's history.</li>
 *   <li><b>The « Pro vérifié » decision log</b> of a professional (pro_verification_decision: the
 *       SIRET and company name checked, each decision) is kept while the account exists and
 *       {@link #PRO_DECISIONS_AFTER_DELETION} after it is deleted, the traceability of traders the
 *       DSA asks for (Art. 30), then deleted.</li>
 *   <li><b>Statements of reasons</b> (statement_of_reasons: the moderation decisions sent to the
 *       person concerned) are deleted {@link #STATEMENTS} after the decision: well past the six
 *       months in which it can be contested. The decision itself stays in the listing's history
 *       (moderation_action) or the administration log.</li>
 *   <li><b>Notices from people not signed in</b> (listing_report without an account: a name, an
 *       address, a text) are deleted {@link #NOTICES} after they were decided; those never
 *       confirmed (pending_notice) when their link expires.</li>
 *   <li><b>Appeals</b> (moderation_appeal) are deleted {@link #APPEALS} after they were decided.</li>
 * </ul>
 */
@Component
public class DataRetentionSweeper {

    private static final Logger log = LoggerFactory.getLogger(DataRetentionSweeper.class);

    static final Duration DELETED_LISTINGS = Duration.ofDays(30);
    static final Duration CONVERSATIONS = Duration.ofDays(365);
    /** Matches the bound in the trigger on admin_user_action (V27). */
    static final Duration ADMIN_ACTIONS = Duration.ofDays(365);
    /** Matches the bound in the trigger on pro_verification_decision (V34). */
    static final Period PRO_DECISIONS_AFTER_DELETION = Period.ofMonths(6);
    static final Duration STATEMENTS = Duration.ofDays(365);
    static final Duration NOTICES = Duration.ofDays(365);
    static final Duration APPEALS = Duration.ofDays(365);
    /** A suggestion a moderator dismissed (M6): the ladder's window, after which it would not count anyway. */
    static final Duration DISMISSED_SUGGESTIONS = Duration.ofDays(365);
    /** Detection's flags and holds, for the yearly figures: the year they belong to, and the next. */
    static final Duration DETECTION_EVENTS = Duration.ofDays(2 * 365);
    /** A phone not opened signed in for this long stops being notified (docs/features-plan.md, 4.4). */
    static final Duration PUSH_DEVICES = Duration.ofDays(60);
    /** Sent or failed notifications. */
    static final Duration PUSH_OUTBOX = Duration.ofDays(7);
    /** « Pour vous » daily click counts (D13): 13 months, a month against the same month a year before. */
    static final java.time.Period RECOMMENDATION_CLICKS = java.time.Period.ofMonths(13);

    private final NamedParameterJdbcTemplate jdbc;
    private final ListingPurge listings;
    private final PhotoFingerprints photos;
    private final ContactFingerprints contacts;
    private final ScheduledTaskCoordinator coordinator;
    private final TransactionTemplate transactions;

    public DataRetentionSweeper(NamedParameterJdbcTemplate jdbc, ListingPurge listings,
                                ScheduledTaskCoordinator coordinator, PlatformTransactionManager transactionManager,
                                PhotoFingerprints photos, ContactFingerprints contacts) {
        this.jdbc = jdbc;
        this.listings = listings;
        this.photos = photos;
        this.contacts = contacts;
        this.coordinator = coordinator;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /** Daily, at night, on one instance at a time. */
    @Scheduled(cron = "${autox.scheduling.data-retention-cron}", zone = "Europe/Paris")
    public void sweep() {
        coordinator.runExclusively("data-retention", () -> apply(Instant.now()));
    }

    /** What one run erased. */
    public record Swept(int listings, int objects, int conversations, int messagesErased, int adminActions,
                        int proDecisions, int statements, int notices, int pendingNotices, int appeals,
                        int fingerprints) {
    }

    /** One run, as of {@code now}, in one transaction. Called by {@link #sweep()}, and by tests with a clock of their own. */
    public Swept apply(Instant now) {
        return transactions.execute(status -> applyInTransaction(now));
    }

    private Swept applyInTransaction(Instant now) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("listingsBefore", Timestamp.from(now.minus(DELETED_LISTINGS)))
                .addValue("conversationsBefore", Timestamp.from(now.minus(CONVERSATIONS)))
                .addValue("adminActionsBefore", Timestamp.from(now.minus(ADMIN_ACTIONS)))
                .addValue("proAccountsDeletedBefore", Timestamp.from(
                        now.atOffset(ZoneOffset.UTC).minus(PRO_DECISIONS_AFTER_DELETION).toInstant()))
                .addValue("statementsBefore", Timestamp.from(now.minus(STATEMENTS)))
                .addValue("noticesBefore", Timestamp.from(now.minus(NOTICES)))
                .addValue("appealsBefore", Timestamp.from(now.minus(APPEALS)))
                .addValue("now", Timestamp.from(now));

        ListingPurge.Purged purged = listings.purge(jdbc.queryForList(
                "SELECT id FROM listing WHERE deleted_at < :listingsBefore", params, UUID.class));

        int conversations = jdbc.update("""
                DELETE FROM conversation c
                 WHERE c.last_message_at < :conversationsBefore
                   AND NOT EXISTS (SELECT 1 FROM message m JOIN message_report r ON r.message_id = m.id
                                    WHERE m.conversation_id = c.id AND r.resolution IS NULL)
                """, params);

        int erased = jdbc.update("""
                UPDATE message m SET body = NULL, erased_at = :now
                  FROM app_user u
                 WHERE u.id = m.sender_id AND u.status = 'DELETED' AND m.body IS NOT NULL
                   AND NOT EXISTS (SELECT 1 FROM message_report r WHERE r.message_id = m.id AND r.resolution IS NULL)
                """, params);

        // The trigger on admin_user_action refuses a row younger than a year, whatever asks.
        int adminActions = jdbc.update("DELETE FROM admin_user_action WHERE created_at < :adminActionsBefore", params);

        // The trigger refuses a row whose account was deleted less than six months ago, whatever asks.
        int proDecisions = jdbc.update("""
                DELETE FROM pro_verification_decision d
                 USING app_user u
                 WHERE u.id = d.pro_user_id AND u.deleted_at < :proAccountsDeletedBefore
                """, params);

        int statements = jdbc.update("DELETE FROM statement_of_reasons WHERE decided_at < :statementsBefore", params);

        int appeals = jdbc.update("DELETE FROM moderation_appeal WHERE decided_at < :appealsBefore", params);
        int notices = jdbc.update(
                "DELETE FROM listing_report WHERE reporter_id IS NULL AND resolved_at < :noticesBefore", params);
        int pending = jdbc.update("DELETE FROM pending_notice WHERE expires_at < :now", params);
        // Detection's fingerprints: a deleted listing's photos after 90 days, a deleted suspended
        // account's contact digests after 12 months.
        int fingerprints = photos.purge(now) + contacts.purge(now);
        int dismissals = jdbc.update("DELETE FROM account_suggestion_dismissal WHERE dismissed_at < :dismissalsBefore",
                new MapSqlParameterSource("dismissalsBefore", Timestamp.from(now.minus(DISMISSED_SUGGESTIONS))));
        int events = jdbc.update("DELETE FROM detection_event WHERE at < :eventsBefore",
                new MapSqlParameterSource("eventsBefore", Timestamp.from(now.minus(DETECTION_EVENTS))));
        if (dismissals + events > 0) {
            log.info("Retention: erased {} dismissed suggestion(s) and {} detection event(s)", dismissals, events);
        }
        int devices = jdbc.update("DELETE FROM push_device WHERE last_seen_at < :devicesBefore",
                new MapSqlParameterSource("devicesBefore", Timestamp.from(now.minus(PUSH_DEVICES))));
        int pushes = jdbc.update("DELETE FROM outbox_push WHERE status <> 'PENDING' AND created_at < :pushesBefore",
                new MapSqlParameterSource("pushesBefore", Timestamp.from(now.minus(PUSH_OUTBOX))));
        if (devices + pushes > 0) {
            log.info("Retention: erased {} phone(s) unused for 60 days and {} sent notification(s)", devices, pushes);
        }
        int clickDays = jdbc.update("DELETE FROM recommendation_click_day WHERE day < :clicksBefore",
                new MapSqlParameterSource("clicksBefore",
                        java.time.LocalDate.ofInstant(now, java.time.ZoneId.of("Europe/Paris")).minus(RECOMMENDATION_CLICKS)));
        if (clickDays > 0) {
            log.info("Retention: erased {} daily « Pour vous » click count(s) over 13 months old", clickDays);
        }

        Swept swept = new Swept(purged.listings(), purged.objects(), conversations, erased, adminActions, proDecisions,
                statements, notices, pending, appeals, fingerprints);
        if (swept.listings() + swept.conversations() + swept.messagesErased() + swept.adminActions()
                + swept.proDecisions() + swept.statements() + notices + pending + appeals + fingerprints > 0) {
            log.info("Retention: erased {} deleted listing(s) ({} stored object(s)), {} conversation(s), "
                    + "the text of {} message(s) from deleted accounts, {} administration log entr(ies), "
                    + "{} « Pro vérifié » decision(s) of accounts deleted over six months ago, "
                    + "{} statement(s) of reasons over a year old, {} notice(s) and {} appeal(s) decided over a "
                    + "year ago, {} unconfirmed notice(s), {} detection fingerprint(s)",
                    swept.listings(), swept.objects(), swept.conversations(), swept.messagesErased(),
                    swept.adminActions(), swept.proDecisions(), swept.statements(), notices, appeals, pending,
                    fingerprints);
        }
        return swept;
    }
}
