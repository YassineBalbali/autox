package com.autox.listing;

import com.autox.moderation.risk.ListingRisks;
import com.autox.moderation.risk.ListingToScore;
import org.springframework.context.ApplicationEventPublisher;
import com.autox.api.error.ApiException;
import com.autox.auth.verification.EmailVerificationService;
import com.autox.catalog.VehicleFeature;
import com.autox.catalog.VehicleFeatureRepository;
import com.autox.catalog.VehicleMake;
import com.autox.catalog.VehicleMakeRepository;
import com.autox.catalog.VehicleModel;
import com.autox.catalog.VehicleModelRepository;
import com.autox.catalog.VehicleTrim;
import com.autox.catalog.VehicleTrimRepository;
import com.autox.listing.dto.CreateListingRequest;
import com.autox.listing.dto.ListingQuota;
import com.autox.listing.dto.ListingResponse;
import com.autox.listing.dto.ListingSummary;
import com.autox.listing.dto.UpdateListingRequest;
import com.autox.reference.Country;
import com.autox.reference.CountryRepository;
import com.autox.reference.Currency;
import com.autox.reference.CurrencyRepository;
import com.autox.reference.GeoPlace;
import com.autox.reference.GeoPlaceRepository;
import com.autox.user.AppUser;
import com.autox.user.AppUserRepository;
import com.autox.user.UserRole;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Listing lifecycle.
 *
 * <p>Three rules are enforced on every path, and none of them is left to the controller:
 * <ul>
 *   <li><b>Ownership.</b> A caller touches only their own listings; an ADMIN touches any.
 *       Checked after loading, and a listing someone else owns is reported as 404 rather
 *       than 403 — a 403 confirms the id exists, which is a probing oracle.</li>
 *   <li><b>Transitions.</b> Every status change goes through {@link ListingStatus}'s
 *       table. An illegal move is a 409 naming the states that would have been legal.</li>
 *   <li><b>Quota.</b> The active-listing cap is checked at the moment of publication,
 *       against the seller's role and any per-account override.</li>
 * </ul>
 */
@Service
public class ListingService {

    private static final Logger log = LoggerFactory.getLogger(ListingService.class);

    private final ListingRepository listings;
    private final ListingPriceHistoryRepository priceHistory;
    private final AppUserRepository users;
    private final CurrencyRepository currencies;
    private final CountryRepository countries;
    private final GeoPlaceRepository geoPlaces;
    private final VehicleMakeRepository makes;
    private final VehicleModelRepository models;
    private final VehicleTrimRepository trims;
    private final VehicleFeatureRepository features;
    private final ListingProperties properties;
    private final ListingAccessGuard accessGuard;
    private final ListingImageRepository images;
    private final com.autox.storage.ObjectStorage storage;
    private final ListingQuotaPolicy quotaPolicy;
    private final ModerationActionRepository moderationActions;
    private final EmailVerificationService emailVerification;
    private final ApplicationEventPublisher events;
    private final ListingRisks risks;
    private final com.autox.moderation.risk.PhotoFingerprints fingerprints;
    private final com.autox.moderation.risk.RiskGate gate;

    public ListingService(ListingRepository listings,
                          ListingPriceHistoryRepository priceHistory,
                          AppUserRepository users,
                          CurrencyRepository currencies,
                          CountryRepository countries,
                          GeoPlaceRepository geoPlaces,
                          VehicleMakeRepository makes,
                          VehicleModelRepository models,
                          VehicleTrimRepository trims,
                          VehicleFeatureRepository features,
                          ListingProperties properties,
                          ListingAccessGuard accessGuard,
                          ListingImageRepository images,
                          com.autox.storage.ObjectStorage storage,
                          ListingQuotaPolicy quotaPolicy,
                          ModerationActionRepository moderationActions,
                          EmailVerificationService emailVerification,
                          ApplicationEventPublisher events,
                          ListingRisks risks,
                          com.autox.moderation.risk.PhotoFingerprints fingerprints,
                          com.autox.moderation.risk.RiskGate gate) {
        this.listings = listings;
        this.priceHistory = priceHistory;
        this.users = users;
        this.currencies = currencies;
        this.countries = countries;
        this.geoPlaces = geoPlaces;
        this.makes = makes;
        this.models = models;
        this.trims = trims;
        this.features = features;
        this.properties = properties;
        this.accessGuard = accessGuard;
        this.images = images;
        this.storage = storage;
        this.quotaPolicy = quotaPolicy;
        this.moderationActions = moderationActions;
        this.emailVerification = emailVerification;
        this.events = events;
        this.risks = risks;
        this.fingerprints = fingerprints;
        this.gate = gate;
    }

