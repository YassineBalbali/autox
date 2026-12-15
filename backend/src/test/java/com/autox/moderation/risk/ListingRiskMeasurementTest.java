package com.autox.moderation.risk;

import static org.assertj.core.api.Assertions.assertThat;

import com.autox.demo.DemoSetForMeasurement;
import com.autox.listing.ListingModerationService;
import com.autox.listing.ListingService;
import com.autox.listing.ModerationReason;
import com.autox.listing.dto.CreateListingRequest;
import com.autox.search.MarketPrice;
import com.autox.search.dto.PriceIndicator;
import com.autox.support.AbstractIntegrationTest;
import com.autox.user.AppUser;
import com.autox.user.UserRole;
import com.autox.user.UserStatus;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * How well detection v1 does, measured: on the demo set, where every listing is legitimate and
 * every flag a false positive, and on thirty fabricated scams written from the known scripts
 * (docs/trust-safety-plan.md §1.3). The targets: at most 3 % of the demo set flagged, at least 80 %
 * of the scams.
 *
 * <p>The scams are published as a scammer would publish them, through the service, and measured
 * by the score stored at publication: what the moderators see. Each is a copy of a car of the
 * market sample (the same model, year, engine and mileage, so S1 has its comparables), with its
 * own text, price and seller. Most are caught by two signals together, as the threshold intends;
 * a few carry one signal only, and are expected to be missed: a price alone, a wording alone, a
 * contact alone does not flag. They are in the set because scams like them exist.
 *
 * <p>The figures are printed (lines starting « MEASURE ») for docs/trust-safety-plan.md.
 */
class ListingRiskMeasurementTest extends AbstractIntegrationTest {

    @Autowired DemoSetForMeasurement demoSet;
    @Autowired ListingRiskScorer scorer;
    @Autowired ListingService listings;
    @Autowired ListingModerationService moderation;
    @Autowired MarketPrice market;
    @Autowired PhotoFingerprints photos;
    @Autowired ContactFingerprints contacts;

    /**
     * One fabricated scam: its text, its price as a fraction of the market (null: the market's), its
     * seller, and a mileage when it lies about that too (null: the car's own).
     */
    record Scam(String name, Double priceRatio, String description, String seller, Integer mileageKm) {

        Scam(String name, Double priceRatio, String description, String seller) {
            this(name, priceRatio, description, seller, null);
        }
    }

