package com.autox.moderation.queue;

import com.autox.admin.AdminUserService;
import com.autox.api.error.ApiException;
import com.autox.common.UuidV7;
import com.autox.listing.ListingModerationService;
import com.autox.listing.ModerationActionType;
import com.autox.listing.dto.ModeratedListing;
import com.autox.messaging.MessagingService;
import com.autox.moderation.AdminAppeal;
import com.autox.moderation.Appeals;
import com.autox.moderation.ReportNotices;
import com.autox.moderation.StatementWording;
import com.autox.moderation.Statements;
import com.autox.listing.ModerationReason;
import com.autox.moderation.risk.ListingRiskScorer;
import com.autox.search.ListingSearchRepository;
import com.autox.storage.ObjectStorage;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * « Modération »: one list for everything that needs a moderator, whatever brought it there — a
 * listing awaiting review (or edited since it was accepted), reports on a listing or on a message,
 * detection's flag, an appeal.
 *
 * <p><b>The order</b>: the priority — detection's score plus {@value ModerationQueueRepository#PER_REPORT}
 * per open report, an appeal or an account counting as a listing just flagged — then the oldest first.
 * Held listings first, then trusted flaggers' reports; a row whose only reports come from someone whose
 * reports are at the bottom for now (Art. 23(2)) goes last.
 *
 * <p><b>Accounts</b> (Art. 23, decision D11): a seller whose refusals and removals call for the ladder's
 * next step, or someone whose reports are mostly unfounded, is a row with the step suggested. Never
 * applied by itself: {@link #applyStep} is a moderator's decision, with a statement of reasons the
 * person can contest; {@link #dismissStep} leaves it until something new happens.
 *
 * <p><b>The decisions</b> stay where they were: refusing, taking down, reinstating
 * ({@code /admin/listings}), hiding or dismissing a message ({@code /admin/message-reports}), deciding an
 * appeal ({@code /admin/appeals}), suspending ({@code /admin/users}); each writes the log and sends what
 * it sends. The queue adds one: {@link #keep}, a listing accepted and its reports dismissed at once.
 * None works on several rows at a time.
 */
@Service
public class ModerationQueue {

    private final ModerationQueueRepository queue;
    private final ListingModerationService moderation;
    private final MessagingService messaging;
    private final Appeals appeals;
    private final ReportNotices notices;
    private final ListingSearchRepository listings;
    private final ObjectStorage storage;
    private final AccountSuggestions suggestions;
    private final Statements statements;
    private final AdminUserService users;
    private final NamedParameterJdbcTemplate jdbc;

    public ModerationQueue(ModerationQueueRepository queue, ListingModerationService moderation,
                           MessagingService messaging, Appeals appeals, ReportNotices notices,
                           ListingSearchRepository listings, ObjectStorage storage, AccountSuggestions suggestions,
                           Statements statements, AdminUserService users, NamedParameterJdbcTemplate jdbc) {
        this.suggestions = suggestions;
        this.statements = statements;
        this.users = users;
        this.jdbc = jdbc;
        this.queue = queue;
        this.moderation = moderation;
        this.messaging = messaging;
        this.appeals = appeals;
        this.notices = notices;
        this.listings = listings;
        this.storage = storage;
    }

    @Transactional(readOnly = true)
    public QueuePage list(QueueFilter filter, int page, int size) {
        List<ModerationQueueRepository.Row> rows = queue.page(filter, size, (long) page * size);
        Map<UUID, String> covers = covers(rows.stream().map(ModerationQueueRepository.Row::listingId)
                .filter(Objects::nonNull).distinct().toList());
        List<QueueItem> items = rows.stream().map(row -> item(row, covers.get(row.listingId()))).toList();
        long total = queue.count(filter);
        long[] all = new long[1];
        Map<QueueItem.Source, Long> bySource = queue.bySource(all);
        return new QueuePage(items, page, size, total, (long) (page + 1) * size < total, all[0], bySource);
    }

    @Transactional(readOnly = true)
    public QueueListing listing(UUID listingId) {
        ModeratedListing listing = moderation.get(listingId);
        return new QueueListing(listing, queue.listingReports(listingId),
                queue.history(listing.seller().id()).orElseThrow());
    }

    @Transactional(readOnly = true)
    public QueueMessage message(UUID messageId) {
        UUID sender = queue.senderOf(messageId).orElseThrow(() -> ApiException.notFound("Message " + messageId));
        return new QueueMessage(messaging.openReportOn(messageId), queue.messageReports(messageId),
                queue.history(sender).orElseThrow());
    }

    /** An account's detail panel: the suggestion and what it rests on. 404 for an unknown account. */
    @Transactional(readOnly = true)
    public QueueAccount account(UUID userId) {
        SellerHistory history = queue.history(userId).orElseThrow(() -> ApiException.notFound("User " + userId));
        Boolean trusted = jdbc.queryForObject("SELECT trusted_flagger FROM app_user WHERE id = :id",
                new MapSqlParameterSource("id", userId), Boolean.class);
        return new QueueAccount(history, suggestions.of(userId), suggestions.countedRemovals(userId),
                suggestions.reportsDecided(userId), suggestions.steps(userId), Boolean.TRUE.equals(trusted),
                suggestions.deprioritisedUntil(userId).orElse(null));
    }

    /**
     * Applies the step suggested about an account: the warning, the suspension (30 days or definitive),
     * or reports at the bottom for 90 days. The person receives a statement of reasons with what it rests
     * on, and {@code message} when the moderator adds one. 409 when this step is not suggested now
     * (decided meanwhile, or no longer called for).
     */
    @Transactional
    public void applyStep(UUID moderatorId, UUID userId, AccountStep step, String message) {
        if (moderatorId.equals(userId)) {
            throw ApiException.adminSelfAction();
        }
        // Two moderators at once: the second waits here, then finds the step taken.
        jdbc.query("SELECT id FROM app_user WHERE id = :id FOR UPDATE", new MapSqlParameterSource("id", userId),
                (rs, n) -> rs.getObject(1));
        suggestions.current(userId, step).orElseThrow(() -> ApiException.conflict(
                "This step is not suggested for this account now: decided meanwhile, or no longer called for."));
        String facts = facts(userId, step, message);
        Instant now = Instant.now();
        switch (step) {
            case WARN -> statements.warning(moderatorId, userId, facts, now);
            case SUSPEND_30_DAYS -> users.suspendForRepeatedRemovals(moderatorId, userId, facts,
                    AccountSuggestions.SUSPENSION);
            case SUSPEND_PERMANENTLY -> users.suspendForRepeatedRemovals(moderatorId, userId, facts, null);
            case WARN_REPORTER -> statements.reporterWarning(moderatorId, userId, facts, now);
            case DEPRIORITISE_REPORTS -> statements.reportsDeprioritised(moderatorId, userId, facts,
                    now.plus(AccountSuggestions.DEPRIORITISED), now);
        }
    }

    /** « Ne rien faire »: the suggestion goes, until something new calls for it. 409 when it is not suggested now. */
    @Transactional
    public void dismissStep(UUID moderatorId, UUID userId, AccountStep step, String note) {
        jdbc.query("SELECT id FROM app_user WHERE id = :id FOR UPDATE", new MapSqlParameterSource("id", userId),
                (rs, n) -> rs.getObject(1));
        suggestions.current(userId, step).orElseThrow(() -> ApiException.conflict(
                "This step is not suggested for this account now."));
        suggestions.dismiss(UuidV7.generate(), userId, step, moderatorId, Instant.now(),
                note == null || note.isBlank() ? null : note.strip().substring(0, Math.min(500, note.strip().length())));
    }

    /** What the person reads as the facts: what the step rests on, then the moderator's words if any. */
    private String facts(UUID userId, AccountStep step, String message) {
        StringBuilder facts = new StringBuilder();
        if (step.aboutReports()) {
            QueueAccount.ReportsDecided decided = suggestions.reportsDecided(userId);
            facts.append("Sur vos ").append(decided.decided()).append(" signalements examinés ces quatre-vingt-dix ")
                    .append("derniers jours, ").append(decided.upheld() == 0 ? "aucun n’a été retenu."
                            : decided.upheld() + (decided.upheld() > 1 ? " ont été retenus." : " a été retenu."));
        } else {
            List<QueueAccount.CountedRemoval> removals = suggestions.countedRemovals(userId);
            facts.append(step == AccountStep.WARN ? "Annonces refusées ou retirées ces douze derniers mois :"
                    : "Annonces refusées ou retirées depuis la dernière mesure :");
            for (QueueAccount.CountedRemoval removal : removals) {
                facts.append("\n- « ").append(removal.title() == null ? "Annonce" : removal.title()).append(" », ")
                        .append(removal.refused() ? "refusée" : "retirée").append(" le ")
                        .append(StatementWording.day(removal.decidedAt()));
                reasonLabel(removal.reason()).ifPresent(label -> facts.append(" (").append(label).append(")"));
                facts.append('.');
            }
        }
        if (message != null && !message.isBlank()) {
            facts.append("\n\n").append(message.strip());
        }
        return facts.toString();
    }

    private static java.util.Optional<String> reasonLabel(String code) {
        if (code == null) {
            return java.util.Optional.empty();
        }
        try {
            return java.util.Optional.ofNullable(StatementWording.listingReason(ModerationReason.valueOf(code)));
        } catch (IllegalArgumentException unknown) {
            return java.util.Optional.empty();
        }
    }

    @Transactional(readOnly = true)
    public AdminAppeal appeal(UUID adminId, UUID appealId) {
        return appeals.openOne(adminId, appealId);
    }

    /**
     * The listing stays: accepted if it awaits review, and every open report on it dismissed — each
     * reporter told, with the link to contest. 409 when there is neither anything to accept nor a
     * report to dismiss.
     */
    @Transactional
    public void keep(UUID moderatorId, UUID listingId, String note) {
        ModeratedListing listing = moderation.get(listingId);
        boolean review = listing.allowedActions().contains(ModerationActionType.APPROVE);
        if (review) {
            moderation.approve(moderatorId, listingId, note);
        }
        int dismissed = notices.closeOnListing(listingId, ReportNotices.Outcome.NO_ACTION, moderatorId, Instant.now());
        if (!review && dismissed == 0) {
            throw ApiException.conflict("Nothing to decide on this listing: it is not awaiting review and has no "
                    + "open report.");
        }
    }

    private static QueueItem item(ModerationQueueRepository.Row row, String cover) {
        List<QueueItem.Why> why = new ArrayList<>();
        switch (row.kind()) {
            case LISTING -> {
                if (row.held()) {
                    why.add(QueueItem.Why.HELD);
                }
                if (row.trusted()) {
                    why.add(QueueItem.Why.TRUSTED_FLAGGER);
                }
                if (row.reports() > 0) {
                    why.add(QueueItem.Why.REPORTED);
                }
                if (row.riskScore() != null && row.riskScore() >= ListingRiskScorer.FLAG_AT) {
                    why.add(QueueItem.Why.FLAGGED);
                }
                if (row.edited()) {
                    why.add(QueueItem.Why.EDITED);
                } else if (row.pending()) {
                    why.add(QueueItem.Why.PENDING_REVIEW);
                }
                if (row.low()) {
                    why.add(QueueItem.Why.LOW_PRIORITY);
                }
            }
            case MESSAGE -> {
                if (row.trusted()) {
                    why.add(QueueItem.Why.TRUSTED_FLAGGER);
                }
                why.add(QueueItem.Why.MESSAGE_REPORTED);
                if (row.low()) {
                    why.add(QueueItem.Why.LOW_PRIORITY);
                }
            }
            case APPEAL -> why.add(QueueItem.Why.APPEAL);
            case ACCOUNT -> why.add(row.suggestion().aboutReports() ? QueueItem.Why.REPORTER_MISUSE
                    : QueueItem.Why.REPEAT_OFFENDER);
        }
        return new QueueItem(row.kind(), row.id(), why, row.priority(), row.waitingSince(), row.title(), cover,
                row.priceAmount(), row.currencyCode(), row.leasingMonthly(), row.personName(), row.personRole(),
                row.reports(), row.reasons(), row.kind() == QueueItem.Kind.LISTING ? row.riskScore() : null,
                row.excerpt(), row.listingId(), row.suggestion());
    }

    private Map<UUID, String> covers(List<UUID> listingIds) {
        Map<UUID, String> urls = new HashMap<>();
        if (listingIds.isEmpty()) {
            return urls;
        }
        listings.findCoverImages(listingIds).forEach((listingId, variants) -> {
            ListingSearchRepository.CoverVariant thumbnail = variants.getOrDefault("THUMBNAIL", variants.get("CARD"));
            if (thumbnail != null) {
                urls.put(listingId, storage.readUrl(thumbnail.storageKey()));
            }
        });
        return urls;
    }
}