    /**
     * Builds the response, attaching the gallery. Every write path returns through here so a
     * client never has to make a second call to find out what the listing now looks like.
     */
    private ListingResponse respond(Listing listing) {
        List<com.autox.listing.dto.ImageResponse> gallery = images.findReadyByListing(listing.getId()).stream()
                .map(image -> com.autox.listing.dto.ImageResponse.from(image, storage::readUrl))
                .toList();
        return ListingResponse.from(listing, gallery);
    }

    // --- reads ------------------------------------------------------------

    @Transactional(readOnly = true)
    public ListingResponse get(UUID callerId, boolean admin, UUID listingId) {
        return respond(loadAccessible(callerId, admin, listingId));
    }

    @Transactional(readOnly = true)
    public Page<ListingSummary> listOwn(UUID callerId, ListingStatus status, Pageable pageable) {
        Page<Listing> page = status == null
                ? listings.findBySeller(callerId, pageable)
                : listings.findBySellerAndStatus(callerId, status, pageable);

        // One query for every cover on the page, and one for the reasons behind the
        // removed ones — rather than one of each per row.
        List<UUID> ids = page.getContent().stream().map(Listing::getId).toList();
        Map<UUID, Map<com.autox.listing.ImageVariantType, com.autox.listing.dto.ImageResponse.VariantView>> covers =
                new java.util.HashMap<>();
        if (!ids.isEmpty()) {
            images.findCoversByListings(ids).forEach(image -> covers.put(image.getListing().getId(),
                    com.autox.listing.dto.ImageResponse.from(image, storage::readUrl).variants()));
        }

        List<UUID> removed = page.getContent().stream()
                .filter(listing -> listing.getStatus() == ListingStatus.REMOVED)
                .map(Listing::getId)
                .toList();
        Map<UUID, ModerationReason> reasons = new java.util.HashMap<>();
        if (!removed.isEmpty()) {
            // Oldest first, so the last one written for a listing is the one that stands.
            moderationActions.findTrails(removed).forEach(action -> {
                ModerationReason reason = com.autox.listing.dto.ModerationEntry.reasonOf(action);
                if (reason != null) {
                    reasons.put(action.getListing().getId(), reason);
                }
            });
        }

        return page.map(listing -> ListingSummary.from(listing,
                covers.get(listing.getId()), reasons.get(listing.getId())));
    }

    /**
     * The caller's active-listing count and cap, for display.
     *
     * <p>Read without the lock that publishing takes: this is information, not a
     * decision, and it may be a moment out of date. The decision is
     * {@link #requireQuotaAvailable}.
     */
    @Transactional(readOnly = true)
    public ListingQuota quota(UUID callerId) {
        AppUser seller = users.findActiveById(callerId).orElseThrow(() -> ApiException.notFound("User"));
        int limit = quotaPolicy.limitFor(seller);
        long active = quotaPolicy.activeCount(seller);
        // Zero or less means "no limit", as it does where the rule is enforced.
        return limit <= 0
                ? new ListingQuota(active, null, true)
                : new ListingQuota(active, limit, active < limit);
    }

    // --- writes -----------------------------------------------------------