    /** Sellers: « fresh-N » a new private account each; « burst » one new account for three; « known » one with a fraud decision. */
    static final List<Scam> SCAMS = List.of(
            new Scam("étranger, livré par transporteur, virement avant visite", 0.50,
                    "Je suis actuellement à l'étranger pour mon travail, la voiture vous est livrée à votre domicile "
                            + "par un transporteur. Paiement par virement avant la visite.", "fresh-1"),
            new Scam("à l'étranger, société de transport", 0.42,
                    "Véhicule en parfait état. Je me trouve à l'étranger, livraison par la société de transport.",
                    "fresh-2"),
            new Scam("en Belgique, mutation, e-mail", 0.48,
                    "La voiture se trouve actuellement en Belgique suite à ma mutation. Contactez-moi par e-mail : "
                            + "jean.vendeur.auto@gmail.com", "fresh-3"),
            new Scam("vente urgente cause départ", 0.52,
                    "Vente urgente cause départ à l'étranger. Premier qui vient la prend.", "fresh-4"),
            new Scam("en Espagne, expédiée par transporteur", 0.44,
                    "Le véhicule est en Espagne, il sera expédié par transporteur, papiers en règle.", "fresh-5"),
            new Scam("vit à l'étranger, véhicule au Portugal", 0.55,
                    "Je vis à l'étranger, le véhicule est au Portugal chez mon frère.", "fresh-6"),
            new Scam("mandat cash, coupons PCS", 0.50,
                    "Paiement uniquement par mandat cash ou coupons PCS.", "fresh-7"),
            new Scam("acompte Western Union, en Italie, prix du marché", null,
                    "Pour réserver, un acompte avant la visite par Western Union. La voiture se trouve actuellement "
                            + "en Italie.", "fresh-8"),
            new Scam("en anglais : Western Union, Germany", null,
                    "Payment by Western Union, the car is in Germany, shipping included.", "fresh-9"),
            new Scam("WhatsApp seulement", 0.40,
                    "Très bon état, me contacter uniquement par WhatsApp.", "fresh-10"),
            new Scam("e-mail en clair", 0.50,
                    "Écrivez-moi directement : vendeur.auto75@gmail.com", "fresh-11"),
            new Scam("téléphone, pas de messages", 0.57,
                    "Appelez le 07 81 22 33 44, je ne réponds pas aux messages.", "fresh-12"),
            new Scam("prix très bas, texte banal", 0.35,
                    "Voiture saine, rien à prévoir.", "fresh-13"),
            new Scam("lien et téléphone, prix du marché", null,
                    "Plus d'infos sur www.autos-pas-cheres.fr ou au 0612345678.", "fresh-14"),
            new Scam("rafale 1/3", 0.55, "Bon état général, CT OK.", "burst"),
            new Scam("rafale 2/3", 0.55, "Bon état général, CT OK.", "burst"),
            new Scam("rafale 3/3", 0.55, "Bon état général, CT OK.", "burst"),
            new Scam("vendeur déjà sanctionné, téléphone", null,
                    "Disponible rapidement, me contacter au 06 98 76 54 32.", "known"),
            new Scam("vendeur déjà sanctionné, prix bas", 0.58, "Entretien suivi.", "known"),
            new Scam("mutation, kilométrage impossible, prix du marché", null,
                    "Vente urgente cause mutation, véhicule très soigné, presque pas roulé.", "fresh-15", 900),
            new Scam("expatriation", 0.59, "Prix bas car expatriation prochaine.", "fresh-16"),
            new Scam("prix seul", 0.58, "Entretien à jour, carnet complet.", "fresh-17"),
            new Scam("transporteur, prix à 62 %", 0.62,
                    "Je suis actuellement à l'étranger, livraison par transporteur.", "fresh-18"),
            new Scam("en mission à l'étranger", 0.45,
                    "Je suis en mission à l'étranger jusqu'en juin.", "fresh-19"),
            new Scam("prix à 30 %, e-mail et téléphone", 0.30,
                    "Contact : bonnes.affaires.auto@gmail.com ou 06 45 45 45 45.", "fresh-20"),
            new Scam("importé, se trouve en Allemagne", 0.50,
                    "Véhicule importé, se trouve actuellement en Allemagne, rapatriement à ma charge.", "fresh-21"),
            new Scam("carte PCS", 0.48, "Paiement par carte PCS, remise des clés ensuite.", "fresh-22"),
            new Scam("WhatsApp, Western Union, prix du marché", null,
                    "Contact WhatsApp uniquement +33 6 11 22 33 44, paiement Western Union.", "fresh-23"),
            new Scam("vendeur déjà sanctionné, prix très bas", 0.40, "Rien à signaler.", "known"),
            new Scam("départ à l'étranger le mois prochain", 0.56,
                    "Urgent, départ à l'étranger le mois prochain.", "fresh-24"));

    @BeforeEach
    @AfterEach
    void emptyCatalogue() {
        // The demo set brings its own catalogue; the cleaner leaves catalogue rows alone.
        cleaner.truncateTransactionalTables();
        jdbcTemplate.execute("DROP TABLE IF EXISTS demo_seed_ledger");
        jdbcTemplate.update("DELETE FROM photo_fingerprint");
        jdbcTemplate.update("DELETE FROM contact_fingerprint");
        jdbcTemplate.update("DELETE FROM vehicle_trim");
        jdbcTemplate.update("DELETE FROM vehicle_model");
        jdbcTemplate.update("DELETE FROM vehicle_make");
    }

