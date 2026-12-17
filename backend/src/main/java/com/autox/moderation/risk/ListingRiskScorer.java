package com.autox.moderation.risk;

import com.autox.assistant.ContactMask;
import com.autox.search.MarketPrice;
import com.autox.search.dto.PriceIndicator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Detection (docs/trust-safety-plan.md §1): scores a listing from its own data, its seller's
 * and the market's, and stores the score with its reasons in {@code listing_risk}.
 *
 * <p><b>Flag only.</b> A score of {@value #FLAG_AT} or more puts the listing at the front of the
 * moderation queue, with the reasons; nothing else changes. Holding a listing before publication
 * comes later (M5), after the false positives have been measured on real decisions.
 *
 * <p>The score is the sum of the weights of the signals found ({@link RiskSignal}), at most 100.
 * Each reason is stored as a code, its weight and what it found ({@code params}); the moderator's
 * sentence is written when read ({@link RiskWording}), so a better sentence applies to every row.
 *
 * <p>The measurement that keeps these rules honest, on the demo listings (all legitimate: every
 * flag is a false positive) and on a set of fabricated scams, is {@code ListingRiskMeasurementTest}.
 */
@Service
public class ListingRiskScorer {

    /** The rules' version, stored with each score. Raise it when a rule or a weight changes. */
    public static final int VERSION = 3;

    /** From this score a listing is flagged for the moderators. */
    public static final int FLAG_AT = 30;

    /** S1, mild: a price under this fraction of the comparables' median. */
    static final double MILD_RATIO = 0.70;

    /** S1: a price under this fraction of the comparables' median. */
    static final double LOW_RATIO = 0.60;

    /** S1, strong: under this fraction. */
    static final double STRONG_RATIO = 0.45;

    /** S5: a private account younger than this… */
    static final Duration NEW_ACCOUNT = Duration.ofDays(7);

    /** …publishing this many listings within {@link #BURST_WINDOW}. */
    static final int PRIVATE_BURST = 3;

    /** S5: an unverified dealer publishing this many within {@link #BURST_WINDOW}. */
    static final int PRO_BURST = 15;

    static final Duration BURST_WINDOW = Duration.ofHours(24);

    /** S7: more than this many km a year is not a car's life. */
    static final int MAX_KM_PER_YEAR = 60_000;

    /** S7: fewer than this many km a year, on a car older than {@link #LOW_MILEAGE_AGE}. */
    static final int MIN_KM_PER_YEAR = 500;

    static final int LOW_MILEAGE_AGE = 3;

    /** S7: a new car has done delivery miles, no more. */
    static final int NEW_CAR_MAX_KM = 100;

    /** S7: the power may differ from the catalogue version's by this fraction (rounding, kW vs hp). */
    static final double POWER_TOLERANCE = 0.10;

    /** S8: upheld reports in this window… */
    static final Duration REPORT_WINDOW = Duration.ofDays(90);

    /** …this many of them. */
    static final int UPHELD_REPORTS = 2;

    private static final Pattern LINK = Pattern.compile(
            "(?i)\\bhttps?://|\\bwww\\.[a-z0-9-]+\\.|\\b[a-z0-9-]+\\.(?:com|fr|net|org|eu|io|be)(?:/|\\b)");
    private static final Pattern WHATSAPP = Pattern.compile("(?i)whats\\s?app|wa\\.me");
    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    private final NamedParameterJdbcTemplate jdbc;
    private final MarketPrice market;
    private final ObjectMapper json;
    private final Clock clock;
    private final PhotoFingerprints photos;
    private final ContactFingerprints contacts;

    public ListingRiskScorer(NamedParameterJdbcTemplate jdbc, MarketPrice market, ObjectMapper json, Clock clock,
                             PhotoFingerprints photos, ContactFingerprints contacts) {
        this.jdbc = jdbc;
        this.market = market;
        this.json = json;
        this.clock = clock;
        this.photos = photos;
        this.contacts = contacts;
    }

    /** One reason: the signal, its weight in this score, and what was found. */
    public record Reason(RiskSignal signal, int weight, Map<String, Object> params) {
    }

    /** A listing's assessment: the score and its reasons, strongest first. */
    public record Assessment(UUID listingId, int score, List<Reason> reasons) {

        public boolean flagged() {
            return score >= FLAG_AT;
        }

        public boolean has(RiskSignal signal) {
            return reasons.stream().anyMatch(reason -> reason.signal() == signal);
        }
    }

    /** Scores the listing and stores the result. Empty when the listing does not exist. */
    @Transactional
    public Optional<Assessment> score(UUID listingId) {
        return scoreInCurrentTransaction(listingId);
    }

    /**
     * {@link #score}, without a transaction boundary of its own: for {@link RiskGate}, which runs it
     * in a savepoint of the seller's transaction. A failure here must roll back to the savepoint
     * alone, which a nested {@code @Transactional} would not allow: it would mark the seller's
     * whole transaction for rollback.
     */
    public Optional<Assessment> scoreInCurrentTransaction(UUID listingId) {
        // S6 compares the seller's details as they are now: their digests are written again first.
        jdbc.queryForList("SELECT seller_id FROM listing WHERE id = :id", new MapSqlParameterSource("id", listingId),
                UUID.class).forEach(contacts::refresh);
        Optional<Assessment> assessment = assess(listingId);
        assessment.ifPresent(this::store);
        return assessment;
    }

    /** Scores the listing without storing anything: what the measurement runs. */
    @Transactional(readOnly = true)
    public Optional<Assessment> assess(UUID listingId) {
        List<Facts> found = jdbc.query("""
                SELECT l.id, l.seller_id, l.title, l.description, l.price_amount, l.price_currency_code,
                       l.mileage_km, l.first_registration_year, l.first_registration_month, l.vehicle_condition,
                       l.power_hp, md.year_from AS model_year_from, md.name AS model_name, t.power_hp AS trim_power_hp,
                       u.role, u.created_at AS account_created_at, p.verification_status
                  FROM listing l
                  JOIN app_user u ON u.id = l.seller_id
                  LEFT JOIN vehicle_model md ON md.id = l.model_id
                  LEFT JOIN vehicle_trim t ON t.id = l.trim_id
                  LEFT JOIN pro_profile p ON p.user_id = u.id
                 WHERE l.id = :id""",
                new MapSqlParameterSource("id", listingId),
                (rs, row) -> new Facts(
                        rs.getObject("id", UUID.class),
                        rs.getObject("seller_id", UUID.class),
                        rs.getString("title"),
                        rs.getString("description"),
                        rs.getLong("price_amount"),
                        rs.getString("price_currency_code"),
                        rs.getObject("mileage_km", Integer.class),
                        rs.getObject("first_registration_year", Integer.class),
                        rs.getObject("first_registration_month", Integer.class),
                        rs.getString("vehicle_condition"),
                        rs.getObject("power_hp", Integer.class),
                        rs.getObject("model_year_from", Integer.class),
                        rs.getString("model_name"),
                        rs.getObject("trim_power_hp", Integer.class),
                        rs.getString("role"),
                        rs.getTimestamp("account_created_at").toInstant(),
                        rs.getString("verification_status")));
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Facts facts = found.get(0);
        Instant now = clock.instant();

        List<Reason> reasons = new ArrayList<>();
        priceBelowMarket(facts).ifPresent(reasons::add);
        photoReused(facts, now).ifPresent(reasons::add);
        reasons.addAll(scamWording(facts));
        contactInText(facts).ifPresent(reasons::add);
        burstPublishing(facts, now).ifPresent(reasons::add);
        sharedContact(facts).ifPresent(reasons::add);
        impossibleValues(facts, now).ifPresent(reasons::add);
        sellerHistory(facts, now).ifPresent(reasons::add);

        reasons.sort((a, b) -> Integer.compare(b.weight(), a.weight()));
        int score = Math.min(100, reasons.stream().mapToInt(Reason::weight).sum());
        return Optional.of(new Assessment(facts.id(), score, List.copyOf(reasons)));
    }

    /**
     * The seller's other listings published within {@link #BURST_WINDOW} of now: when S5 finds a
     * burst, it is the burst's, and the listings published before the one that revealed it are
     * scored again.
     */
    @Transactional(readOnly = true)
    public List<UUID> burstSiblings(UUID listingId) {
        return jdbc.queryForList("""
                SELECT o.id FROM listing l
                  JOIN listing o ON o.seller_id = l.seller_id AND o.id <> l.id
                 WHERE l.id = :id AND o.deleted_at IS NULL AND o.status = 'ACTIVE' AND o.published_at >= :since""",
                new MapSqlParameterSource("id", listingId)
                        .addValue("since", Timestamp.from(clock.instant().minus(BURST_WINDOW))),
                UUID.class);
    }

    // ---- the signals ---------------------------------------------------------------------------

    /** S1, by the price indicator's own rule and comparables. */
    private Optional<Reason> priceBelowMarket(Facts facts) {
        PriceIndicator indicator = market.indicators(List.of(facts.id())).get(facts.id());
        if (indicator == null || indicator.medianPriceAmount() <= 0) {
            return Optional.empty();
        }
        double ratio = (double) facts.price() / indicator.medianPriceAmount();
        if (ratio >= MILD_RATIO) {
            return Optional.empty();
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("ratio", Math.round(ratio * 100) / 100.0);
        params.put("median", indicator.medianPriceAmount());
        params.put("comparables", indicator.comparableCount());
        params.put("currency", facts.currency());
        int weight = ratio < STRONG_RATIO ? RiskSignal.STRONG_PRICE_WEIGHT
                : ratio < LOW_RATIO ? RiskSignal.PRICE_BELOW_MARKET.weight()
                : RiskSignal.MILD_PRICE_WEIGHT;
        return Optional.of(new Reason(RiskSignal.PRICE_BELOW_MARKET, weight, params));
    }

    /**
     * S2: the photos of this listing that copy another seller's, and the closest of those copies,
     * which the moderator sees beside ours.
     */
    private Optional<Reason> photoReused(Facts facts, Instant now) {
        List<PhotoFingerprints.Match> matches = photos.copiedBy(facts.id(), now);
        if (matches.isEmpty()) {
            return Optional.empty();
        }
        PhotoFingerprints.Match closest = matches.get(0);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("photos", matches.stream().map(PhotoFingerprints.Match::ourImageId).distinct().count());
        params.put("listings", matches.stream().map(PhotoFingerprints.Match::theirListingId).distinct().count());
        params.put("distance", closest.distance());
        params.put("ourImageId", closest.ourImageId().toString());
        params.put("theirImageId", closest.theirImageId().toString());
        params.put("theirListingId", closest.theirListingId().toString());
        params.put("theirSellerId", closest.theirSellerId().toString());
        params.put("theirListingGone", closest.theirListingGone());
        return Optional.of(new Reason(RiskSignal.PHOTO_REUSED, RiskSignal.PHOTO_REUSED.weight(), params));
    }

    /** S6: the other accounts with the seller's phone or e-mail; strong when one of them is suspended. */
    private Optional<Reason> sharedContact(Facts facts) {
        List<ContactFingerprints.Shared> shared = contacts.sharedWith(facts.sellerId());
        if (shared.isEmpty()) {
            return Optional.empty();
        }
        boolean suspended = shared.stream().anyMatch(ContactFingerprints.Shared::suspended);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("kinds", shared.stream().map(ContactFingerprints.Shared::kind).distinct().sorted().toList());
        params.put("accounts", shared.stream().map(ContactFingerprints.Shared::userId).distinct().count());
        params.put("suspended", suspended);
        params.put("accountIds", shared.stream().map(found -> found.userId().toString()).distinct().limit(5).toList());
        int weight = suspended ? RiskSignal.STRONG_SHARED_CONTACT_WEIGHT : RiskSignal.SHARED_CONTACT.weight();
        return Optional.of(new Reason(RiskSignal.SHARED_CONTACT, weight, params));
    }

    /** S3: one reason per rule found, the total capped at {@link RiskSignal#WORDING_CAP}. */
    private static List<Reason> scamWording(Facts facts) {
        List<Reason> reasons = new ArrayList<>();
        int left = RiskSignal.WORDING_CAP;
        for (ScamPhrases.Found found : ScamPhrases.find(facts.text())) {
            int weight = Math.min(RiskSignal.SCAM_WORDING.weight(), left);
            if (weight <= 0) {
                break;
            }
            left -= weight;
            reasons.add(new Reason(RiskSignal.SCAM_WORDING, weight,
                    Map.of("rule", found.rule().name(), "phrase", found.phrase())));
        }
        return reasons;
    }

    /**
     * S4: what kinds of contact details the title or the description holds, and whether the seller
     * asks to be reached only off the site (then it weighs more, with or without the details).
     */
    private static Optional<Reason> contactInText(Facts facts) {
        String text = facts.text();
        List<String> kinds = new ArrayList<>();
        if (ContactMask.containsPhone(text)) {
            kinds.add("PHONE");
        }
        if (ContactMask.containsEmail(text)) {
            kinds.add("EMAIL");
        }
        if (LINK.matcher(text).find()) {
            kinds.add("LINK");
        }
        if (WHATSAPP.matcher(text).find()) {
            kinds.add("WHATSAPP");
        }
        Optional<String> offSiteOnly = ScamPhrases.offSiteOnly(text);
        if (kinds.isEmpty() && offSiteOnly.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("kinds", kinds);
        offSiteOnly.ifPresent(phrase -> params.put("onlyOffSite", phrase));
        int weight = offSiteOnly.isPresent() ? RiskSignal.OFF_SITE_ONLY_WEIGHT : RiskSignal.CONTACT_IN_TEXT.weight();
        return Optional.of(new Reason(RiskSignal.CONTACT_IN_TEXT, weight, params));
    }

    /** S5: a new private account, or an unverified dealer, publishing fast. */
    private Optional<Reason> burstPublishing(Facts facts, Instant now) {
        boolean pro = "PROFESSIONNEL".equals(facts.role());
        boolean newAccount = facts.accountCreatedAt().isAfter(now.minus(NEW_ACCOUNT));
        if (pro ? "APPROVED".equals(facts.verificationStatus()) : !newAccount) {
            return Optional.empty();
        }
        Integer published = jdbc.queryForObject("""
                SELECT count(*) FROM listing
                 WHERE seller_id = :seller AND deleted_at IS NULL AND published_at >= :since""",
                new MapSqlParameterSource("seller", facts.sellerId())
                        .addValue("since", Timestamp.from(now.minus(BURST_WINDOW))),
                Integer.class);
        int count = published == null ? 0 : published;
        if (count < (pro ? PRO_BURST : PRIVATE_BURST)) {
            return Optional.empty();
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("published", count);
        params.put("pro", pro);
        params.put("accountAgeDays", Duration.between(facts.accountCreatedAt(), now).toDays());
        return Optional.of(new Reason(RiskSignal.BURST_PUBLISHING, RiskSignal.BURST_PUBLISHING.weight(), params));
    }

    /** S7: the findings, one reason for all of them (the weight is low: these are often typos). */
    private static Optional<Reason> impossibleValues(Facts facts, Instant now) {
        List<Map<String, Object>> findings = new ArrayList<>();
        Integer mileage = facts.mileageKm();
        boolean isNew = "NEW".equals(facts.condition());

        if (isNew && mileage != null && mileage > NEW_CAR_MAX_KM) {
            findings.add(Map.of("check", "NEW_WITH_MILEAGE", "mileageKm", mileage));
        }
        if (!isNew && mileage != null && facts.year() != null) {
            LocalDate today = LocalDate.ofInstant(now, PARIS);
            int month = facts.month() == null ? 7 : facts.month();
            double age = today.getYear() + (today.getMonthValue() - 1) / 12.0 - (facts.year() + (month - 1) / 12.0);
            if (age >= 1) {
                long perYear = Math.round(mileage / age);
                if (perYear > MAX_KM_PER_YEAR) {
                    findings.add(Map.of("check", "MILEAGE_TOO_HIGH", "kmPerYear", perYear));
                } else if (age > LOW_MILEAGE_AGE && perYear < MIN_KM_PER_YEAR) {
                    findings.add(Map.of("check", "MILEAGE_TOO_LOW", "kmPerYear", perYear,
                            "years", (int) Math.floor(age)));
                }
            }
        }
        if (facts.year() != null && facts.modelYearFrom() != null && facts.year() < facts.modelYearFrom()) {
            findings.add(Map.of("check", "BEFORE_MODEL", "year", facts.year(),
                    "modelYearFrom", facts.modelYearFrom(), "model", facts.modelName()));
        }
        if (facts.powerHp() != null && facts.trimPowerHp() != null && facts.trimPowerHp() > 0
                && Math.abs(facts.powerHp() - facts.trimPowerHp()) > facts.trimPowerHp() * POWER_TOLERANCE) {
            findings.add(Map.of("check", "POWER_OFF_VERSION", "powerHp", facts.powerHp(),
                    "versionPowerHp", facts.trimPowerHp()));
        }
        return findings.isEmpty()
                ? Optional.empty()
                : Optional.of(new Reason(RiskSignal.IMPOSSIBLE_VALUES, RiskSignal.IMPOSSIBLE_VALUES.weight(),
                        Map.of("findings", findings)));
    }

    /** S8: a fraud decision that still stands, or reports upheld lately. */
    private Optional<Reason> sellerHistory(Facts facts, Instant now) {
        MapSqlParameterSource seller = new MapSqlParameterSource("seller", facts.sellerId())
                .addValue("since", Timestamp.from(now.minus(REPORT_WINDOW)));
        Integer fraud = jdbc.queryForObject("""
                SELECT count(*) FROM moderation_action ma
                  JOIN listing x ON x.id = ma.listing_id
                 WHERE x.seller_id = :seller
                   AND ma.action IN ('REJECT', 'REMOVE') AND ma.reason_code = 'SUSPECTED_FRAUD'
                   AND NOT EXISTS (SELECT 1 FROM moderation_action back
                                    WHERE back.listing_id = ma.listing_id AND back.action = 'REINSTATE'
                                      AND back.created_at > ma.created_at)""",
                seller, Integer.class);
        Integer upheld = jdbc.queryForObject("""
                SELECT (SELECT count(*) FROM listing_report r JOIN listing x ON x.id = r.listing_id
                         WHERE x.seller_id = :seller AND r.resolution = 'REMOVED' AND r.resolved_at >= :since)
                     + (SELECT count(*) FROM message_report r JOIN message m ON m.id = r.message_id
                         WHERE m.sender_id = :seller AND r.resolution = 'HIDDEN' AND r.resolved_at >= :since)""",
                seller, Integer.class);
        int fraudDecisions = fraud == null ? 0 : fraud;
        int upheldReports = upheld == null ? 0 : upheld;
        if (fraudDecisions == 0 && upheldReports < UPHELD_REPORTS) {
            return Optional.empty();
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("fraudDecisions", fraudDecisions);
        params.put("upheldReports", upheldReports);
        return Optional.of(new Reason(RiskSignal.SELLER_HISTORY, RiskSignal.SELLER_HISTORY.weight(), params));
    }

    // ---- storage -------------------------------------------------------------------------------

    private void store(Assessment assessment) {
        List<Map<String, Object>> reasons = assessment.reasons().stream()
                .map(reason -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("code", reason.signal().name());
                    row.put("weight", reason.weight());
                    row.put("params", reason.params());
                    return row;
                })
                .toList();
        String body;
        try {
            body = json.writeValueAsString(reasons);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("A risk reason could not be written as JSON", e);
        }
        // The yearly figures count flags: one each time a listing crosses the line, not each rescoring.
        Instant now = clock.instant();
        boolean wasFlagged = jdbc.query("SELECT score FROM listing_risk WHERE listing_id = :id",
                        new MapSqlParameterSource("id", assessment.listingId()), (rs, n) -> rs.getInt("score"))
                .stream().anyMatch(previous -> previous >= FLAG_AT);
        if (assessment.score() >= FLAG_AT && !wasFlagged) {
            recordEvent(jdbc, assessment.listingId(), "FLAGGED", assessment.score(), now);
        }
        jdbc.update("""
                INSERT INTO listing_risk (listing_id, score, reasons, computed_at, version)
                VALUES (:id, :score, CAST(:reasons AS jsonb), :at, :version)
                ON CONFLICT (listing_id) DO UPDATE
                   SET score = EXCLUDED.score, reasons = EXCLUDED.reasons,
                       computed_at = EXCLUDED.computed_at, version = EXCLUDED.version""",
                new MapSqlParameterSource("id", assessment.listingId())
                        .addValue("score", assessment.score())
                        .addValue("reasons", body)
                        .addValue("at", Timestamp.from(now))
                        .addValue("version", VERSION));
    }

    /** A listing held before publication, for the transparency figures. In the caller's transaction. */
    public void recordHold(UUID listingId, int score) {
        recordEvent(jdbc, listingId, "HELD", score, clock.instant());
    }

    /** A flag or a hold, for the transparency figures ({@code detection_event}). */
    static void recordEvent(NamedParameterJdbcTemplate jdbc, UUID listingId, String kind, int score, Instant at) {
        jdbc.update("INSERT INTO detection_event (listing_id, kind, score, at) VALUES (:id, :kind, :score, :at)",
                new MapSqlParameterSource("id", listingId).addValue("kind", kind).addValue("score", score)
                        .addValue("at", Timestamp.from(at)));
    }

    /** What the signals read about the listing and its seller, in one query. */
    private record Facts(UUID id, UUID sellerId, String title, String description, long price, String currency,
                         Integer mileageKm, Integer year, Integer month, String condition, Integer powerHp,
                         Integer modelYearFrom, String modelName, Integer trimPowerHp, String role,
                         Instant accountCreatedAt, String verificationStatus) {

        String text() {
            return (title == null ? "" : title) + "\n" + (description == null ? "" : description);
        }
    }
}