    @Transactional
    public ListingResponse create(UUID callerId, CreateListingRequest request) {
        AppUser seller = users.findActiveById(callerId).orElseThrow(() -> ApiException.notFound("User"));

        Listing listing = new Listing();
        listing.setSeller(seller);
        listing.setStatus(ListingStatus.DRAFT);
        listing.setModerationStatus(ModerationStatus.NOT_REVIEWED);

        listing.setTitle(request.title().trim());
        listing.setDescription(trimToNull(request.description()));
        listing.setPriceAmount(request.priceAmount());
        listing.setPriceCurrency(requireCurrency(request.currencyCode()));
        listing.setPriceNegotiable(Boolean.TRUE.equals(request.priceNegotiable()));
        listing.setVatDeductible(request.vatDeductible());
        listing.setHideExactLocation(request.hideExactLocation() == null || request.hideExactLocation());

        applyLocation(listing, request.geoPlaceId(), request.postalCode(), request.city(), request.countryCode());
        applyVehicleIdentity(listing, request.makeId(), request.modelId(), request.trimId(),
                request.makeText(), request.modelText(), request.versionText());

        listing.setFirstRegistrationYear(request.firstRegistrationYear().shortValue());
        listing.setFirstRegistrationMonth(toShort(request.firstRegistrationMonth()));
        listing.setMileageKm(request.mileageKm());
        listing.setFuelType(request.fuelType());
        listing.setGearbox(request.gearbox());
        listing.setBodyType(request.bodyType());
        listing.setDrivetrain(request.drivetrain());
        listing.setPowerHp(toShort(request.powerHp()));
        listing.setPowerKw(toShort(request.powerKw()));
        listing.setEngineDisplacementCc(request.engineDisplacementCc());
        listing.setDoors(toShort(request.doors()));
        listing.setSeats(toShort(request.seats()));
        listing.setVehicleCondition(request.condition() == null ? VehicleCondition.USED : request.condition());
        listing.setExteriorColor(request.exteriorColor());
        listing.setColorText(trimToNull(request.colorText()));
        listing.setMetallicPaint(request.metallicPaint());
        listing.setInteriorMaterial(request.interiorMaterial());
        listing.setOwnerCount(toShort(request.ownerCount()));
        listing.setServiceHistory(request.serviceHistory());
        listing.setWarrantyMonths(toShort(request.warrantyMonths()));
        listing.setTechnicalInspectionValidUntil(request.technicalInspectionValidUntil());
        listing.setCo2EmissionsGKm(toShort(request.co2EmissionsGKm()));
        listing.setEmissionClass(request.emissionClass());
        listing.setVin(normalizeVin(request.vin()));

        if (request.featureCodes() != null) {
            replaceFeatures(listing, request.featureCodes());
        }
        applyDamage(listing, request.damage());
        applyOffer(listing, request.offer());

        listings.save(listing);
        log.info("Listing {} created as DRAFT by {}", listing.getId(), callerId);
        return respond(listing);
    }

