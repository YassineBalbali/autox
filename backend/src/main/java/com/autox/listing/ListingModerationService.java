package com.autox.listing;

import com.autox.api.error.ApiException;
import com.autox.listing.dto.ImageResponse;
import com.autox.listing.dto.ListingResponse;
import com.autox.listing.dto.ModeratedListing;
import com.autox.listing.dto.ModerationEntry;
import com.autox.moderation.DecisionSource;
import com.autox.moderation.ReportNotices;
import com.autox.moderation.Restriction;
import com.autox.moderation.Statements;
import com.autox.moderation.risk.ListingRiskView;
import com.autox.moderation.risk.ListingRisks;
import com.autox.storage.ObjectStorage;
import com.autox.user.AppUser;
import com.autox.user.AppUserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moderation: what an administrator decides about somebody else's listing.
 *
 * <h2>The model</h2>
 *
 * <p>A listing goes online the moment its seller publishes it and is reviewed afterwards.
 * So "awaiting review" is not a status: it is a listing that is {@code ACTIVE} and whose
 * verdict is still {@code NOT_REVIEWED}. A moderator then does one of four things, and
 * each writes one line to the trail:
 *
 * <table>
 *   <caption>Moderation actions</caption>
 *   <tr><th>Action</th><th>From</th><th>Status after</th><th>Verdict after</th></tr>
 *   <tr><td>APPROVE</td><td>ACTIVE, not reviewed</td><td>ACTIVE</td><td>APPROVED</td></tr>
 *   <tr><td>REJECT</td><td>ACTIVE, not reviewed</td><td>REMOVED</td><td>REJECTED</td></tr>
 *   <tr><td>REMOVE</td><td>ACTIVE</td><td>REMOVED</td><td>REJECTED</td></tr>
 *   <tr><td>REINSTATE</td><td>REMOVED</td><td>ACTIVE, PAUSED or EXPIRED</td><td>APPROVED</td></tr>
 * </table>
 *
 * <p><b>An approval is of the listing as it was.</b> When its seller later changes its
 * content — anything a buyer reads except the price, or its photos — the verdict returns
 * to NOT_REVIEWED and the listing to the queue, still online. See
 * {@link Listing#contentChanged()}.
 *
 * <p>Refusing and taking down end in the same place on purpose. They differ in when they
 * happen — at first review, or after the listing had been accepted — and the trail keeps
 * that difference; the listing itself needs only one way of being off the site by a
 * moderator's decision.
 *
 * <h2>Reversible, unlike a seller's delete</h2>
 *
 * <p>A moderator's removal sets {@code REMOVED} and nothing else. A seller's delete also
 * stamps {@code deleted_at}, after which the row is invisible to every read path,
 * including this one. That difference is the whole of what makes reinstatement possible,
 * and it is why a listing its seller deleted cannot be brought back from here.
 *
 * <h2>Who</h2>
 *
 * <p>Administrators, enforced where the endpoints are declared. Nothing here takes an
 * "is admin" flag: there is no way to call this service on a seller's behalf.
 */
@Service
public class ListingModerationService {

    private static final Logger log = LoggerFactory.getLogger(ListingModerationService.class);

    private final ListingRepository listings;
    private final ListingImageRepository images;
    private final ModerationActionRepository actions;
    private final AppUserRepository users;
    private final ListingQuotaPolicy quota;
    private final ObjectStorage storage;
    private final ModerationSearchRepository search;
    private final Statements statements;
    private final ReportNotices reports;
    private final ListingRisks risks;
    private final ListingProperties properties;

    public ListingModerationService(ListingRepository listings,
                                    ListingImageRepository images,
                                    ModerationActionRepository actions,
                                    AppUserRepository users,
                                    ListingQuotaPolicy quota,
                                    ObjectStorage storage,
                                    ModerationSearchRepository search,
                                    Statements statements,
                                    ReportNotices reports,
                                    ListingRisks risks,
                                    ListingProperties properties) {
        this.listings = listings;
        this.images = images;
        this.actions = actions;
        this.users = users;
        this.quota = quota;
        this.storage = storage;
        this.search = search;
        this.statements = statements;
        this.reports = reports;
        this.risks = risks;
        this.properties = properties;
    }

    // --- reads ------------------------------------------------------------

    /**
     * One of the three lists, searched and filtered. By default the queue is oldest first — it
     * is worked from the front, and the listing that has been online unreviewed the longest is
     * the one that most needs a look — and the two others newest first.
     */
    @Transactional(readOnly = true)
    public Page<ModeratedListing> list(ModerationView view, ModerationFilter filter, int page, int size) {
        ModerationSearchRepository.Found found = search.find(view, filter, page, size);
        List<UUID> ids = found.ids();

        // The listings, their photos and their trails for the whole page in three queries, not
        // three per row.
        Map<UUID, Listing> byId = new HashMap<>();
        Map<UUID, List<ListingImage>> photos = new HashMap<>();
        Map<UUID, List<ModerationAction>> trails = new HashMap<>();
        Set<UUID> demo = Set.of();
        Map<UUID, ListingRiskView> risk = Map.of();
        if (!ids.isEmpty()) {
            listings.findAllById(ids).forEach(listing -> byId.put(listing.getId(), listing));
            images.findReadyByListings(ids).forEach(image ->
                    photos.computeIfAbsent(image.getListing().getId(), key -> new ArrayList<>()).add(image));
            actions.findTrails(ids).forEach(action ->
                    trails.computeIfAbsent(action.getListing().getId(), key -> new ArrayList<>()).add(action));
            demo = search.demo(ids);
            risk = risks.find(ids);
        }

        Set<UUID> seeded = demo;
        Map<UUID, ListingRiskView> scored = risk;
        List<ModeratedListing> rows = ids.stream()
                .map(byId::get)
                .filter(Objects::nonNull)
                .map(listing -> view(listing,
                        photos.getOrDefault(listing.getId(), List.of()),
                        trails.getOrDefault(listing.getId(), List.of()),
                        seeded.contains(listing.getId()),
                        scored.get(listing.getId())))
                .toList();
        return new PageImpl<>(rows, PageRequest.of(page, size), found.total());
    }

    @Transactional(readOnly = true)
    public ModeratedListing get(UUID listingId) {
        return view(load(listingId));
    }

    // --- decisions --------------------------------------------------------

    /**
     * Accepts a listing that is online and has not been reviewed: it stays online. A listing that
     * detection held is published now, for a full period from today; the statement its seller may
     * have received about the hold is marked undone.
     */
    @Transactional
    public ModeratedListing approve(UUID moderatorId, UUID listingId, String note) {
        Listing listing = load(listingId);
        requireAwaitingReview(listing, "approved");

        if (listing.getStatus() == ListingStatus.PENDING_REVIEW) {
            move(listing, ListingStatus.ACTIVE);
            listing.setExpiresAt(Instant.now().plus(properties.expiry()));
            statements.reversed(listing.getId(), EnumSet.of(Restriction.LISTING_HELD), Instant.now());
        }
        listing.setModerationStatus(ModerationStatus.APPROVED);
        return record(listing, moderatorId, ModerationActionType.APPROVE, null, note);
    }

    /**
     * Refuses a listing at first review. It leaves the site at once; the seller receives a
     * statement of reasons, with {@code sellerMessage} as its facts when the moderator wrote one.
     */
    @Transactional
    public ModeratedListing reject(UUID moderatorId, UUID listingId, ModerationReason reason, String note,
                                   String sellerMessage) {
        Listing listing = load(listingId);
        requireAwaitingReview(listing, "rejected");
        requireExplained(reason, note);

        boolean held = listing.getStatus() == ListingStatus.PENDING_REVIEW;
        takeOffline(listing);
        return restrict(listing, moderatorId, ModerationActionType.REJECT, reason, note, sellerMessage, held);
    }

    /**
     * Takes down a listing that is online — typically one that had been approved, and
     * about which something has since been learned.
     */
    @Transactional
    public ModeratedListing remove(UUID moderatorId, UUID listingId, ModerationReason reason, String note,
                                   String sellerMessage) {
        Listing listing = load(listingId);
        if (listing.getStatus() != ListingStatus.ACTIVE) {
            throw ApiException.conflict("Only a listing that is online can be taken down; this one is "
                    + listing.getStatus() + ".");
        }
        requireExplained(reason, note);

        takeOffline(listing);
        return restrict(listing, moderatorId, ModerationActionType.REMOVE, reason, note, sellerMessage, false);
    }

    /**
     * Brings back a listing a moderator had refused or taken down.
     *
     * <p>It returns to where it would be had it never left, which is not always online:
     * <ul>
     *   <li><b>EXPIRED</b> if its window ran out while it was down. Reinstating is not
     *       renewing; the seller renews it, as they would any expired listing.</li>
     *   <li><b>PAUSED</b> if the seller has meanwhile filled their quota. A moderator
     *       undoing a mistake must not be stopped by the cap, and must not break it
     *       either; paused, the listing is the seller's again to put online when there
     *       is room.</li>
     *   <li><b>ACTIVE</b> otherwise.</li>
     * </ul>
     *
     * <p>The verdict becomes APPROVED: somebody has now looked at it and decided it may be
     * on the site, which is what approval means.
     */
    @Transactional
    public ModeratedListing reinstate(UUID moderatorId, UUID listingId, String note) {
        Listing listing = load(listingId);
        if (listing.getStatus() != ListingStatus.REMOVED) {
            throw ApiException.conflict("Only a removed listing can be reinstated; this one is "
                    + listing.getStatus() + ".");
        }

        ListingStatus target;
        Instant expiresAt = listing.getExpiresAt();
        if (expiresAt != null && !expiresAt.isAfter(Instant.now())) {
            target = ListingStatus.EXPIRED;
        } else if (!quota.hasRoomForOneMore(listing.getSeller())) {
            target = ListingStatus.PAUSED;
        } else {
            target = ListingStatus.ACTIVE;
        }

        move(listing, target);
        listing.setModerationStatus(ModerationStatus.APPROVED);
        statements.reversed(listing.getId(), EnumSet.of(Restriction.LISTING_REJECTED, Restriction.LISTING_REMOVED),
                Instant.now());
        return record(listing, moderatorId, ModerationActionType.REINSTATE, null, note);
    }

    // --- rules ------------------------------------------------------------

    /**
     * What a moderator may do with a listing in its present state. Sent with every
     * listing, and the same conditions the methods above enforce.
     */
    static Set<ModerationActionType> allowedActions(Listing listing) {
        return switch (listing.getStatus()) {
            case ACTIVE -> listing.getModerationStatus() == ModerationStatus.NOT_REVIEWED
                    ? EnumSet.of(ModerationActionType.APPROVE, ModerationActionType.REJECT,
                            ModerationActionType.REMOVE)
                    : EnumSet.of(ModerationActionType.REMOVE);
            case REMOVED -> EnumSet.of(ModerationActionType.REINSTATE);
            // Held by detection: published, or refused. It was never online, so nothing to take down.
            case PENDING_REVIEW -> EnumSet.of(ModerationActionType.APPROVE, ModerationActionType.REJECT);
            default -> EnumSet.noneOf(ModerationActionType.class);
        };
    }

    /**
     * Whether the listing is in the queue because it was edited after a moderator had
     * accepted it.
     *
     * <p>Derived rather than stored. The only way a listing can be unreviewed with a trail
     * that ends in an acceptance is {@link Listing#contentChanged()}: every moderator's
     * decision leaves a verdict other than NOT_REVIEWED.
     */
    static boolean editedSinceReview(Listing listing, List<ModerationAction> trail) {
        if (listing.getModerationStatus() != ModerationStatus.NOT_REVIEWED || trail.isEmpty()) {
            return false;
        }
        ModerationActionType last = trail.get(trail.size() - 1).getAction();
        return last == ModerationActionType.APPROVE || last == ModerationActionType.REINSTATE;
    }

    /**
     * Loads a listing for moderation: any seller's, but never one its seller deleted.
     * Those are gone for good — see the class comment.
     */
    private Listing load(UUID listingId) {
        return listings.findActiveById(listingId).orElseThrow(() -> ApiException.notFound("Listing"));
    }

    private void requireAwaitingReview(Listing listing, String verb) {
        boolean held = listing.getStatus() == ListingStatus.PENDING_REVIEW;
        boolean unreviewed = listing.getStatus() == ListingStatus.ACTIVE
                && listing.getModerationStatus() == ModerationStatus.NOT_REVIEWED;
        if (!held && !unreviewed) {
            throw ApiException.conflict("Only a listing that is held, or online and awaiting review, can be " + verb
                    + "; this one is " + listing.getStatus() + " and " + listing.getModerationStatus() + ".");
        }
    }

    private void requireExplained(ModerationReason reason, String note) {
        if (reason.requiresNote() && (note == null || note.isBlank())) {
            throw ApiException.validationFailed("A note is required when the reason is " + reason + ".");
        }
    }

    private void takeOffline(Listing listing) {
        move(listing, ListingStatus.REMOVED);
        listing.setModerationStatus(ModerationStatus.REJECTED);
    }

    /** Every status change here goes through the same table a seller's does. */
    private void move(Listing listing, ListingStatus target) {
        if (!listing.getStatus().canTransitionTo(target)) {
            throw ApiException.conflict("Cannot move a listing from " + listing.getStatus() + " to " + target + ".");
        }
        listing.setStatus(target);
    }

    /**
     * A refusal or a takedown: the trail entry says what led to it (the reports open on the
     * listing, or the moderator's own review); those reports are closed and their authors told;
     * the seller receives the statement of reasons.
     */
    private ModeratedListing restrict(Listing listing, UUID moderatorId, ModerationActionType type,
                                      ModerationReason reason, String note, String sellerMessage, boolean wasHeld) {
        Instant now = Instant.now();
        Statements.Trigger trigger = Statements.Trigger.of(
                reports.firstOpenOnListing(listing.getId()).map(ReportNotices.FirstReport::at));
        if (wasHeld && trigger.source() == DecisionSource.OWN_INITIATIVE) {
            // Nobody reported it: detection held it, and that is what led to the decision.
            trigger = new Statements.Trigger(DecisionSource.AUTOMATED_DETECTION, null);
        }
        ModeratedListing result = record(listing, moderatorId, type, reason, note, trigger);
        reports.closeOnListing(listing.getId(), ReportNotices.Outcome.ACTION_TAKEN, moderatorId, now);
        statements.listing(moderatorId, listing.getSeller().getId(), listing.getId(), listing.getTitle(),
                type == ModerationActionType.REJECT, reason, sellerMessage, trigger, now);
        return result;
    }

    private ModeratedListing record(Listing listing, UUID moderatorId, ModerationActionType type,
                                    ModerationReason reason, String note) {
        return record(listing, moderatorId, type, reason, note, new Statements.Trigger(DecisionSource.OWN_INITIATIVE, null));
    }

    /** Writes the trail entry and answers with the listing as it now stands. */
    private ModeratedListing record(Listing listing, UUID moderatorId, ModerationActionType type,
                                    ModerationReason reason, String note, Statements.Trigger trigger) {
        AppUser moderator = users.findActiveById(moderatorId).orElseThrow(() -> ApiException.notFound("User"));
        String kept = note == null || note.isBlank() ? null : note.trim();

        actions.save(ModerationAction.of(listing, moderator, type, reason == null ? null : reason.name(), kept)
                .from(trigger.source(), trigger.noticeReceivedAt()));
        // The version check happens here rather than at commit, so that two moderators
        // deciding at once produce one decision and one refusal — not two trail entries.
        listings.saveAndFlush(listing);

        log.info("Listing {} {} by moderator {}{} -> {} / {}", listing.getId(), type, moderatorId,
                reason == null ? "" : " (" + reason + ")", listing.getStatus(), listing.getModerationStatus());
        return view(listing);
    }

    private ModeratedListing view(Listing listing) {
        List<UUID> id = List.of(listing.getId());
        return view(listing, images.findReadyByListings(id), actions.findTrails(id),
                search.demo(id).contains(listing.getId()), risks.find(id).get(listing.getId()));
    }

    private ModeratedListing view(Listing listing, List<ListingImage> photos, List<ModerationAction> trail,
                                  boolean demo, ListingRiskView risk) {
        List<ImageResponse> gallery = photos.stream()
                .map(image -> ImageResponse.from(image, storage::readUrl))
                .toList();
        return new ModeratedListing(
                ListingResponse.from(listing, gallery),
                ModeratedListing.ModeratedSeller.from(listing.getSeller()),
                allowedActions(listing),
                trail.stream().map(ModerationEntry::from).toList(),
                editedSinceReview(listing, trail),
                demo,
                risk);
    }
}
