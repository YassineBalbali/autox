package com.autox.moderation.risk;

import com.autox.listing.image.ImageResizer;
import com.autox.scheduling.ScheduledTaskCoordinator;
import com.autox.storage.ObjectStorage;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Detection's catch-up, for what existed before M5 or was missed since: photos without a
 * fingerprint (S2), accounts without contact digests (S6), and then the listings online whose
 * score was computed by older rules, scored again.
 *
 * <p>A batch of each per run, every few minutes, until there is nothing left. Then it stops: the
 * first run that finds nothing sets a flag kept in memory, and every later scheduled run returns
 * without asking the database, so that Neon can sleep. New photos and accounts are fingerprinted
 * as they arrive, and a new scoring version or contact key comes with a restart, which clears the
 * flag; the next run then picks up whatever that left to do. Listings are scored
 * again only once every photo and account has its fingerprint, so that none is scored by the new
 * rules without what S2 and S6 read. <b>Flag only</b>: a listing already online is never held by
 * the backfill; holding is for publication (docs/trust-safety-plan.md §1.2).
 */
@Component
public class DetectionBackfill {

    private static final Logger log = LoggerFactory.getLogger(DetectionBackfill.class);

    static final int PHOTOS_PER_RUN = 50;
    static final int ACCOUNTS_PER_RUN = 500;
    static final int LISTINGS_PER_RUN = 100;

    private final PhotoFingerprints photos;
    private final ContactFingerprints contacts;
    private final ListingRiskScorer scorer;
    private final ObjectStorage storage;
    private final ImageResizer resizer;
    private final NamedParameterJdbcTemplate jdbc;
    private final ScheduledTaskCoordinator coordinator;

    /** Set by the first run that found nothing to do: later scheduled runs skip the database. */
    private volatile boolean complete;

    /** Photos that could not be read: skipped until the next restart rather than tried every run. */
    private final Set<UUID> unreadable = ConcurrentHashMap.newKeySet();

    public DetectionBackfill(PhotoFingerprints photos, ContactFingerprints contacts, ListingRiskScorer scorer,
                             ObjectStorage storage, ImageResizer resizer, NamedParameterJdbcTemplate jdbc,
                             ScheduledTaskCoordinator coordinator) {
        this.photos = photos;
        this.contacts = contacts;
        this.scorer = scorer;
        this.storage = storage;
        this.resizer = resizer;
        this.jdbc = jdbc;
        this.coordinator = coordinator;
    }

    @Scheduled(cron = "${autox.scheduling.detection-backfill-cron}", zone = "Europe/Paris")
    public void scheduled() {
        if (complete) {
            return;
        }
        coordinator.runExclusively("detection-backfill", () -> {
            if (run().nothingLeft()) {
                complete = true;
                log.info("Detection backfill complete: no further runs until the next restart");
            }
        });
    }

    /** Whether the backfill has finished and stopped asking the database. */
    public boolean complete() {
        return complete;
    }

    /** What one run did; {@code nothingLeft} when it found no photo, account or listing to do. */
    public record Ran(int photosHashed, int accountsHashed, int listingsScored, boolean nothingLeft) {
    }

    /** One run: a batch of photos, of accounts, then of listings once the first two are done. */
    public Ran run() {
        List<PhotoFingerprints.UnhashedPhoto> todo = photos.unhashed(PHOTOS_PER_RUN + unreadable.size()).stream()
                .filter(photo -> !unreadable.contains(photo.imageId()))
                .limit(PHOTOS_PER_RUN)
                .toList();
        int hashed = 0;
        for (PhotoFingerprints.UnhashedPhoto photo : todo) {
            try {
                long phash = PerceptualHash.of(resizer.decode(storage.read(photo.storageKey())));
                photos.record(photo.imageId(), photo.listingId(), photo.sellerId(), phash, photo.uploadedAt());
                if (photo.listingDeletedAt() != null) {
                    // Kept 90 days from the deletion, not from today.
                    photos.listingsGone(List.of(photo.listingId()), photo.listingDeletedAt());
                }
                hashed++;
            } catch (RuntimeException e) {
                unreadable.add(photo.imageId());
                log.warn("Photo {} could not be fingerprinted: {}", photo.imageId(), e.getMessage());
            }
        }

        List<UUID> accounts = contacts.unfingerprinted(ACCOUNTS_PER_RUN);
        accounts.forEach(contacts::refresh);

        int scored = 0;
        List<UUID> listings = List.of();
        if (todo.size() < PHOTOS_PER_RUN && accounts.size() < ACCOUNTS_PER_RUN) {
            listings = outdated();
            for (UUID listingId : listings) {
                if (scorer.score(listingId).isPresent()) {
                    scored++;
                }
            }
        }
        Ran ran = new Ran(hashed, accounts.size(), scored, todo.isEmpty() && accounts.isEmpty() && listings.isEmpty());
        if (hashed + accounts.size() + scored > 0) {
            log.info("Detection backfill: {} photo(s) and {} account(s) fingerprinted, {} listing(s) scored again",
                    hashed, accounts.size(), scored);
        }
        return ran;
    }

    /** Listings online with no score, or one from older rules. */
    private List<UUID> outdated() {
        return jdbc.queryForList("""
                SELECT l.id FROM listing l
                  LEFT JOIN listing_risk r ON r.listing_id = l.id
                 WHERE l.status = 'ACTIVE' AND l.deleted_at IS NULL
                   AND (r.listing_id IS NULL OR r.version < :version)
                 ORDER BY l.published_at DESC NULLS LAST, l.id
                 LIMIT :limit""",
                new MapSqlParameterSource("version", ListingRiskScorer.VERSION).addValue("limit", LISTINGS_PER_RUN),
                UUID.class);
    }
}