    @Transactional
    public ListingResponse update(UUID callerId, boolean admin, UUID listingId, UpdateListingRequest request) {
        Listing listing = loadAccessible(callerId, admin, listingId);

        if (!listing.getStatus().isEditable()) {
            throw ApiException.conflict("A listing in state " + listing.getStatus()
                    + " can no longer be edited.");
        }

        // Read before anything is written: the price history needs what the listing was
        // asking a moment ago, and by the end of this method that value is gone.
        long priceBefore = listing.getPriceAmount();
        Currency currencyBefore = listing.getPriceCurrency();
        List<Object> contentBefore = contentOf(listing);

        if (request.title() != null) {
            listing.setTitle(request.title().trim());
        }
        if (request.description() != null) {
            listing.setDescription(blankToNull(request.description()));
        }
        if (request.priceAmount() != null) {
            listing.setPriceAmount(request.priceAmount());
        }
        if (request.currencyCode() != null) {
            listing.setPriceCurrency(requireCurrency(request.currencyCode()));
        }
        if (request.priceNegotiable() != null) {
            listing.setPriceNegotiable(request.priceNegotiable());
        }
        if (request.vatDeductible() != null) {
            listing.setVatDeductible(request.vatDeductible());
        }
        if (request.hideExactLocation() != null) {
            listing.setHideExactLocation(request.hideExactLocation());
        }

        if (request.geoPlaceId() != null || request.postalCode() != null || request.city() != null) {
            applyLocation(listing, request.geoPlaceId(),
                    request.postalCode() != null ? request.postalCode() : listing.getPostalCode(),
                    request.city() != null ? request.city() : listing.getCity(),
                    request.countryCode() != null ? request.countryCode() : listing.getCountry().getCode());
        }

        if (request.makeId() != null || request.makeText() != null
                || request.modelId() != null || request.modelText() != null || request.trimId() != null) {
            applyVehicleIdentity(listing,
                    request.makeId(), request.modelId(), request.trimId(),
                    request.makeText(), request.modelText(),
                    request.versionText() != null ? request.versionText() : listing.getVersionText());
        } else if (request.versionText() != null) {
            listing.setVersionText(blankToNull(request.versionText()));
        }

        if (request.firstRegistrationYear() != null) {
            listing.setFirstRegistrationYear(request.firstRegistrationYear().shortValue());
        }
        if (request.firstRegistrationMonth() != null) {
            listing.setFirstRegistrationMonth(toShort(request.firstRegistrationMonth()));
        }
        if (request.mileageKm() != null) {
            listing.setMileageKm(request.mileageKm());
        }
        if (request.fuelType() != null) {
            listing.setFuelType(request.fuelType());
        }
        if (request.gearbox() != null) {
            listing.setGearbox(request.gearbox());
        }
        if (request.bodyType() != null) {
            listing.setBodyType(request.bodyType());
        }
        if (request.drivetrain() != null) {
            listing.setDrivetrain(request.drivetrain());
        }
        if (request.powerHp() != null) {
            listing.setPowerHp(toShort(request.powerHp()));
        }
        if (request.powerKw() != null) {
            listing.setPowerKw(toShort(request.powerKw()));
        }
        if (request.engineDisplacementCc() != null) {
            listing.setEngineDisplacementCc(request.engineDisplacementCc());
        }
        if (request.doors() != null) {
            listing.setDoors(toShort(request.doors()));
        }
        if (request.seats() != null) {
            listing.setSeats(toShort(request.seats()));
        }
        if (request.condition() != null) {
            listing.setVehicleCondition(request.condition());
        }
        if (request.exteriorColor() != null) {
            listing.setExteriorColor(request.exteriorColor());
        }
        if (request.colorText() != null) {
            listing.setColorText(blankToNull(request.colorText()));
        }
        if (request.metallicPaint() != null) {
            listing.setMetallicPaint(request.metallicPaint());
        }
        if (request.interiorMaterial() != null) {
            listing.setInteriorMaterial(request.interiorMaterial());
        }
        if (request.ownerCount() != null) {
            listing.setOwnerCount(toShort(request.ownerCount()));
        }
        if (request.serviceHistory() != null) {
            listing.setServiceHistory(request.serviceHistory());
        }
        if (request.warrantyMonths() != null) {
            listing.setWarrantyMonths(toShort(request.warrantyMonths()));
        }
        if (request.technicalInspectionValidUntil() != null) {
            listing.setTechnicalInspectionValidUntil(request.technicalInspectionValidUntil());
        }
        if (request.co2EmissionsGKm() != null) {
            listing.setCo2EmissionsGKm(toShort(request.co2EmissionsGKm()));
        }
        if (request.emissionClass() != null) {
            listing.setEmissionClass(request.emissionClass());
        }
        if (request.vin() != null) {
            listing.setVin(normalizeVin(blankToNull(request.vin())));
        }
        if (request.featureCodes() != null) {
            replaceFeatures(listing, request.featureCodes());
        }
        applyDamage(listing, request.damage());
        applyOffer(listing, request.offer());

        recordPriceChange(listing, priceBefore, currencyBefore);

        // Compared, not assumed: a client that saves a form sends every field of it, and
        // a listing must not go back to the queue because its seller pressed "save".
        if (!contentBefore.equals(contentOf(listing)) && listing.contentChanged()) {
            log.info("Listing {} was edited after approval and is back in the moderation queue", listing.getId());
        }
        if (listing.getStatus() == ListingStatus.ACTIVE && listing.getModerationStatus() != ModerationStatus.APPROVED) {
            // Online and changed: detection reads it now, and may hold it (bait and switch).
            screen(listing);
        }
        if (listing.getStatus() == ListingStatus.ACTIVE || listing.getStatus() == ListingStatus.PAUSED
                || listing.getStatus() == ListingStatus.PENDING_REVIEW) {
            // What a buyer reads may have changed: detection reads it again, once this commits.
            events.publishEvent(new ListingToScore(listing.getId()));
        }
        return respond(listing);
    }

