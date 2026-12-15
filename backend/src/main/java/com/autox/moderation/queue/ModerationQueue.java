package com.autox.moderation.queue;

import com.autox.api.error.ApiException;
import com.autox.listing.ListingModerationService;
import com.autox.listing.ModerationActionType;
import com.autox.listing.dto.ModeratedListing;
import com.autox.messaging.MessagingService;
import com.autox.moderation.AdminAppeal;
import com.autox.moderation.Appeals;
import com.autox.moderation.ReportNotices;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * « Modération »: one list for everything that needs a moderator, whatever brought it there — a
 * listing awaiting review (or edited since it was accepted), reports on a listing or on a message,
 * detection's flag, an appeal.
 *
 * <p><b>The order</b>: the priority — detection's score plus {@value ModerationQueueRepository#PER_REPORT}
 * per open report, an appeal counting as a listing just flagged — then the oldest first. Held listings
 * and trusted flaggers, which the plan puts first, do not exist yet.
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

    public ModerationQueue(ModerationQueueRepository queue, ListingModerationService moderation,
                           MessagingService messaging, Appeals appeals, ReportNotices notices,
                           ListingSearchRepository listings, ObjectStorage storage) {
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
            }
            case MESSAGE -> why.add(QueueItem.Why.MESSAGE_REPORTED);
            case APPEAL -> why.add(QueueItem.Why.APPEAL);
        }
        return new QueueItem(row.kind(), row.id(), why, row.priority(), row.waitingSince(), row.title(), cover,
                row.priceAmount(), row.currencyCode(), row.leasingMonthly(), row.personName(), row.personRole(),
                row.reports(), row.reasons(), row.kind() == QueueItem.Kind.LISTING ? row.riskScore() : null,
                row.excerpt(), row.listingId());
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