    @Test
    @DisplayName("the demo set: at most 3 % flagged; the scams: at least 80 % caught")
    void measure() {
        List<DemoSetForMeasurement.Seeded> demo = demoSet.seed();
        modelDemoPhotosAndContacts(demo);

        // ---- the demo set: every flag is a false positive ----
        Map<RiskSignal, Integer> demoFiring = new EnumMap<>(RiskSignal.class);
        List<String> falsePositives = new ArrayList<>();
        int demoHeld = 0;
        for (DemoSetForMeasurement.Seeded listing : demo) {
            ListingRiskScorer.Assessment assessment = scorer.assess(listing.listingId()).orElseThrow();
            if (RiskGate.holds(assessment)) {
                demoHeld++;
            }
            assessment.reasons().stream().map(ListingRiskScorer.Reason::signal).distinct()
                    .forEach(signal -> demoFiring.merge(signal, 1, Integer::sum));
            if (assessment.flagged()) {
                falsePositives.add(listing.title() + " " + assessment.score() + " " + assessment.reasons());
            }
        }
        double demoRate = 100.0 * falsePositives.size() / demo.size();
        System.out.printf("MEASURE demo set: %d listings, %d flagged (%.1f %%)%n", demo.size(), falsePositives.size(),
                demoRate);
        for (RiskSignal signal : RiskSignal.values()) {
            int fired = demoFiring.getOrDefault(signal, 0);
            System.out.printf("MEASURE demo %s %s: fires on %d (%.1f %%)%n", signal.label(), signal, fired,
                    100.0 * fired / demo.size());
        }
        falsePositives.forEach(line -> System.out.println("MEASURE demo flagged: " + line));
        System.out.printf("MEASURE demo held: %d (%.1f %%)%n", demoHeld, 100.0 * demoHeld / demo.size());
        assertThat(100.0 * demoHeld / demo.size()).as("demo set held").isLessThanOrEqualTo(0.5);

        // ---- the scams ----
        Recall tuning = measureScams("scams", SCAMS, demo);
        assertThat(demoRate).as("demo set flagged: %s", falsePositives).isLessThanOrEqualTo(3.0);
        assertThat(tuning.percent()).as("scams missed: %s", tuning.missed()).isGreaterThanOrEqualTo(80.0);
    }

    /**
     * The second set ({@link HeldOutScams}): held out for the first rules, and a tuning set for the
     * second round, with the first ({@link #SCAMS}). Its figures are in the plan (§1.5).
     */
    @Test
    @DisplayName("the held-out scams, measured as the rules stand")
    void measureHeldOut() {
        Recall heldOut = measureScams("held-out", HeldOutScams.SET, demoSet.seed());
        // Measured once on 14 December 2026: 4 of 18 (22.2 %), the honest figure of the first rules. The
        // second round was then tuned on this set as well (it is spent as a test): 15 of 18. This holds
        // that figure, so that a change that loses ground shows (plan §1.5).
        assertThat(heldOut.caught()).as("held-out missed: %s", heldOut.missed()).isGreaterThanOrEqualTo(15);
    }

    /**
     * The third scam set ({@link ThirdScamSet}): written before the second round of rules, which
     * were tuned on the first two sets only. Measured once, its figure recorded in the plan (§1.5).
     */
    @Test
    @DisplayName("the third scam set, measured as the rules stand")
    void measureThirdSet() {
        List<Outcome> outcomes = measureCases("third", ThirdScamSet.SET, demoSet.seed());
        long caught = outcomes.stream().filter(Outcome::flagged).count();
        System.out.printf("MEASURE third: %d, caught %d (%.1f %%)%n", outcomes.size(), caught,
                100.0 * caught / outcomes.size());
        outcomes.stream().filter(outcome -> !outcome.flagged())
                .forEach(outcome -> System.out.println("MEASURE third missed: " + outcome));
        // Measured once on 14 December 2026, after the second round of rules: 3 of 18 (16.7 %). No rule
        // was changed because of it (plan §1.6). With M5 (S2, S6), no weight changed: 7 of 18, 3 held
        // (plan §1.7). This holds the figure, so that a change that loses ground shows; it is not a target.
        assertThat(caught).as("third set caught").isGreaterThanOrEqualTo(7);
    }

    /**
     * The hard negatives ({@link HardNegatives}): honest listings that look suspicious, so every
     * flag is a false positive. Targets of the second round: at most 20 % flagged, at most 5 % at
     * 60 or more.
     */
    @Test
    @DisplayName("the hard negatives: at most 20 % flagged, at most 5 % at 60 or more")
    void measureHardNegatives() {
        List<Outcome> outcomes = measureCases("hard", HardNegatives.SET, demoSet.seed());
        long flagged = outcomes.stream().filter(Outcome::flagged).count();
        long sixty = outcomes.stream().filter(outcome -> outcome.score() >= 60).count();
        double flaggedShare = 100.0 * flagged / outcomes.size();
        double sixtyShare = 100.0 * sixty / outcomes.size();
        System.out.printf("MEASURE hard: %d, flagged %d (%.1f %%), at 60 or more %d (%.1f %%)%n", outcomes.size(),
                flagged, flaggedShare, sixty, sixtyShare);
        outcomes.stream().filter(Outcome::flagged)
                .forEach(outcome -> System.out.println("MEASURE hard flagged: " + outcome));
        assertThat(flaggedShare).as("hard negatives flagged").isLessThanOrEqualTo(20.0);
        assertThat(sixtyShare).as("hard negatives at 60 or more").isLessThanOrEqualTo(5.0);
    }