    /**
     * Makes a listing live. First publication stamps {@code publishedAt}; every
     * publication resets the expiry window.
     */
    @Transactional
    public ListingResponse publish(UUID callerId, boolean admin, UUID listingId) {
        Listing listing = loadAccessible(callerId, admin, listingId);
        requireTransition(listing, ListingStatus.ACTIVE);
        requireVerifiedAddress(callerId, admin);
        requirePhoto(listing);
        requireLeasingAllowed(listing);
        requireNewCarAllowed(listing);
        requireQuotaAvailable(listing);

        Instant now = Instant.now();
        boolean firstPublication = listing.getPublishedAt() == null;
        if (firstPublication) {
            listing.setPublishedAt(now);
        }
        listing.setExpiresAt(now.plus(properties.expiry()));
        listing.setStatus(ListingStatus.ACTIVE);

        if (firstPublication) {
            // The price the market first saw. Everything before this was a draft.
            priceHistory.save(ListingPriceHistory.of(listing, PriceChangeReason.INITIAL));
        }

        screen(listing);
        log.info("Listing {} published until {}{}", listing.getId(), listing.getExpiresAt(),
                listing.getStatus() == ListingStatus.PENDING_REVIEW ? ", held by detection" : "");
        events.publishEvent(new ListingToScore(listing.getId()));
        return respond(listing);
    }

    /**
     * Records that the vehicle sold. The seller only — an admin may remove a listing but
     * cannot assert an outcome on someone's behalf.
     *
     * <p>This exists so that a sale is recorded as a sale. Without it sellers delete the
     * listing instead, and the outcome — what actually changed hands, at what price — is
     * exactly the data that makes price estimation possible later.
     *
     * <p>A sold listing stays readable by its owner and leaves public search by virtue of
     * no longer being ACTIVE, which is the condition every search index is built on.
     */
    @Transactional
    public ListingResponse markSold(UUID callerId, boolean admin, UUID listingId) {
        Listing listing = loadAccessible(callerId, admin, listingId);

        if (!listing.getSeller().getId().equals(callerId)) {
            // The caller is an admin: they can see it, so 403 reveals nothing new.
            throw ApiException.forbidden("Only the seller can mark a listing as sold.");
        }

        requireTransition(listing, ListingStatus.SOLD);
        listing.setStatus(ListingStatus.SOLD);
        listing.setSoldAt(Instant.now());

        log.info("Listing {} marked sold", listing.getId());
        return respond(listing);
    }

    /** Hides a live listing without ending it. Frees the seller's quota slot. */
    @Transactional
    public ListingResponse unpublish(UUID callerId, boolean admin, UUID listingId) {
        Listing listing = loadAccessible(callerId, admin, listingId);
        requireTransition(listing, ListingStatus.PAUSED);
        listing.setStatus(ListingStatus.PAUSED);
        return respond(listing);
    }

    /**
     * Extends the expiry window by another full period. An expired listing is returned to
     * ACTIVE, which re-applies the quota check — the slot may have been taken meanwhile.
     */
    @Transactional
    public ListingResponse renew(UUID callerId, boolean admin, UUID listingId) {
        Listing listing = loadAccessible(callerId, admin, listingId);

        if (listing.getStatus() != ListingStatus.ACTIVE && listing.getStatus() != ListingStatus.EXPIRED) {
            throw ApiException.conflict("Only an active or expired listing can be renewed; this one is "
                    + listing.getStatus() + ".");
        }

        requireVerifiedAddress(callerId, admin);
        requireLeasingAllowed(listing);
        requireNewCarAllowed(listing);
        boolean backOnline = listing.getStatus() == ListingStatus.EXPIRED;
        if (backOnline) {
            requireTransition(listing, ListingStatus.ACTIVE);
            requireQuotaAvailable(listing);
            listing.setStatus(ListingStatus.ACTIVE);
        }

        // Measured from now, not from the old expiry, so renewing early is not punished
        // and renewing late does not back-date the window.
        listing.setExpiresAt(Instant.now().plus(properties.expiry()));
        if (backOnline) {
            screen(listing);
        }
        events.publishEvent(new ListingToScore(listing.getId()));
        return respond(listing);
    }

    /**
     * Detection, as the listing goes online: scored in this transaction, and held before anyone
     * sees it when detection says so (M5, decision D1). Never a listing a moderator has accepted
     * as it stands: an approval holds until the listing changes.
     */
    private void screen(Listing listing) {
        listings.saveAndFlush(listing);
        gate.screen(listing.getId())
                .filter(com.autox.moderation.risk.RiskGate::holds)
                .filter(assessment -> listing.getModerationStatus() != ModerationStatus.APPROVED)
                .ifPresent(assessment -> {
                    listing.hold(Instant.now());
                    gate.recordHold(listing.getId(), assessment);
                    log.info("Listing {} held before publication: score {} ({})", listing.getId(),
                            assessment.score(), assessment.reasons().stream()
                                    .map(reason -> reason.signal().label()).distinct().toList());
                });
    }

    /**
     * Soft delete. The row survives because the moderation trail and any dispute refer to
     * it; it simply stops existing for every read path.
     */
    @Transactional
    public void delete(UUID callerId, boolean admin, UUID listingId) {
        Listing listing = loadAccessible(callerId, admin, listingId);

        Instant now = Instant.now();
        if (listing.getStatus() != ListingStatus.REMOVED) {
            requireTransition(listing, ListingStatus.REMOVED);
            listing.setStatus(ListingStatus.REMOVED);
        }
        listing.setDeletedAt(now);
        // What detection found goes with the listing (the privacy page says so).
        risks.forget(listing.getId());
        // Its photos' fingerprints stay 90 days, so that its copies are still recognised (S2).
        fingerprints.listingsGone(List.of(listing.getId()), now);

        log.info("Listing {} soft-deleted by {}", listing.getId(), callerId);
    }

    /** Called by the sweeper. Returns how many listings fell due. */
    @Transactional
    public int expireDueListings() {
        return listings.expireDueListings(Instant.now());
    }

    // --- rules ------------------------------------------------------------

    private Listing loadAccessible(UUID callerId, boolean admin, UUID listingId) {
        return accessGuard.require(callerId, admin, listingId);
    }

    private void requireTransition(Listing listing, ListingStatus target) {
        ListingStatus current = listing.getStatus();
        if (current == target) {
            throw ApiException.conflict("Listing is already " + current + ".");
        }
        // The seller's table, whoever is calling. An administrator using these endpoints
        // acts as the seller would; what only a moderator may do — bringing a listing
        // back from REMOVED — has its own endpoints, which write the trail.
        if (!current.canSellerTransitionTo(target)) {
            throw ApiException.conflict("Cannot move a listing from " + current + " to " + target
                    + ". Allowed from " + current + ": " + current.sellerTargets() + ".");
        }
    }

    /**
     * A listing with no photograph is close to worthless to a buyer and drags down every
     * search result page it appears on. Checked only at publication, so a draft can be
     * written before the photos are ready.
     */
    private void requirePhoto(Listing listing) {
        if (images.findReadyByListing(listing.getId()).isEmpty()) {
            throw ApiException.photoRequired(
                    "Add at least one photo before publishing. Uploads that have not been confirmed do not count.");
        }
    }

    /**
     * Everything about a listing that a moderator's approval covers — which is everything
     * a buyer reads except the price.
     *
     * <p>The price, whether it is negotiable and the VAT flag are left out on purpose. A
     * seller lowering their price is the most ordinary edit there is, it cannot turn an
     * acceptable listing into an unacceptable one, and sending every price drop back
     * through review would bury the queue. {@code hideExactLocation} is left out too: it
     * is a privacy preference, not something the listing says.
     *
     * <p>Photos are not here because they are not changed through this service; adding or
     * removing one withdraws the approval where that happens, in
     * {@code ListingImageService}.
     */
    private static void applyDamage(Listing listing, com.autox.listing.dto.DamageDeclaration damage) {
        if (damage == null) {
            return;
        }
        if (damage.damaged()) {
            listing.declareDamage(damage.types(), damage.running(), damage.description().trim());
        } else {
            listing.declareUndamaged();
        }
    }

    private static void applyOffer(Listing listing, com.autox.listing.dto.LeasingDeclaration offer) {
        if (offer != null) {
            if (offer.offerType() == OfferType.LEASING) {
                listing.offerLeasing(offer.type(), offer.monthlyPayment(), offer.firstPayment(),
                        offer.durationMonths(), offer.mileagePerYear(), offer.optionPrice());
            } else {
                listing.offerForSale();
            }
        }
        requireLeasingAllowed(listing);
        requireNewCarAllowed(listing);
        if (listing.isLeasing() && listing.isDamaged()) {
            throw ApiException.validationFailed("A damaged vehicle cannot be a leasing offer.");
        }
    }

    /**
     * On the seller's role, not the caller's, so an administrator editing a listing is held to it
     * too. Checked again at each going online, for an account that has stopped being a dealer.
     */
    /** A draft can be saved unverified, so nothing is lost; going online is what needs the address. */
    private void requireVerifiedAddress(UUID callerId, boolean admin) {
        if (!admin) {
            emailVerification.requireVerified(callerId);
        }
    }