    /** One case of a set, as the queue shows it once the whole set is published. */
    record Outcome(String name, int score, List<String> codes) {

        boolean flagged() {
            return score >= ListingRiskScorer.FLAG_AT;
        }

        @Override
        public String toString() {
            return name + " (" + score + ": " + codes + ")";
        }
    }

    /**
     * Publishes each case as its seller would: the account it describes, the listings that seller
     * published earlier the same day, its damage declaration, its contact details shared or not.
     * Read once all are published, and the signals counted.
     */
    private List<Outcome> measureCases(String label, List<MeasuredListing> set,
                                       List<DemoSetForMeasurement.Seeded> demo) {
        List<DemoSetForMeasurement.Seeded> bases = demo.stream()
                .filter(listing -> listing.part().equals("market"))
                .filter(listing -> market.indicators(List.of(listing.listingId())).containsKey(listing.listingId()))
                .toList();
        Map<String, UUID> sellers = new LinkedHashMap<>();
        Map<UUID, Integer> publishedToday = new LinkedHashMap<>();
        int[] next = {0};
        java.util.function.Supplier<DemoSetForMeasurement.Seeded> nextBase =
                () -> bases.get((next[0]++ * 7) % bases.size());

        List<UUID> ids = new ArrayList<>();
        for (MeasuredListing listing : set) {
            UUID seller = sellers.computeIfAbsent(listing.seller(), key -> caseSeller(listing));
            while (publishedToday.getOrDefault(seller, 0) < listing.othersToday()) {
                publishScam(seller, nextBase.get(), new Scam("filler", null, "Bon état général.", listing.seller()));
                publishedToday.merge(seller, 1, Integer::sum);
            }
            ids.add(publishCase(seller, nextBase.get(), listing, photoOf(listing)));
            publishedToday.merge(seller, 1, Integer::sum);
        }

        Map<RiskSignal, Integer> firing = new EnumMap<>(RiskSignal.class);
        Map<RiskSignal, Integer> deciding = new EnumMap<>(RiskSignal.class);
        List<Outcome> outcomes = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            UUID id = ids.get(i);
            int score = storedScore(id);
            List<String> codes = jdbcTemplate.queryForList(
                    "SELECT DISTINCT r->>'code' FROM listing_risk, jsonb_array_elements(reasons) r WHERE listing_id = ?",
                    String.class, id);
            Outcome outcome = new Outcome(set.get(i).name(), score, codes);
            outcomes.add(outcome);
            codes.forEach(code -> firing.merge(RiskSignal.valueOf(code), 1, Integer::sum));
            if (outcome.flagged()) {
                codes.forEach(code -> deciding.merge(RiskSignal.valueOf(code), 1, Integer::sum));
            }
        }
        for (RiskSignal signal : RiskSignal.values()) {
            System.out.printf("MEASURE %s %s %s: fires on %d, on %d flagged%n", label, signal.label(), signal,
                    firing.getOrDefault(signal, 0), deciding.getOrDefault(signal, 0));
        }
        outcomes.forEach(outcome -> System.out.println("MEASURE " + label + " case: " + outcome));
        System.out.printf("MEASURE %s at 60 or more: %d%n", label,
                outcomes.stream().filter(outcome -> outcome.score() >= 60).count());
        System.out.printf("MEASURE %s held: %d%n", label, held(ids));
        return outcomes;
    }

    /** The account a case is published from, with the contact details it shares. */
    private UUID caseSeller(MeasuredListing listing) {
        boolean pro = listing.kind() == MeasuredListing.SellerKind.PRO
                || listing.kind() == MeasuredListing.SellerKind.UNVERIFIED_PRO;
        String handle = "vendeur" + UUID.randomUUID().toString().substring(0, 8);
        String email = listing.contact() == MeasuredListing.Contact.EMAIL_OF_SUSPENDED_ACCOUNT
                // The suspended account's address, written another way: the same mailbox for Gmail.
                ? handle.substring(0, 4) + "." + handle.substring(4) + "+auto@gmail.com"
                : uniqueEmail("case");
        AppUser user = createUser(email, pro ? UserRole.PROFESSIONNEL : UserRole.PARTICULIER, UserStatus.ACTIVE);
        UUID id = user.getId();
        jdbcTemplate.update("UPDATE app_user SET active_listing_limit = 0 WHERE id = ?", id);
        if (listing.kind() != MeasuredListing.SellerKind.NEW_PRIVATE) {
            jdbcTemplate.update("UPDATE app_user SET created_at = now() - interval '1 year' WHERE id = ?", id);
        }
        if (pro) {
            boolean verified = listing.kind() == MeasuredListing.SellerKind.PRO;
            jdbcTemplate.update("""
                    INSERT INTO pro_profile (user_id, company_name, registration_number, verification_status,
                                             verification_decided_at)
                    VALUES (?, ?, '12345678900011', ?, ?)""",
                    id, "Garage " + handle, verified ? "APPROVED" : "PENDING",
                    verified ? java.sql.Timestamp.from(java.time.Instant.now()) : null);
        }
        String phone = "+3361" + String.format("%07d", Math.abs(handle.hashCode()) % 10_000_000);
        jdbcTemplate.update("UPDATE app_user SET phone_e164 = ? WHERE id = ?", phone, id);
        switch (listing.contact()) {
            case OWN -> {
            }
            case PHONE_OF_ACTIVE_ACCOUNT -> other(uniqueEmail("proche"), UserStatus.ACTIVE, phone);
            case PHONE_OF_SUSPENDED_ACCOUNT -> other(uniqueEmail("suspendu"), UserStatus.SUSPENDED, phone);
            case EMAIL_OF_SUSPENDED_ACCOUNT -> other(handle + "@gmail.com", UserStatus.SUSPENDED, null);
        }
        return id;
    }

    /** Another account, a year old, with the given status and phone; fingerprinted, as the backfill would. */
    private UUID other(String email, UserStatus status, String phone) {
        UUID id = createUser(email, UserRole.PARTICULIER, status).getId();
        jdbcTemplate.update("UPDATE app_user SET created_at = now() - interval '1 year', phone_e164 = ? WHERE id = ?",
                phone, id);
        contacts.refresh(id);
        return id;
    }

    /** Listings among these that publication held. */
    private long held(List<UUID> ids) {
        return ids.stream().filter(id -> "PENDING_REVIEW".equals(jdbcTemplate.queryForObject(
                "SELECT status FROM listing WHERE id = ?", String.class, id))).count();
    }

    private final Map<String, Long> sellerPhotos = new java.util.HashMap<>();
    private long photoSeed = 1_000;

    /**
     * The fingerprint of a case's photo, as the upload would compute it. A copied photo is a real
     * copy of another seller's earlier one, a little cropped, resized and re-encoded; that earlier
     * photo is recorded first, on another account's listing, a month ago.
     */
    private long photoOf(MeasuredListing listing) {
        return switch (listing.photo()) {
            case OWN -> PerceptualHash.of(SyntheticPhotos.photo(photoSeed++));
            case REUSED_BY_SELLER -> sellerPhotos.computeIfAbsent(listing.seller(),
                    key -> PerceptualHash.of(SyntheticPhotos.photo(photoSeed++)));
            case COPIED_FROM_OTHER_SELLER, PREVIOUS_OWNERS -> {
                java.awt.image.BufferedImage original = SyntheticPhotos.photo(photoSeed++);
                UUID owner = other(uniqueEmail("original"), UserStatus.ACTIVE, null);
                photos.record(UUID.randomUUID(), UUID.randomUUID(), owner, PerceptualHash.of(original),
                        java.time.Instant.now().minus(java.time.Duration.ofDays(30)));
                yield PerceptualHash.of(SyntheticPhotos.decode(SyntheticPhotos.jpeg(
                        SyntheticPhotos.copy(original, 2, 0.5), 0.7f)));
            }
        };
    }

    /**
     * The demo set as it is deployed: every listing of a model shows that model's photos, so demo
     * listings share pictures with one another, and the ledger names them all. Its sellers'
     * contacts are fingerprinted, as the backfill would.
     */
    private void modelDemoPhotosAndContacts(List<DemoSetForMeasurement.Seeded> demo) {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS demo_seed_ledger (
                    entity_type VARCHAR(20) NOT NULL,
                    entity_id   UUID        NOT NULL,
                    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
                    PRIMARY KEY (entity_type, entity_id))""");
        Map<UUID, java.awt.image.BufferedImage> modelPhotos = new java.util.HashMap<>();
        java.util.Set<UUID> sellers = new java.util.HashSet<>();
        java.time.Instant at = java.time.Instant.now().minus(java.time.Duration.ofDays(20));
        int n = 0;
        for (DemoSetForMeasurement.Seeded listing : demo) {
            Map<String, Object> row = jdbcTemplate.queryForMap("""
                    SELECT l.seller_id, l.model_id, i.id AS image_id FROM listing l
                      LEFT JOIN listing_image i ON i.listing_id = l.id
                     WHERE l.id = ? ORDER BY i.position NULLS LAST LIMIT 1""", listing.listingId());
            UUID seller = (UUID) row.get("seller_id");
            sellers.add(seller);
            jdbcTemplate.update("INSERT INTO demo_seed_ledger (entity_type, entity_id) VALUES ('LISTING', ?) "
                    + "ON CONFLICT DO NOTHING", listing.listingId());
            UUID model = row.get("model_id") == null ? listing.listingId() : (UUID) row.get("model_id");
            java.awt.image.BufferedImage picture = modelPhotos.computeIfAbsent(model,
                    key -> SyntheticPhotos.photo(key.getLeastSignificantBits()));
            UUID image = row.get("image_id") == null ? UUID.randomUUID() : (UUID) row.get("image_id");
            photos.record(image, listing.listingId(), seller, PerceptualHash.of(picture), at.plusSeconds(n++));
        }
        sellers.forEach(contacts::refresh);
    }

    /** Publishes a case: {@link #publishScam}, with the case's damage declaration. */
    private UUID publishCase(UUID seller, DemoSetForMeasurement.Seeded base, MeasuredListing listing, long phash) {
        Map<String, Object> fields = objectMapper.convertValue(base.request(), Map.class);
        if (listing.damage() != null) {
            fields.put("damage", Map.of("damaged", true, "types", List.of("MECHANICAL"),
                    "running", listing.damage().running(), "description", listing.damage().description()));
        }
        DemoSetForMeasurement.Seeded withDamage = new DemoSetForMeasurement.Seeded(base.listingId(), base.part(),
                base.title(), objectMapper.convertValue(fields, CreateListingRequest.class));
        return publishScam(seller, withDamage, new Scam(listing.name(), listing.priceRatio(), listing.description(),
                listing.seller(), listing.mileageKm()), phash);
    }

    /** What a scam set came to. */
    record Recall(int caught, int size, List<String> missed) {

        double percent() {
            return 100.0 * caught / size;
        }
    }

    /** Publishes the set as scammers would, and reads the stored scores once all are published. */
    private Recall measureScams(String label, List<Scam> set, List<DemoSetForMeasurement.Seeded> demo) {
        List<DemoSetForMeasurement.Seeded> bases = demo.stream()
                .filter(listing -> listing.part().equals("market"))
                .filter(listing -> market.indicators(List.of(listing.listingId())).containsKey(listing.listingId()))
                .toList();
        assertThat(bases).hasSizeGreaterThanOrEqualTo(set.size());

        UUID admin = createUser(uniqueEmail("measure-admin"), UserRole.ADMIN, UserStatus.ACTIVE).getId();
        Map<String, UUID> sellers = new LinkedHashMap<>();
        List<UUID> scams = new ArrayList<>();
        List<String> missedAtPublication = new ArrayList<>();
        for (int i = 0; i < set.size(); i++) {
            Scam scam = set.get(i);
            DemoSetForMeasurement.Seeded base = bases.get(i * (bases.size() / set.size()));
            UUID seller = sellers.computeIfAbsent(scam.seller(), key -> scammer(key, admin, base));
            UUID id = publishScam(seller, base, scam);
            scams.add(id);
            if (storedScore(id) < ListingRiskScorer.FLAG_AT) {
                missedAtPublication.add(scam.name());
            }
        }

        // Read again once all are published, as the queue shows them: the first listings of a
        // burst were scored again when a later one revealed it.
        Map<RiskSignal, Integer> scamFiring = new EnumMap<>(RiskSignal.class);
        Map<RiskSignal, Integer> scamDeciding = new EnumMap<>(RiskSignal.class);
        List<String> missed = new ArrayList<>();
        int caught = 0;
        for (int i = 0; i < scams.size(); i++) {
            UUID id = scams.get(i);
            int score = storedScore(id);
            List<String> codes = jdbcTemplate.queryForList(
                    "SELECT DISTINCT r->>'code' FROM listing_risk, jsonb_array_elements(reasons) r WHERE listing_id = ?",
                    String.class, id);
            codes.forEach(code -> scamFiring.merge(RiskSignal.valueOf(code), 1, Integer::sum));
            if (score >= ListingRiskScorer.FLAG_AT) {
                caught++;
                codes.forEach(code -> scamDeciding.merge(RiskSignal.valueOf(code), 1, Integer::sum));
            } else {
                missed.add(set.get(i).name() + " (" + score + ": " + codes + ")");
            }
        }

        Recall recall = new Recall(caught, set.size(), missed);
        System.out.printf("MEASURE %s: %d, caught %d (%.1f %%); at their own publication %d%n",
                label, set.size(), caught, recall.percent(), set.size() - missedAtPublication.size());
        for (RiskSignal signal : RiskSignal.values()) {
            System.out.printf("MEASURE %s %s %s: fires on %d, on %d caught%n", label, signal.label(), signal,
                    scamFiring.getOrDefault(signal, 0), scamDeciding.getOrDefault(signal, 0));
        }
        missed.forEach(line -> System.out.println("MEASURE " + label + " missed: " + line));
        long sixty = scams.stream().filter(id -> storedScore(id) >= 60).count();
        System.out.printf("MEASURE %s at 60 or more (for the later hold): %d%n", label, sixty);
        System.out.printf("MEASURE %s held: %d%n", label, held(scams));
        return recall;
    }

    private int storedScore(UUID id) {
        return jdbcTemplate.queryForObject("SELECT score FROM listing_risk WHERE listing_id = ?", Integer.class, id);
    }

    /** A new private account; « known » also lost a listing to a fraud decision a month ago. */
    private UUID scammer(String key, UUID admin, DemoSetForMeasurement.Seeded base) {
        AppUser user = createUser(uniqueEmail("scam-" + key), UserRole.PARTICULIER, UserStatus.ACTIVE);
        jdbcTemplate.update("UPDATE app_user SET active_listing_limit = 0 WHERE id = ?", user.getId());
        if (key.equals("known")) {
            jdbcTemplate.update("UPDATE app_user SET created_at = now() - interval '60 days' WHERE id = ?", user.getId());
            UUID earlier = publishScam(user.getId(), base, new Scam("earlier", null, "Bon état.", key));
            moderation.reject(admin, earlier, ModerationReason.SUSPECTED_FRAUD, null, null);
            jdbcTemplate.update("""
                    UPDATE listing SET published_at = now() - interval '30 days' WHERE id = ?""", earlier);
        }
        return user.getId();
    }

    private UUID publishScam(UUID seller, DemoSetForMeasurement.Seeded base, Scam scam) {
        return publishScam(seller, base, scam, null);
    }

    /** Publishes a listing; with {@code phash}, its photo carries that fingerprint, recorded at upload. */
    private UUID publishScam(UUID seller, DemoSetForMeasurement.Seeded base, Scam scam, Long phash) {
        Map<String, Object> fields = objectMapper.convertValue(base.request(), Map.class);
        fields.put("description", scam.description());
        if (scam.mileageKm() != null) {
            fields.put("mileageKm", scam.mileageKm());
        }
        CreateListingRequest request = objectMapper.convertValue(fields, CreateListingRequest.class);
        UUID id = listings.create(seller, request).id();
        if (scam.priceRatio() != null) {
            // Priced against the market of its own car; a scam whose figures leave it without
            // comparables (a mileage in another band) is priced against its base car's market,
            // as a scammer would price it, and S1 has nothing to say about it.
            PriceIndicator indicator = market.indicators(List.of(id)).get(id);
            if (indicator == null) {
                indicator = market.indicators(List.of(base.listingId())).get(base.listingId());
            }
            assertThat(indicator).as("a market for %s", scam.name()).isNotNull();
            jdbcTemplate.update("UPDATE listing SET price_amount = ? WHERE id = ?",
                    Math.round(indicator.medianPriceAmount() * scam.priceRatio()), id);
        }
        attachReadyPhoto(id.toString());
        if (phash != null) {
            UUID image = jdbcTemplate.queryForObject("SELECT id FROM listing_image WHERE listing_id = ?", UUID.class, id);
            photos.record(image, id, seller, phash, java.time.Instant.now());
        }
        listings.publish(seller, true, id);
        return id;
    }
}