    /**
     * A car sold as new is a dealer's. On the seller's role, like leasing, at the same moments:
     * creating, editing, publishing and renewing.
     */
    private static void requireNewCarAllowed(Listing listing) {
        if (listing.getVehicleCondition() == VehicleCondition.NEW
                && listing.getSeller().getRole() != UserRole.PROFESSIONNEL) {
            throw ApiException.newCarProfessionalOnly();
        }
    }

    private static void requireLeasingAllowed(Listing listing) {
        if (listing.isLeasing() && listing.getSeller().getRole() != UserRole.PROFESSIONNEL) {
            throw ApiException.leasingProfessionalOnly();
        }
    }

    private static List<Object> contentOf(Listing listing) {
        List<Object> content = new java.util.ArrayList<>();
        content.add(listing.getTitle());
        content.add(listing.getDescription());

        content.add(listing.getCountry() == null ? null : listing.getCountry().getCode());
        content.add(listing.getGeoPlace() == null ? null : listing.getGeoPlace().getId());
        content.add(listing.getPostalCode());
        content.add(listing.getCity());

        content.add(listing.getMake() == null ? null : listing.getMake().getId());
        content.add(listing.getModel() == null ? null : listing.getModel().getId());
        content.add(listing.getTrim() == null ? null : listing.getTrim().getId());
        content.add(listing.getMakeText());
        content.add(listing.getModelText());
        content.add(listing.getVersionText());

        content.add(listing.getFirstRegistrationYear());
        content.add(listing.getFirstRegistrationMonth());
        content.add(listing.getMileageKm());
        content.add(listing.getFuelType());
        content.add(listing.getGearbox());
        content.add(listing.getBodyType());
        content.add(listing.getDrivetrain());
        content.add(listing.getPowerHp());
        content.add(listing.getPowerKw());
        content.add(listing.getEngineDisplacementCc());
        content.add(listing.getDoors());
        content.add(listing.getSeats());
        content.add(listing.getVehicleCondition());
        content.add(listing.getExteriorColor());
        content.add(listing.getColorText());
        content.add(listing.getMetallicPaint());
        content.add(listing.getInteriorMaterial());
        content.add(listing.getOwnerCount());
        content.add(listing.getServiceHistory());
        content.add(listing.getWarrantyMonths());
        content.add(listing.getTechnicalInspectionValidUntil());
        content.add(listing.getCo2EmissionsGKm());
        content.add(listing.getEmissionClass());
        content.add(listing.getVin());
        content.add(listing.getOfferType());
        content.add(listing.getLeasingType());
        content.add(listing.getLeasingMonthly());
        content.add(listing.getLeasingFirstPayment());
        content.add(listing.getLeasingDurationMonths());
        content.add(listing.getLeasingMileagePerYear());
        content.add(listing.getLeasingOptionPrice());
        content.add(listing.isDamaged());
        content.add(listing.getDamageTypes());
        content.add(listing.getDamageRunning());
        content.add(listing.getDamageDescription());
        content.add(listing.getFeatures().stream().map(VehicleFeature::getCode).sorted().toList());
        return content;
    }

    /** The active-listing cap, checked under the seller's row lock. See {@link ListingQuotaPolicy}. */
    private void requireQuotaAvailable(Listing listing) {
        quotaPolicy.requireRoomForOneMore(listing.getSeller());
    }

    /**
     * Appends to the price series, if the price actually moved.
     *
     * <p>Only for a listing that has been published. Changing the price of a draft is
     * composition, not a market signal: nobody saw the old number, and recording it would
     * fill the series that price estimation will learn from with noise.
     *
     * <p>A currency change counts, because an amount without its currency says nothing.
     */
    private void recordPriceChange(Listing listing, long previousAmount, Currency previousCurrency) {
        if (listing.getPublishedAt() == null) {
            return;
        }
        boolean moved = listing.getPriceAmount() != previousAmount
                || !listing.getPriceCurrency().getCode().equals(previousCurrency.getCode());
        if (!moved) {
            return;
        }

        priceHistory.save(ListingPriceHistory.of(listing, PriceChangeReason.SELLER_EDIT));
        log.info("Listing {} price changed from {} {} to {} {}", listing.getId(),
                previousAmount, previousCurrency.getCode(),
                listing.getPriceAmount(), listing.getPriceCurrency().getCode());
    }

    // --- field mapping ----------------------------------------------------

    private void applyLocation(Listing listing, UUID geoPlaceId, String postalCode, String city, String countryCode) {
        if (geoPlaceId != null) {
            GeoPlace place = geoPlaces.findById(geoPlaceId)
                    .orElseThrow(() -> ApiException.validationFailed("geoPlaceId does not match a known place."));
            listing.setGeoPlace(place);
            listing.setCountry(place.getCountry());
            // Denormalised so radius search needs no join.
            listing.setLatitude(place.getLatitude());
            listing.setLongitude(place.getLongitude());
            listing.setPostalCode(null);
            listing.setCity(null);
            return;
        }

        Country country = requireCountry(countryCode);
        listing.setGeoPlace(null);
        listing.setCountry(country);
        listing.setPostalCode(requireText(postalCode, "postalCode"));
        listing.setCity(requireText(city, "city"));
        // Unknown until the gazetteer can resolve this postal code.
        listing.setLatitude(null);
        listing.setLongitude(null);
    }

    /**
     * Catalogue reference or free text, never a mixture. The composite foreign keys in the
     * schema would catch an incoherent pair anyway; failing here turns a 500 from the
     * driver into a 400 that names the problem.
     */
    private void applyVehicleIdentity(Listing listing, UUID makeId, UUID modelId, UUID trimId,
                                      String makeText, String modelText, String versionText) {
        if (makeId != null) {
            VehicleMake make = makes.findActiveById(makeId)
                    .orElseThrow(() -> ApiException.validationFailed("makeId does not match an active make."));
            VehicleModel model = models.findActiveById(modelId)
                    .orElseThrow(() -> ApiException.validationFailed("modelId does not match an active model."));
            if (!model.getMake().getId().equals(make.getId())) {
                throw ApiException.validationFailed("modelId does not belong to makeId.");
            }

            VehicleTrim trim = null;
            if (trimId != null) {
                trim = trims.findActiveById(trimId)
                        .orElseThrow(() -> ApiException.validationFailed("trimId does not match an active trim."));
                if (!trim.getModel().getId().equals(model.getId())) {
                    throw ApiException.validationFailed("trimId does not belong to modelId.");
                }
            }

            listing.setMake(make);
            listing.setModel(model);
            listing.setTrim(trim);
            listing.setMakeText(null);
            listing.setModelText(null);
        } else {
            listing.setMake(null);
            listing.setModel(null);
            listing.setTrim(null);
            listing.setMakeText(requireText(makeText, "makeText"));
            listing.setModelText(requireText(modelText, "modelText"));
        }
        listing.setVersionText(blankToNull(versionText == null ? "" : versionText));
    }

    private void replaceFeatures(Listing listing, Set<String> codes) {
        listing.getFeatures().clear();
        if (codes.isEmpty()) {
            return;
        }
        Set<String> wanted = codes.stream().map(code -> code.trim().toUpperCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));

        List<VehicleFeature> found = features.findActiveByCodes(wanted);
        if (found.size() != wanted.size()) {
            Set<String> known = found.stream().map(VehicleFeature::getCode).collect(java.util.stream.Collectors.toSet());
            wanted.removeAll(known);
            throw ApiException.validationFailed("Unknown feature codes: " + wanted + ".");
        }
        listing.getFeatures().addAll(found);
    }

    private Currency requireCurrency(String code) {
        return currencies.findById(code)
                .orElseThrow(() -> ApiException.validationFailed(
                        "currencyCode '" + code + "' is not a supported currency."));
    }

    private Country requireCountry(String code) {
        return countries.findEnabledByCode(code)
                .orElseThrow(() -> ApiException.validationFailed(
                        "countryCode '" + code + "' is not an enabled market."));
    }

    private static String requireText(String value, String field) {
        String trimmed = value == null ? null : value.trim();
        if (trimmed == null || trimmed.isEmpty()) {
            throw ApiException.validationFailed(field + " is required.");
        }
        return trimmed;
    }

    private static String normalizeVin(String vin) {
        return vin == null ? null : vin.trim().toUpperCase(Locale.ROOT);
    }

    private static Short toShort(Integer value) {
        return value == null ? null : value.shortValue();
    }

    private static String trimToNull(String value) {
        return value == null ? null : blankToNull(value);
    }

    private static String blankToNull(String value) {
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
