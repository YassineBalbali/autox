package com.autox.demo;

import com.autox.catalog.BodyType;
import com.autox.catalog.FuelType;
import com.autox.catalog.Gearbox;
import com.autox.listing.ExteriorColor;
import com.autox.listing.DamageType;
import com.autox.listing.LeasingType;
import com.autox.listing.VehicleCondition;
import com.autox.user.UserRole;
import java.util.List;
import java.util.Map;

/**
 * What the demo seed contains. Data only — nothing here touches a database.
 *
 * <p>Invented, so the site has something to show. A hundred and fifty-two listings: sixteen
 * written by hand, the rest generated from model templates with a fixed seed. Enough for
 * seven pages of results, and enough of the eight most common models that their listings
 * have the comparables the price indicator needs. Chosen to exercise every filter: seven
 * fuels, both gearboxes, six body shapes, new and used, ten sellers in fifteen towns,
 * and posting dates spread over three months so the four sort orders give four different
 * lists.
 *
 * <p><b>Plausible to someone who knows cars.</b> Every version is one that was sold in
 * France, in the years it was sold, with the power its name states; prices follow the new
 * price, the age and the mileage. The site is judged on details like these.
 *
 * <p>The makes and models are a stand-in for the real vehicle catalogue, which is a
 * dataset this project does not have yet. Ten makes with listings make the make and model
 * filters work, and eight more without any ({@link #CATALOGUE_ONLY}) give a seller the
 * other common makes to choose from; it is not a catalogue and must not be mistaken for
 * the start of one.
 */
final class DemoCatalogue {

    /** Every demo account's address ends with this. {@code .invalid} can never resolve. */
    static final String EMAIL_DOMAIN = "@demo.autox.invalid";

    private DemoCatalogue() {
    }

    record Seller(String key, UserRole role, String displayName, String companyName, String registrationNumber) {
        String email() {
            return key + EMAIL_DOMAIN;
        }
    }

    record Make(String slug, String name, boolean popular, List<Model> models) {
    }

    record Model(String slug, String name) {
    }

    record Vehicle(
            String sellerKey,
            String makeSlug,
            String modelSlug,
            String version,
            String title,
            long priceEuros,
            int year,
            int month,
            int mileageKm,
            FuelType fuel,
            Gearbox gearbox,
            BodyType body,
            int powerHp,
            VehicleCondition condition,
            ExteriorColor colour,
            String city,
            String postalCode,
            int publishedDaysAgo) {

        /** The same car in another town. */
        Vehicle in(String town) {
            return new Vehicle(sellerKey, makeSlug, modelSlug, version, title, priceEuros, year, month, mileageKm,
                    fuel, gearbox, body, powerHp, condition, colour, town, postalCode, publishedDaysAgo);
        }

        /** The same car in another colour. */
        Vehicle coloured(ExteriorColor other) {
            return new Vehicle(sellerKey, makeSlug, modelSlug, version, title, priceEuros, year, month, mileageKm,
                    fuel, gearbox, body, powerHp, condition, other, city, postalCode, publishedDaysAgo);
        }

        /** The same car under another title. */
        Vehicle titled(String other) {
            return new Vehicle(sellerKey, makeSlug, modelSlug, version, other, priceEuros, year, month, mileageKm,
                    fuel, gearbox, body, powerHp, condition, colour, city, postalCode, publishedDaysAgo);
        }
    }

    static final List<Seller> SELLERS = List.of(
            new Seller("garage-bellevue", UserRole.PROFESSIONNEL, "Garage Bellevue",
                    "Garage Bellevue SARL", "00000000000018"),
            new Seller("camille", UserRole.PARTICULIER, "Camille R.", null, null),
            new Seller("thomas", UserRole.PARTICULIER, "Thomas L.", null, null),
            new Seller("auto-atlantique", UserRole.PROFESSIONNEL, "Auto Atlantique",
                    "Auto Atlantique SAS", "00000000000026"),
            new Seller("sud-automobiles", UserRole.PROFESSIONNEL, "Sud Automobiles",
                    "Sud Automobiles SARL", "00000000000034"),
            new Seller("nord-vo", UserRole.PROFESSIONNEL, "Nord VO",
                    "Nord Véhicules d’Occasion SAS", "00000000000042"),
            new Seller("ines", UserRole.PARTICULIER, "Inès M.", null, null),
            new Seller("julien", UserRole.PARTICULIER, "Julien P.", null, null),
            new Seller("sarah", UserRole.PARTICULIER, "Sarah B.", null, null),
            new Seller("karim", UserRole.PARTICULIER, "Karim D.", null, null));

    /**
     * What the demo dealers' pages say about them: a description and opening hours. Invented, like
     * the dealers. No logo: a page without one shows the name's initials, and a drawn logo would be
     * a brand nobody owns.
     */
    record DealerPageText(String description, String openingHours) {
    }

    static final java.util.Map<String, DealerPageText> DEALER_PAGES = java.util.Map.of(
            "garage-bellevue", new DealerPageText("""
                    Garage indépendant à Lyon depuis plus de vingt ans. Nous vendons des citadines et des \
                    compactes d’occasion, révisées dans notre atelier avant la vente, avec le carnet \
                    d’entretien à jour.

                    Essai sur rendez-vous, reprise de votre véhicule possible.""",
                    """
                    Lundi au vendredi : 8 h 30 – 12 h, 14 h – 19 h
                    Samedi : 9 h – 12 h"""),
            "auto-atlantique", new DealerPageText("""
                    Deux sites en Gironde, à Bordeaux et à Mérignac. Véhicules récents et offres de \
                    location avec option d’achat, berlines, SUV et utilitaires.

                    Chaque véhicule est contrôlé et garanti 12 mois. Financement sur place.""",
                    """
                    Lundi au samedi : 9 h – 19 h
                    Dimanche : fermé"""),
            "sud-automobiles", new DealerPageText("""
                    Spécialiste du véhicule d’occasion à Marseille et Aix-en-Provence : hybrides, \
                    électriques et diesels récents, à prix affichés.

                    Livraison possible dans toute la région.""",
                    """
                    Lundi au vendredi : 9 h – 12 h 30, 14 h – 19 h
                    Samedi : 9 h – 18 h"""),
            "nord-vo", new DealerPageText("""
                    Véhicules d’occasion dans la métropole lilloise, à Lille et à Roubaix. Du premier \
                    prix au véhicule premium, avec historique et contrôle technique de moins de six mois.""",
                    """
                    Mardi au samedi : 9 h – 12 h, 13 h 30 – 19 h
                    Lundi : sur rendez-vous"""));

    /** The sellers a generated listing may belong to who are private individuals. */
    private static final java.util.Set<String> PRIVATE_SELLERS = java.util.Set.of("ines", "julien", "sarah", "karim");

    /**
     * How many listings a generated private seller is given. Below the API's limit of
     * active listings per private account: the seed respects the rule rather than
     * tripping over it at publish.
     */
    private static final int PRIVATE_SELLER_LISTINGS = 3;

    /**
     * Where each generated listing is sold from. A dealer sells from one or two places;
     * the private sellers are elsewhere, which is what makes the location filter worth
     * trying.
     */
    private record Base(String sellerKey, String city, String postalCode) {
    }

    private static final List<Base> BASES = List.of(
            new Base("auto-atlantique", "Bordeaux", "33000"),
            new Base("sud-automobiles", "Marseille", "13008"),
            new Base("nord-vo", "Lille", "59000"),
            new Base("auto-atlantique", "Mérignac", "33700"),
            new Base("sud-automobiles", "Aix-en-Provence", "13100"),
            new Base("nord-vo", "Roubaix", "59100"),
            new Base("garage-bellevue", "Lyon", "69003"),
            new Base("ines", "Toulouse", "31000"),
            new Base("julien", "Rennes", "35000"),
            new Base("sarah", "Montpellier", "34000"),
            new Base("karim", "Grenoble", "38000"));

    /** How many of {@link #BASES}, from the start, are dealers. */
    private static final int DEALER_BASES = 7;

    /**
     * One engine, gearbox and trim a model was sold with in France, and when.
     *
     * <p>{@code firstYear} to {@code lastYear} are the years this exact version was on sale; a
     * generated listing is never registered outside them. The power is the one the version's
     * name states ("TCe 90" is 90 ch), and the new price is roughly what it listed for — the
     * starting point of its depreciation. {@code share} is how many of the model's listings
     * it gets for each one another version of {@code share} 1 gets.
     */
    record Variant(String version, FuelType fuel, Gearbox gearbox, int powerHp,
                   int newPriceEuros, int firstYear, int lastYear, int share) {
    }

    /**
     * A model and the versions to pick from. {@code weight} is how many listings it is
     * given: the volume models get about ten each, so that most of their listings have the
     * five comparables the price indicator needs, and the rest a few, which shows the
     * indicator staying silent when there is too little to compare with.
     */
    record Template(String makeSlug, String modelSlug, String name, BodyType body,
                    int weight, List<Variant> variants) {
    }

    private static Variant v(String version, FuelType fuel, Gearbox gearbox, int powerHp,
                             int newPriceEuros, int firstYear, int lastYear) {
        return v(1, version, fuel, gearbox, powerHp, newPriceEuros, firstYear, lastYear);
    }

    private static Variant v(int share, String version, FuelType fuel, Gearbox gearbox, int powerHp,
                             int newPriceEuros, int firstYear, int lastYear) {
        return new Variant(version, fuel, gearbox, powerHp, newPriceEuros, firstYear, lastYear, share);
    }

    private static final Gearbox MANUAL = Gearbox.MANUAL;
    private static final Gearbox AUTO = Gearbox.AUTOMATIC;

    static final List<Template> TEMPLATES = List.of(
            // ---- the volume models: about ten listings each, hand-written ones included,
            // most of them one version — the one that sells — so that version has the
            // comparables the price indicator needs, which are counted per version
            new Template("renault", "clio", "Renault Clio", BodyType.HATCHBACK, 9, List.of(
                    v(3, "TCe 90 Evolution", FuelType.PETROL, MANUAL, 90, 19_500, 2022, 2025),
                    v(1, "E-Tech 145 Techno", FuelType.HYBRID_PETROL, AUTO, 145, 25_500, 2022, 2025))),
            new Template("peugeot", "208", "Peugeot 208", BodyType.HATCHBACK, 10, List.of(
                    v(4, "PureTech 100 Allure", FuelType.PETROL, MANUAL, 100, 22_500, 2020, 2025),
                    v(1, "e-208 136 GT", FuelType.ELECTRIC, AUTO, 136, 39_000, 2020, 2022))),
            new Template("peugeot", "308", "Peugeot 308", BodyType.HATCHBACK, 10, List.of(
                    v("PureTech 130 EAT8 Allure", FuelType.PETROL, AUTO, 130, 33_500, 2022, 2025))),
            new Template("peugeot", "3008", "Peugeot 3008", BodyType.SUV, 10, List.of(
                    v("BlueHDi 130 EAT8 Allure", FuelType.DIESEL, AUTO, 130, 38_500, 2020, 2023))),
            new Template("volkswagen", "golf", "Volkswagen Golf", BodyType.HATCHBACK, 10, List.of(
                    v("1.5 TSI 130 Life", FuelType.PETROL, MANUAL, 130, 30_500, 2020, 2024))),
            new Template("renault", "captur", "Renault Captur", BodyType.SUV, 10, List.of(
                    v(4, "TCe 90 Evolution", FuelType.PETROL, MANUAL, 90, 24_500, 2022, 2025),
                    v(1, "E-Tech 145 Techno", FuelType.HYBRID_PETROL, AUTO, 145, 30_000, 2022, 2025))),
            new Template("tesla", "model-3", "Tesla Model 3", BodyType.SEDAN, 9, List.of(
                    v(3, "Propulsion", FuelType.ELECTRIC, AUTO, 283, 44_000, 2021, 2025),
                    v(1, "Grande Autonomie AWD", FuelType.ELECTRIC, AUTO, 440, 52_000, 2021, 2023))),
            new Template("dacia", "sandero", "Dacia Sandero", BodyType.HATCHBACK, 10, List.of(
                    v(3, "Stepway ECO-G 100 Expression", FuelType.LPG, MANUAL, 100, 17_500, 2021, 2025),
                    v(1, "TCe 90 Expression", FuelType.PETROL, MANUAL, 90, 15_500, 2021, 2025))),
            // ---- the rest: a few each
            new Template("volkswagen", "tiguan", "Volkswagen Tiguan", BodyType.SUV, 4, List.of(
                    v("2.0 TDI 150 DSG7 Elegance", FuelType.DIESEL, AUTO, 150, 46_000, 2021, 2023),
                    v("1.5 TSI 150 Life", FuelType.PETROL, MANUAL, 150, 37_500, 2021, 2023))),
            new Template("citroen", "c5-aircross", "Citroën C5 Aircross", BodyType.SUV, 4, List.of(
                    v("BlueHDi 130 EAT8 Shine", FuelType.DIESEL, AUTO, 130, 37_000, 2019, 2025),
                    v("Hybrid 225 e-EAT8 Shine", FuelType.PLUGIN_HYBRID, AUTO, 225, 45_000, 2020, 2024))),
            new Template("tesla", "model-y", "Tesla Model Y", BodyType.SUV, 3, List.of(
                    v("Grande Autonomie AWD", FuelType.ELECTRIC, AUTO, 514, 52_000, 2021, 2025),
                    v("Propulsion", FuelType.ELECTRIC, AUTO, 299, 46_000, 2022, 2025))),
            new Template("toyota", "yaris", "Toyota Yaris", BodyType.HATCHBACK, 3, List.of(
                    v("116h Design", FuelType.HYBRID_PETROL, AUTO, 116, 23_500, 2020, 2023))),
            new Template("volkswagen", "polo", "Volkswagen Polo", BodyType.HATCHBACK, 2, List.of(
                    v("1.0 TSI 95 Life", FuelType.PETROL, MANUAL, 95, 21_500, 2021, 2025),
                    v("1.0 TSI 110 DSG7 Style", FuelType.PETROL, AUTO, 110, 26_000, 2021, 2025))),
            new Template("bmw", "x1", "BMW X1", BodyType.SUV, 2, List.of(
                    v("sDrive18i 136 xLine", FuelType.PETROL, AUTO, 136, 45_500, 2023, 2025),
                    v("sDrive18d 150 M Sport", FuelType.DIESEL, AUTO, 150, 50_000, 2023, 2025))),
            new Template("bmw", "serie-3", "BMW Série 3", BodyType.SEDAN, 2, List.of(
                    v("318d 150 Business Design", FuelType.DIESEL, AUTO, 150, 43_000, 2019, 2024),
                    v("330e 292 M Sport", FuelType.PLUGIN_HYBRID, AUTO, 292, 56_000, 2020, 2025))),
            new Template("mercedes-benz", "classe-a", "Mercedes Classe A", BodyType.HATCHBACK, 2, List.of(
                    v("A 180 d 116 Progressive Line", FuelType.DIESEL, AUTO, 116, 36_000, 2019, 2024),
                    v("A 250 e 218 AMG Line", FuelType.PLUGIN_HYBRID, AUTO, 218, 47_000, 2020, 2025))),
            new Template("renault", "megane", "Renault Mégane", BodyType.HATCHBACK, 1, List.of(
                    v("TCe 140 Techno", FuelType.PETROL, MANUAL, 140, 30_000, 2022, 2023),
                    v("Estate Blue dCi 115 EDC Intens", FuelType.DIESEL, AUTO, 115, 31_000, 2019, 2021))),
            new Template("citroen", "c3", "Citroën C3", BodyType.HATCHBACK, 1, List.of(
                    v("PureTech 83 Feel", FuelType.PETROL, MANUAL, 83, 16_500, 2017, 2023),
                    v("BlueHDi 100 Shine", FuelType.DIESEL, MANUAL, 100, 20_500, 2017, 2023))),
            new Template("dacia", "duster", "Dacia Duster", BodyType.SUV, 2, List.of(
                    v("Blue dCi 115 4x4 Prestige", FuelType.DIESEL, MANUAL, 115, 25_000, 2018, 2023),
                    v("ECO-G 100 Expression", FuelType.LPG, MANUAL, 100, 19_500, 2022, 2025))),
            new Template("toyota", "corolla", "Toyota Corolla", BodyType.ESTATE, 1, List.of(
                    v("Touring Sports 122h Dynamic", FuelType.HYBRID_PETROL, AUTO, 122, 31_000, 2019, 2022),
                    v("Touring Sports 196h GR Sport", FuelType.HYBRID_PETROL, AUTO, 196, 39_000, 2023, 2025))),
            new Template("fiat", "500", "Fiat 500", BodyType.HATCHBACK, 1, List.of(
                    v("1.2 69 Lounge", FuelType.PETROL, MANUAL, 69, 15_500, 2015, 2019),
                    v("e 118 Icône", FuelType.ELECTRIC, AUTO, 118, 33_000, 2021, 2025))),
            // ---- monospaces and vans, so that no body type on the home page is empty. Last
            // in the list, after the models above; one of each kind has enough listings of
            // one version for the price indicator. The passenger Berlingo is the monospace;
            // the van-only Partner and Jumpy are sold as "fourgon".
            new Template("citroen", "berlingo", "Citroën Berlingo", BodyType.MPV, 10, List.of(
                    v(4, "BlueHDi 100 Feel", FuelType.DIESEL, MANUAL, 100, 25_500, 2019, 2022),
                    v(1, "PureTech 110 Shine", FuelType.PETROL, MANUAL, 110, 26_500, 2019, 2022))),
            new Template("renault", "scenic", "Renault Scénic", BodyType.MPV, 4, List.of(
                    v("Blue dCi 120 Intens", FuelType.DIESEL, MANUAL, 120, 31_500, 2018, 2022),
                    v("TCe 140 EDC Business", FuelType.PETROL, AUTO, 140, 31_000, 2019, 2022))),
            new Template("renault", "kangoo", "Renault Kangoo", BodyType.VAN, 10, List.of(
                    v(4, "Van Blue dCi 95 Grand Confort", FuelType.DIESEL, MANUAL, 95, 27_000, 2021, 2025),
                    v(1, "Van Blue dCi 95 Extra", FuelType.DIESEL, MANUAL, 95, 29_500, 2021, 2025))),
            new Template("citroen", "jumpy", "Citroën Jumpy", BodyType.VAN, 3, List.of(
                    v("Fourgon M BlueHDi 120 Club", FuelType.DIESEL, MANUAL, 120, 34_000, 2019, 2023),
                    v("Fourgon M BlueHDi 145 EAT8 Driver", FuelType.DIESEL, AUTO, 145, 41_000, 2019, 2023))),
            new Template("peugeot", "partner", "Peugeot Partner", BodyType.VAN, 3, List.of(
                    v("Fourgon Standard BlueHDi 100 Premium", FuelType.DIESEL, MANUAL, 100, 25_500, 2019, 2023),
                    v("Fourgon Long BlueHDi 130 EAT8 Asphalt", FuelType.DIESEL, AUTO, 130, 32_500, 2019, 2023))));

    /**
     * The first year each model was sold in France under its name. Every listing, hand-written
     * or generated, is registered in or after it: a 2017 Model Y is the kind of thing anyone
     * who knows cars notices at once.
     */
    static final java.util.Map<String, Integer> LAUNCH_YEARS = java.util.Map.ofEntries(
            java.util.Map.entry("peugeot/208", 2012), java.util.Map.entry("peugeot/308", 2007),
            java.util.Map.entry("peugeot/3008", 2009), java.util.Map.entry("renault/clio", 1990),
            java.util.Map.entry("renault/captur", 2013), java.util.Map.entry("renault/megane", 1995),
            java.util.Map.entry("citroen/c3", 2002), java.util.Map.entry("citroen/c5-aircross", 2019),
            java.util.Map.entry("volkswagen/golf", 1974), java.util.Map.entry("volkswagen/polo", 1975),
            java.util.Map.entry("volkswagen/tiguan", 2007), java.util.Map.entry("bmw/serie-3", 1975),
            java.util.Map.entry("bmw/x1", 2009), java.util.Map.entry("mercedes-benz/classe-a", 1997),
            java.util.Map.entry("tesla/model-3", 2019), java.util.Map.entry("tesla/model-y", 2021),
            java.util.Map.entry("toyota/yaris", 1999), java.util.Map.entry("toyota/corolla", 1966),
            java.util.Map.entry("dacia/sandero", 2008), java.util.Map.entry("dacia/duster", 2010),
            java.util.Map.entry("fiat/500", 2007), java.util.Map.entry("peugeot/5008", 2009),
            java.util.Map.entry("peugeot/partner", 1996), java.util.Map.entry("renault/scenic", 1996),
            java.util.Map.entry("renault/kangoo", 1997), java.util.Map.entry("citroen/berlingo", 1996),
            java.util.Map.entry("citroen/jumpy", 1994));

    private static final String LOW_MILEAGE = " — faible kilométrage";

    private static final List<String> TITLE_NOTES = List.of(
            "", "", " — première main", ", entretien à jour", "", ", garantie 12 mois",
            LOW_MILEAGE, "", ", carnet complet");

    private static final ExteriorColor[] COLOURS = {
        ExteriorColor.GREY, ExteriorColor.WHITE, ExteriorColor.BLACK, ExteriorColor.BLUE,
        ExteriorColor.RED, ExteriorColor.SILVER, ExteriorColor.GREEN, ExteriorColor.BEIGE,
    };

    /**
     * How far a seller's asking price strays from what the car is worth: a few listed
     * keenly, a few hopefully, most near the value. Without the spread every car would be
     * priced at its value and the price indicator would call them all "Prix du marché".
     */
    static final double[] ASKING = {0.84, 0.90, 0.95, 0.98, 1.0, 1.02, 1.05, 1.10, 1.16};

    /** How many listings the full seed has. */
    static final int SIZE = 152;

    /** The date ages are counted back from: October 2026. Fixed, so the set never drifts. */
    static final int REFERENCE_YEAR = 2026;
    private static final int REFERENCE_MONTH = 10;

    /** Kilometres a year an average car in France covers. */
    private static final int KM_PER_YEAR = 13_000;

    /**
     * Every demo listing: the hand-written ones, then generated ones up to {@link #SIZE}.
     *
     * <p>Generated from a fixed seed, so the set is the same on every machine and on every
     * run. The values follow the market rather than chance:
     * <ul>
     *   <li>the year is one the version was sold in, never before the model existed;</li>
     *   <li>mileage follows age, at 10 000 to 17 000 km a year;</li>
     *   <li>the value is the new price less depreciation — a fifth in the first year, then
     *       11 % a year, 15 % for an electric car, whose prices have fallen faster — adjusted
     *       for mileage above or below the average, and the asking price strays from it as
     *       sellers' prices do.</li>
     * </ul>
     */
    static List<Vehicle> vehicles() {
        List<Vehicle> all = new java.util.ArrayList<>(VEHICLES);
        java.util.Map<String, Integer> generatedFor = new java.util.HashMap<>();
        java.util.Map<Template, Integer> taken = new java.util.HashMap<>();

        List<Template> order = interleaved();
        for (int index = 0; all.size() < SIZE && index < order.size(); index++) {
            Template template = order.get(index);
            // Versions in turn, not at random, so every fuel and gearbox a model offers is
            // certain to appear: left to chance, one fuel came out with no listing and its
            // filter was dead.
            int turn = taken.merge(template, 1, Integer::sum) - 1;
            List<Variant> turns = template.variants().stream()
                    .flatMap(variant -> java.util.Collections.nCopies(variant.share(), variant).stream())
                    .toList();
            Variant variant = turns.get(turn % turns.size());
            // A generator per listing, seeded by the model and the listing's place in it, not
            // one for the whole set: then adding a listing to one model leaves every other
            // model's cars as they were, instead of redrawing the lot.
            java.util.Random random = new java.util.Random(java.util.Objects.hash(
                    20_261_020L, template.makeSlug(), template.modelSlug(), turn));

            Base base = BASES.get(index % BASES.size());
            if (PRIVATE_SELLERS.contains(base.sellerKey())
                    && generatedFor.getOrDefault(base.sellerKey(), 0) >= PRIVATE_SELLER_LISTINGS) {
                base = BASES.get(index % DEALER_BASES);
            }
            generatedFor.merge(base.sellerKey(), 1, Integer::sum);

            int lastYear = Math.min(variant.lastYear(), REFERENCE_YEAR - 1);
            // Two draws averaged: the years in the middle of a version's life are the
            // commonest on the used market, as they are here.
            int span = lastYear - variant.firstYear();
            int year = variant.firstYear()
                    + (int) Math.round((random.nextDouble() + random.nextDouble()) / 2 * span);
            int month = 1 + random.nextInt(12);
            double age = ageInYears(year, month);
            int mileage = Math.max(1_500, roundTo((int) (age * (10_000 + random.nextInt(7_000))), 100));
            double asking = ASKING[random.nextInt(ASKING.length)];
            long price = askingPrice(variant.newPriceEuros(), variant.fuel(), age, mileage, asking);
            String note = TITLE_NOTES.get(random.nextInt(TITLE_NOTES.size()));
            if (note.equals(LOW_MILEAGE) && mileage > 0.8 * age * KM_PER_YEAR) {
                // Only where it is true: "faible kilométrage" on an average mileage is the
                // kind of claim a buyer checks, and the demo would be caught out.
                note = "";
            }

            all.add(new Vehicle(
                    base.sellerKey(), template.makeSlug(), template.modelSlug(), variant.version(),
                    template.name() + " " + variant.version() + note,
                    price, year, month, mileage,
                    variant.fuel(), variant.gearbox(), template.body(), variant.powerHp(),
                    VehicleCondition.USED, COLOURS[random.nextInt(COLOURS.length)],
                    base.city(), base.postalCode(), random.nextInt(90)));
        }
        return List.copyOf(all);
    }

    /**
     * The templates repeated by weight and dealt round-robin, so a model's listings are
     * spread through the posting dates and the sellers instead of arriving in a block.
     */
    private static List<Template> interleaved() {
        List<Template> order = new java.util.ArrayList<>();
        int rounds = TEMPLATES.stream().mapToInt(Template::weight).max().orElse(0);
        for (int round = 0; round < rounds; round++) {
            for (Template template : TEMPLATES) {
                if (round < template.weight()) {
                    order.add(template);
                }
            }
        }
        return order;
    }

    /** Years from first registration to the reference date. */
    static double ageInYears(int year, int month) {
        return (REFERENCE_YEAR + (REFERENCE_MONTH - 1) / 12.0) - (year + (month - 1) / 12.0);
    }

    /**
     * What a seller would ask: the value after depreciation and mileage, times how keen
     * they are, ending in 90 as dealers' prices do.
     */
    static long askingPrice(int newPriceEuros, FuelType fuel, double age, int mileageKm, double asking) {
        double yearly = fuel == FuelType.ELECTRIC ? 0.85 : 0.89;
        double retained = age <= 1 ? 1 - 0.20 * age : 0.80 * Math.pow(yearly, age - 1);
        // 1.5 % per 10 000 km off the average for the age, within reason either way.
        double extraKm = mileageKm - age * KM_PER_YEAR;
        double forMileage = Math.max(0.80, Math.min(1.08, 1 - 0.015 * extraKm / 10_000));
        double value = newPriceEuros * retained * forMileage * asking;
        return Math.max(3_490, roundTo((int) value, 100) - 10);
    }

    private static int roundTo(int value, int step) {
        return Math.max(step, Math.round(value / (float) step) * step);
    }

    /**
     * Makes in the catalogue with no demo listing: the rest of the obvious volume makes on the
     * French used market (Audi sells about as many used cars as BMW), so that a seller can
     * choose them, and their models, from the list rather than typing them. The catalogue and
     * the listings are separate concerns; these exist for the first and stay out of the second.
     *
     * <p>Which of the eight rest on published figures and which on general knowledge of the
     * market, unverified: {@code docs/reference-decisions.md}, section 3. A start with the
     * demo profile inserts any of these a seeded database lacks ({@code DemoData#topUpCatalogue}).
     */
    static final List<Make> CATALOGUE_ONLY = List.of(
            new Make("audi", "Audi", false, List.of(
                    new Model("a1", "A1"), new Model("a3", "A3"), new Model("a4", "A4"),
                    new Model("a5", "A5"), new Model("a6", "A6"), new Model("q2", "Q2"),
                    new Model("q3", "Q3"), new Model("q5", "Q5"))),
            new Make("ford", "Ford", false, List.of(
                    new Model("fiesta", "Fiesta"), new Model("focus", "Focus"), new Model("puma", "Puma"),
                    new Model("kuga", "Kuga"), new Model("transit-custom", "Transit Custom"))),
            new Make("opel", "Opel", false, List.of(
                    new Model("corsa", "Corsa"), new Model("astra", "Astra"), new Model("mokka", "Mokka"),
                    new Model("crossland", "Crossland"), new Model("grandland", "Grandland"))),
            new Make("nissan", "Nissan", false, List.of(
                    new Model("micra", "Micra"), new Model("juke", "Juke"), new Model("qashqai", "Qashqai"),
                    new Model("x-trail", "X-Trail"), new Model("leaf", "Leaf"))),
            new Make("kia", "Kia", false, List.of(
                    new Model("picanto", "Picanto"), new Model("rio", "Rio"), new Model("ceed", "Ceed"),
                    new Model("niro", "Niro"), new Model("sportage", "Sportage"))),
            new Make("hyundai", "Hyundai", false, List.of(
                    new Model("i10", "i10"), new Model("i20", "i20"), new Model("i30", "i30"),
                    new Model("kona", "Kona"), new Model("tucson", "Tucson"))),
            new Make("skoda", "Škoda", false, List.of(
                    new Model("fabia", "Fabia"), new Model("octavia", "Octavia"), new Model("kamiq", "Kamiq"),
                    new Model("karoq", "Karoq"), new Model("kodiaq", "Kodiaq"))),
            new Make("seat", "Seat", false, List.of(
                    new Model("ibiza", "Ibiza"), new Model("leon", "Leon"), new Model("arona", "Arona"),
                    new Model("ateca", "Ateca"))));

    /** The makes the demo listings are of; each has at least one. */
    static final List<Make> LISTED_MAKES = List.of(
            new Make("peugeot", "Peugeot", true, List.of(
                    new Model("208", "208"), new Model("308", "308"), new Model("3008", "3008"),
                    new Model("5008", "5008"), new Model("partner", "Partner"))),
            new Make("renault", "Renault", true, List.of(
                    new Model("clio", "Clio"), new Model("captur", "Captur"), new Model("megane", "Mégane"),
                    new Model("scenic", "Scénic"), new Model("kangoo", "Kangoo"))),
            new Make("citroen", "Citroën", true, List.of(
                    new Model("c3", "C3"), new Model("c5-aircross", "C5 Aircross"),
                    new Model("berlingo", "Berlingo"), new Model("jumpy", "Jumpy"))),
            new Make("volkswagen", "Volkswagen", true, List.of(
                    new Model("golf", "Golf"), new Model("polo", "Polo"), new Model("tiguan", "Tiguan"))),
            new Make("bmw", "BMW", false, List.of(
                    new Model("serie-3", "Série 3"), new Model("x1", "X1"))),
            new Make("mercedes-benz", "Mercedes-Benz", false, List.of(
                    new Model("classe-a", "Classe A"))),
            new Make("tesla", "Tesla", false, List.of(
                    new Model("model-3", "Model 3"), new Model("model-y", "Model Y"))),
            new Make("toyota", "Toyota", false, List.of(
                    new Model("yaris", "Yaris"), new Model("corolla", "Corolla"))),
            new Make("dacia", "Dacia", false, List.of(
                    new Model("sandero", "Sandero"), new Model("duster", "Duster"))),
            new Make("fiat", "Fiat", false, List.of(
                    new Model("500", "500"))));

    /**
     * Every make the seed creates: those its listings use, then {@link #CATALOGUE_ONLY}.
     * After both, so that neither is still null when it is built.
     */
    static final List<Make> MAKES = java.util.stream.Stream.concat(
            LISTED_MAKES.stream(), CATALOGUE_ONLY.stream()).toList();

    /** A demo listing of a damaged vehicle: the car, and what its seller declares about it. */
    record DamagedVehicle(Vehicle vehicle, java.util.Set<DamageType> types, boolean running, String description) {
    }

    /**
     * On top of {@link #SIZE}, and added to a database that is already seeded. The titles are how
     * a later start knows which of them it has, so they stay unique.
     */
    static final List<DamagedVehicle> DAMAGED = List.of(
            new DamagedVehicle(new Vehicle("garage-bellevue", "peugeot", "308", "1.5 BlueHDi 130 Allure",
                    "Peugeot 308 BlueHDi 130 accidentée à l’avant", 7_900, 2020, 5, 88_200,
                    FuelType.DIESEL, Gearbox.MANUAL, BodyType.HATCHBACK, 130, VehicleCondition.USED,
                    ExteriorColor.GREY, "Lyon", "69003", 3),
                    java.util.Set.of(DamageType.BODYWORK), false,
                    "Choc avant à faible vitesse : pare-chocs, capot et phare droit à remplacer, radiateur "
                            + "touché. Airbags non déclenchés. Ne démarre plus, enlèvement sur plateau."),
            new DamagedVehicle(new Vehicle("camille", "renault", "clio", "1.0 TCe 90 Evolution",
                    "Renault Clio TCe 90 grêlée", 8_400, 2021, 4, 47_500,
                    FuelType.PETROL, Gearbox.MANUAL, BodyType.HATCHBACK, 90, VehicleCondition.USED,
                    ExteriorColor.WHITE, "Toulouse", "31000", 6),
                    java.util.Set.of(DamageType.HAIL), true,
                    "Orage de grêle : nombreux impacts sur le capot, le toit et le hayon. Pare-brise intact. "
                            + "Roule normalement, devis de débosselage disponible."),
            new DamagedVehicle(new Vehicle("auto-atlantique", "volkswagen", "golf", "2.0 TDI 150 Carat",
                    "Volkswagen Golf 2.0 TDI 150 moteur HS", 6_500, 2018, 9, 142_000,
                    FuelType.DIESEL, Gearbox.AUTOMATIC, BodyType.HATCHBACK, 150, VehicleCondition.USED,
                    ExteriorColor.BLACK, "Nantes", "44000", 9),
                    java.util.Set.of(DamageType.MECHANICAL), false,
                    "Casse de la courroie de distribution : moteur à remplacer. Carrosserie et intérieur en "
                            + "bon état. Non roulante, à enlever sur plateau."),
            new DamagedVehicle(new Vehicle("thomas", "citroen", "c3", "1.2 PureTech 83 Feel",
                    "Citroën C3 PureTech 83 inondée", 2_900, 2019, 2, 71_300,
                    FuelType.PETROL, Gearbox.MANUAL, BodyType.HATCHBACK, 83, VehicleCondition.USED,
                    ExteriorColor.RED, "Nîmes", "30000", 12),
                    java.util.Set.of(DamageType.FLOOD), false,
                    "Eau jusqu’aux sièges lors d’une crue. Électronique hors service et moquettes à remplacer. "
                            + "Ne démarre pas. Vendue en l’état."),
            new DamagedVehicle(new Vehicle("sud-automobiles", "bmw", "serie-3", "320d xDrive M Sport",
                    "BMW Série 3 320d accidentée côté droit", 11_500, 2020, 7, 96_400,
                    FuelType.DIESEL, Gearbox.AUTOMATIC, BodyType.SEDAN, 190, VehicleCondition.USED,
                    ExteriorColor.BLUE, "Marseille", "13008", 15),
                    java.util.Set.of(DamageType.BODYWORK, DamageType.MECHANICAL), false,
                    "Choc latéral droit : portières, aile et train avant touchés, direction à contrôler. "
                            + "Non roulante. Rapport d’expertise disponible."),
            new DamagedVehicle(new Vehicle("nord-vo", "dacia", "duster", "1.5 dCi 115 Prestige",
                    "Dacia Duster dCi 115 portière enfoncée", 9_900, 2021, 3, 58_900,
                    FuelType.DIESEL, Gearbox.MANUAL, BodyType.SUV, 115, VehicleCondition.USED,
                    ExteriorColor.GREY, "Lille", "59000", 18),
                    java.util.Set.of(DamageType.BODYWORK), true,
                    "Portière arrière gauche enfoncée et bas de caisse rayé, sans atteinte à la structure. "
                            + "Roule normalement, contrôle technique à jour."),
            new DamagedVehicle(new Vehicle("julien", "toyota", "yaris", "1.5 Hybride 116 Dynamic",
                    "Toyota Yaris Hybride 116 grêlée, pare-brise fissuré", 10_200, 2021, 6, 39_800,
                    FuelType.HYBRID_PETROL, Gearbox.AUTOMATIC, BodyType.HATCHBACK, 116, VehicleCondition.USED,
                    ExteriorColor.SILVER, "Bordeaux", "33000", 21),
                    java.util.Set.of(DamageType.HAIL, DamageType.BODYWORK), true,
                    "Impacts de grêle sur toute la carrosserie, pare-brise fissuré à remplacer avant de "
                            + "passer le contrôle technique. Mécanique saine, roule."),
            new DamagedVehicle(new Vehicle("karim", "peugeot", "208", "1.2 PureTech 75 Active",
                    "Peugeot 208 PureTech 75 pour pièces", 900, 2016, 11, 168_000,
                    FuelType.PETROL, Gearbox.MANUAL, BodyType.HATCHBACK, 75, VehicleCondition.USED,
                    ExteriorColor.WHITE, "Strasbourg", "67000", 25),
                    java.util.Set.of(DamageType.OTHER), false,
                    "Vendue pour pièces : boîte de vitesses hors d’usage et corrosion avancée du soubassement. "
                            + "Ni réparable ni roulante. Sièges et optiques en bon état."));

    /** A demo leasing offer: the car, at its cash price, and its terms in whole euros. */
    record LeasedVehicle(Vehicle vehicle, LeasingType type, long monthlyEuros, long firstPaymentEuros,
                         int durationMonths, int mileagePerYear, Long optionEuros) {
    }

    private static Vehicle leased(String seller, String make, String model, String version, String title,
                                  long cashPrice, int year, int mileage, FuelType fuel, Gearbox gearbox, BodyType body,
                                  int power, VehicleCondition condition, ExteriorColor colour, String city,
                                  String postalCode, int daysAgo) {
        return new Vehicle(seller, make, model, version, title, cashPrice, year, 6, mileage, fuel, gearbox, body, power,
                condition, colour, city, postalCode, daysAgo);
    }

    /**
     * From the demo's four dealers, on top of {@link #SIZE}, and added to a database that is already
     * seeded. The titles are how a later start knows which of them it has, so they stay unique.
     */
    static final List<LeasedVehicle> LEASED = List.of(
            new LeasedVehicle(leased("garage-bellevue", "peugeot", "208", "1.2 PureTech 100 Allure",
                    "Peugeot 208 PureTech 100 Allure en LOA", 21_900, 2026, 10, FuelType.PETROL, Gearbox.MANUAL,
                    BodyType.HATCHBACK, 100, VehicleCondition.NEW, ExteriorColor.WHITE, "Lyon", "69003", 2),
                    LeasingType.LOA, 219, 2_000, 37, 10_000, 12_400L),
            new LeasedVehicle(leased("garage-bellevue", "peugeot", "3008", "1.2 Hybrid 136 Allure",
                    "Peugeot 3008 Hybrid 136 Allure en LOA", 38_500, 2026, 10, FuelType.HYBRID_PETROL, Gearbox.AUTOMATIC,
                    BodyType.SUV, 136, VehicleCondition.NEW, ExteriorColor.GREY, "Lyon", "69003", 4),
                    LeasingType.LOA, 349, 3_500, 49, 15_000, 18_900L),
            new LeasedVehicle(leased("garage-bellevue", "renault", "clio", "1.0 TCe 90 Evolution",
                    "Renault Clio TCe 90 Evolution en LLD", 19_800, 2026, 10, FuelType.PETROL, Gearbox.MANUAL,
                    BodyType.HATCHBACK, 90, VehicleCondition.NEW, ExteriorColor.RED, "Lyon", "69003", 6),
                    LeasingType.LLD, 189, 1_500, 36, 10_000, null),
            new LeasedVehicle(leased("auto-atlantique", "renault", "captur", "1.6 E-Tech 145 Techno",
                    "Renault Captur E-Tech 145 Techno en LOA", 29_900, 2026, 10, FuelType.HYBRID_PETROL, Gearbox.AUTOMATIC,
                    BodyType.SUV, 145, VehicleCondition.NEW, ExteriorColor.BLUE, "Nantes", "44000", 3),
                    LeasingType.LOA, 279, 2_500, 37, 12_000, 17_900L),
            new LeasedVehicle(leased("auto-atlantique", "dacia", "duster", "1.0 TCe 130 Journey",
                    "Dacia Duster TCe 130 Journey en LLD", 25_500, 2026, 10, FuelType.PETROL, Gearbox.MANUAL,
                    BodyType.SUV, 130, VehicleCondition.NEW, ExteriorColor.GREY, "Nantes", "44000", 7),
                    LeasingType.LLD, 259, 2_000, 48, 15_000, null),
            new LeasedVehicle(leased("auto-atlantique", "tesla", "model-3", "Propulsion",
                    "Tesla Model 3 Propulsion en LOA", 39_990, 2026, 10, FuelType.ELECTRIC, Gearbox.AUTOMATIC,
                    BodyType.SEDAN, 283, VehicleCondition.NEW, ExteriorColor.WHITE, "Nantes", "44000", 9),
                    LeasingType.LOA, 399, 4_000, 37, 15_000, 22_500L),
            new LeasedVehicle(leased("sud-automobiles", "toyota", "yaris", "1.5 Hybride 116 Dynamic",
                    "Toyota Yaris Hybride 116 Dynamic en LOA", 24_700, 2026, 10, FuelType.HYBRID_PETROL, Gearbox.AUTOMATIC,
                    BodyType.HATCHBACK, 116, VehicleCondition.NEW, ExteriorColor.SILVER, "Marseille", "13008", 5),
                    LeasingType.LOA, 239, 2_000, 49, 10_000, 11_900L),
            new LeasedVehicle(leased("sud-automobiles", "volkswagen", "tiguan", "1.5 eTSI 150 Life",
                    "Volkswagen Tiguan eTSI 150 Life en LLD", 41_200, 2026, 10, FuelType.HYBRID_PETROL, Gearbox.AUTOMATIC,
                    BodyType.SUV, 150, VehicleCondition.NEW, ExteriorColor.BLACK, "Marseille", "13008", 11),
                    LeasingType.LLD, 429, 3_000, 36, 20_000, null),
            new LeasedVehicle(leased("sud-automobiles", "bmw", "x1", "sDrive18d 150 M Sport",
                    "BMW X1 sDrive18d 150 M Sport en LOA", 46_500, 2025, 12_000, FuelType.DIESEL, Gearbox.AUTOMATIC,
                    BodyType.SUV, 150, VehicleCondition.USED, ExteriorColor.BLUE, "Marseille", "13008", 13),
                    LeasingType.LOA, 459, 4_500, 37, 15_000, 26_500L),
            new LeasedVehicle(leased("nord-vo", "citroen", "c3", "1.2 PureTech 83 Plus",
                    "Citroën C3 PureTech 83 Plus en LLD", 18_600, 2026, 10, FuelType.PETROL, Gearbox.MANUAL,
                    BodyType.HATCHBACK, 83, VehicleCondition.NEW, ExteriorColor.WHITE, "Lille", "59000", 8),
                    LeasingType.LLD, 169, 1_000, 48, 10_000, null),
            new LeasedVehicle(leased("nord-vo", "peugeot", "5008", "1.2 Hybrid 136 GT",
                    "Peugeot 5008 Hybrid 136 GT en LOA", 44_900, 2026, 10, FuelType.HYBRID_PETROL, Gearbox.AUTOMATIC,
                    BodyType.SUV, 136, VehicleCondition.NEW, ExteriorColor.GREY, "Lille", "59000", 10),
                    LeasingType.LOA, 419, 4_000, 49, 15_000, 21_900L),
            new LeasedVehicle(leased("nord-vo", "renault", "kangoo", "1.5 Blue dCi 95 Grand Confort",
                    "Renault Kangoo Blue dCi 95 Grand Confort en LLD", 27_300, 2025, 9_500, FuelType.DIESEL, Gearbox.MANUAL,
                    // A van, as every other Kangoo in the demo: "Grand Confort" is the van's trim.
                    BodyType.VAN, 95, VehicleCondition.USED, ExteriorColor.WHITE, "Lille", "59000", 14),
                    LeasingType.LLD, 299, 2_000, 36, 20_000, null));

    /** A demo new car, and the sentence that makes its description its own. */
    record NewVehicle(Vehicle vehicle, String pitch) {
    }

    /**
     * New cars from the demo's four dealers, for the "Neuf" section: this year's models at their
     * list price, nearly no kilometres. On top of {@link #SIZE}, and added to a database that is
     * already seeded. The titles are how a later start knows which of them it has, so they stay
     * unique; each pitch is written for its car, so no two descriptions read the same.
     */
    static final List<NewVehicle> NEW_CARS = List.of(
            new NewVehicle(new Vehicle("garage-bellevue", "peugeot", "208", "1.2 Hybrid 110 e-DCS6 Allure",
                    "Peugeot 208 Hybrid 110 e-DCS6 Allure", 25_450, 2026, 10, 8,
                    FuelType.HYBRID_PETROL, Gearbox.AUTOMATIC, BodyType.HATCHBACK, 110, VehicleCondition.NEW,
                    ExteriorColor.BLUE, "Lyon", "69003", 1),
                    "Bleu Vertigo, i-Cockpit 3D et caméra de recul : la version la plus demandée de la gamme, en stock chez nous."),
            new NewVehicle(new Vehicle("garage-bellevue", "peugeot", "3008", "Hybrid 145 e-DCS6 GT",
                    "Peugeot 3008 Hybrid 145 GT", 43_300, 2026, 9, 15,
                    FuelType.HYBRID_PETROL, Gearbox.AUTOMATIC, BodyType.SUV, 145, VehicleCondition.NEW,
                    ExteriorColor.GREY, "Lyon", "69003", 5),
                    "Le nouveau 3008 et son écran panoramique incurvé de 21 pouces, en finition GT avec jantes 20 pouces et hayon motorisé."),
            new NewVehicle(new Vehicle("garage-bellevue", "renault", "clio", "E-Tech full hybrid 145 Esprit Alpine",
                    "Renault Clio E-Tech 145 Esprit Alpine", 26_900, 2026, 10, 12,
                    FuelType.HYBRID_PETROL, Gearbox.AUTOMATIC, BodyType.HATCHBACK, 145, VehicleCondition.NEW,
                    ExteriorColor.WHITE, "Villeurbanne", "69100", 9),
                    "Hybride non rechargeable, sièges sport en tissu recyclé et système multimédia avec Google intégré. Peinture Blanc Glacier."),
            new NewVehicle(new Vehicle("garage-bellevue", "kia", "sportage", "1.6 T-GDi HEV 239 4x2 GT-Line",
                    "Kia Sportage HEV 239 GT-Line", 45_990, 2026, 8, 20,
                    FuelType.HYBRID_PETROL, Gearbox.AUTOMATIC, BodyType.SUV, 239, VehicleCondition.NEW,
                    ExteriorColor.BLACK, "Lyon", "69007", 14),
                    "Garantie constructeur de sept ans ou 150 000 km. Toit ouvrant panoramique, sellerie cuir et sièges avant ventilés."),
            new NewVehicle(new Vehicle("auto-atlantique", "renault", "captur", "E-Tech full hybrid 145 Iconic",
                    "Renault Captur E-Tech 145 Iconic", 32_400, 2026, 10, 10,
                    FuelType.HYBRID_PETROL, Gearbox.AUTOMATIC, BodyType.SUV, 145, VehicleCondition.NEW,
                    ExteriorColor.GREEN, "Nantes", "44000", 2),
                    "Le Captur restylé, banquette arrière coulissante sur 16 cm et coffre modulable. Teinte Vert Olivine bi-ton toit noir."),
            new NewVehicle(new Vehicle("auto-atlantique", "dacia", "sandero", "Stepway TCe 110 Expression",
                    "Dacia Sandero Stepway TCe 110 Expression", 18_990, 2026, 10, 5,
                    FuelType.PETROL, Gearbox.MANUAL, BodyType.HATCHBACK, 110, VehicleCondition.NEW,
                    ExteriorColor.ORANGE, "Nantes", "44000", 4),
                    "Barres de toit modulables, climatisation et écran tactile 8 pouces avec Apple CarPlay. Livrable sous une semaine."),
            new NewVehicle(new Vehicle("auto-atlantique", "renault", "scenic", "E-Tech électrique 220 ch autonomie confort Esprit Alpine",
                    "Renault Scénic E-Tech électrique 220 Esprit Alpine", 46_990, 2026, 9, 18,
                    FuelType.ELECTRIC, Gearbox.AUTOMATIC, BodyType.SUV, 220, VehicleCondition.NEW,
                    ExteriorColor.BLUE, "Saint-Herblain", "44800", 8),
                    "Batterie 87 kWh, jusqu’à 625 km d’autonomie annoncée en cycle WLTP, toit Solarbay à opacité réglable."),
            new NewVehicle(new Vehicle("auto-atlantique", "hyundai", "kona", "1.6 GDi Hybrid 141 DCT6 Executive",
                    "Hyundai Kona Hybrid 141 Executive", 35_400, 2026, 9, 25,
                    FuelType.HYBRID_PETROL, Gearbox.AUTOMATIC, BodyType.SUV, 141, VehicleCondition.NEW,
                    ExteriorColor.SILVER, "Nantes", "44300", 12),
                    "Double écran de 12,3 pouces, affichage tête haute et aide au stationnement à distance. Garantie cinq ans kilométrage illimité."),
            new NewVehicle(new Vehicle("sud-automobiles", "toyota", "corolla", "1.8 Hybride 140 Design",
                    "Toyota Corolla Hybride 140 Design", 32_900, 2026, 10, 9,
                    FuelType.HYBRID_PETROL, Gearbox.AUTOMATIC, BodyType.HATCHBACK, 140, VehicleCondition.NEW,
                    ExteriorColor.RED, "Marseille", "13008", 3),
                    "La berline compacte hybride de cinquième génération, rouge Écarlate, avec régulateur adaptatif et maintien dans la voie."),
            new NewVehicle(new Vehicle("sud-automobiles", "volkswagen", "polo", "1.0 TSI 95 Life",
                    "Volkswagen Polo 1.0 TSI 95 Life", 22_990, 2026, 10, 7,
                    FuelType.PETROL, Gearbox.MANUAL, BodyType.HATCHBACK, 95, VehicleCondition.NEW,
                    ExteriorColor.WHITE, "Aubagne", "13400", 6),
                    "Phares LED, Digital Cockpit et radar de recul. Une citadine simple et sobre, prête à partir."),
            new NewVehicle(new Vehicle("sud-automobiles", "volkswagen", "tiguan", "1.5 eHybrid 272 DSG6 R-Line",
                    "Volkswagen Tiguan eHybrid 272 R-Line", 56_990, 2026, 8, 30,
                    FuelType.PLUGIN_HYBRID, Gearbox.AUTOMATIC, BodyType.SUV, 272, VehicleCondition.NEW,
                    ExteriorColor.GREY, "Marseille", "13008", 10),
                    "Hybride rechargeable : environ 100 km en électrique selon le constructeur, recharge rapide 40 kW. Sièges ergoActive massants."),
            new NewVehicle(new Vehicle("sud-automobiles", "skoda", "kamiq", "1.0 TSI 115 DSG7 Selection",
                    "Škoda Kamiq 1.0 TSI 115 DSG7 Selection", 29_990, 2026, 9, 14,
                    FuelType.PETROL, Gearbox.AUTOMATIC, BodyType.SUV, 115, VehicleCondition.NEW,
                    ExteriorColor.BEIGE, "Aix-en-Provence", "13100", 16),
                    "Coffre de 400 litres, hayon électrique et pack hiver. Véhicule de stock immatriculé à notre nom, jamais roulé."),
            new NewVehicle(new Vehicle("nord-vo", "citroen", "c3", "1.2 Turbo 100 Plus",
                    "Citroën C3 Turbo 100 Plus", 18_990, 2026, 10, 6,
                    FuelType.PETROL, Gearbox.MANUAL, BodyType.HATCHBACK, 100, VehicleCondition.NEW,
                    ExteriorColor.YELLOW, "Lille", "59000", 2),
                    "La nouvelle C3, suspensions à butées hydrauliques progressives et sièges Advanced Comfort. Jaune Wild Yellow."),
            new NewVehicle(new Vehicle("nord-vo", "citroen", "c5-aircross", "Hybrid 145 e-DCS6 Max",
                    "Citroën C5 Aircross Hybrid 145 Max", 39_990, 2026, 9, 11,
                    FuelType.HYBRID_PETROL, Gearbox.AUTOMATIC, BodyType.SUV, 145, VehicleCondition.NEW,
                    ExteriorColor.GREY, "Roubaix", "59100", 7),
                    "Le nouveau C5 Aircross, écran vertical de 13 pouces et banquette arrière inclinable. Remise de stock déjà déduite."),
            new NewVehicle(new Vehicle("nord-vo", "ford", "puma", "1.0 EcoBoost Hybrid 125 Titanium",
                    "Ford Puma EcoBoost Hybrid 125 Titanium", 29_750, 2026, 10, 22,
                    FuelType.HYBRID_PETROL, Gearbox.MANUAL, BodyType.SUV, 125, VehicleCondition.NEW,
                    ExteriorColor.RED, "Lille", "59000", 11),
                    "Hybridation légère 48 V et coffre MegaBox de 80 litres sous le plancher. Disponible pour essai sur rendez-vous."));

    /**
     * Titles the seed once wrote, and what they are now: "neuf", "neuve" and "0 km" came out of the
     * new cars' titles, which the "Neuf" badge already says, and whose few kilometres are not zero.
     * Applied in place on a seeded database ({@code DemoData#retitleNewCars}) before anything is
     * matched by title.
     */
    static final Map<String, String> FORMER_TITLES = Map.ofEntries(
            Map.entry("Peugeot 208 Hybrid 110 e-DCS6 Allure neuve, 0 km",
                    "Peugeot 208 Hybrid 110 e-DCS6 Allure"),
            Map.entry("Peugeot 3008 Hybrid 145 GT neuf, disponible",
                    "Peugeot 3008 Hybrid 145 GT"),
            Map.entry("Renault Clio E-Tech 145 Esprit Alpine neuve",
                    "Renault Clio E-Tech 145 Esprit Alpine"),
            Map.entry("Kia Sportage HEV 239 GT-Line 0 km",
                    "Kia Sportage HEV 239 GT-Line"),
            Map.entry("Renault Captur E-Tech 145 Iconic neuf",
                    "Renault Captur E-Tech 145 Iconic"),
            Map.entry("Dacia Sandero Stepway TCe 110 Expression neuve",
                    "Dacia Sandero Stepway TCe 110 Expression"),
            Map.entry("Renault Scénic E-Tech électrique 220 Esprit Alpine neuf",
                    "Renault Scénic E-Tech électrique 220 Esprit Alpine"),
            Map.entry("Hyundai Kona Hybrid 141 Executive 0 km",
                    "Hyundai Kona Hybrid 141 Executive"),
            Map.entry("Toyota Corolla Hybride 140 Design neuve",
                    "Toyota Corolla Hybride 140 Design"),
            Map.entry("Volkswagen Polo 1.0 TSI 95 Life neuve",
                    "Volkswagen Polo 1.0 TSI 95 Life"),
            Map.entry("Volkswagen Tiguan eHybrid 272 R-Line neuf",
                    "Volkswagen Tiguan eHybrid 272 R-Line"),
            Map.entry("Škoda Kamiq 1.0 TSI 115 DSG7 Selection 0 km",
                    "Škoda Kamiq 1.0 TSI 115 DSG7 Selection"),
            Map.entry("Citroën C3 Turbo 100 Plus neuve",
                    "Citroën C3 Turbo 100 Plus"),
            Map.entry("Citroën C5 Aircross Hybrid 145 Max neuf",
                    "Citroën C5 Aircross Hybrid 145 Max"),
            Map.entry("Ford Puma EcoBoost Hybrid 125 Titanium 0 km",
                    "Ford Puma EcoBoost Hybrid 125 Titanium"),
            Map.entry("Dacia Duster TCe 130 Journey — neuf, disponible",
                    "Dacia Duster TCe 130 Journey"),
            Map.entry("Tesla Model Y Propulsion — neuve",
                    "Tesla Model Y Propulsion — livrable immédiatement"));

    static final List<Vehicle> VEHICLES = List.of(
            new Vehicle("garage-bellevue", "peugeot", "308", "1.5 BlueHDi 130 Allure Pack",
                    "Peugeot 308 BlueHDi 130 Allure Pack — première main", 18_990, 2021, 3, 62_400,
                    FuelType.DIESEL, Gearbox.MANUAL, BodyType.HATCHBACK, 130, VehicleCondition.USED,
                    ExteriorColor.GREY, "Lyon", "69003", 1),
            new Vehicle("garage-bellevue", "renault", "clio", "1.0 TCe 90 Evolution",
                    "Renault Clio V TCe 90 Evolution", 13_490, 2022, 6, 38_150,
                    FuelType.PETROL, Gearbox.MANUAL, BodyType.HATCHBACK, 90, VehicleCondition.USED,
                    ExteriorColor.RED, "Lyon", "69003", 2),
            new Vehicle("garage-bellevue", "volkswagen", "golf", "2.0 TDI 150 DSG7 Style",
                    "Volkswagen Golf VIII TDI 150 DSG Style", 20_490, 2020, 11, 104_300,
                    FuelType.DIESEL, Gearbox.AUTOMATIC, BodyType.HATCHBACK, 150, VehicleCondition.USED,
                    ExteriorColor.BLACK, "Villeurbanne", "69100", 4),
            new Vehicle("garage-bellevue", "tesla", "model-3", "Grande Autonomie AWD",
                    "Tesla Model 3 Grande Autonomie — TVA récupérable", 27_990, 2022, 2, 47_800,
                    FuelType.ELECTRIC, Gearbox.AUTOMATIC, BodyType.SEDAN, 440, VehicleCondition.USED,
                    ExteriorColor.WHITE, "Lyon", "69007", 6),
            new Vehicle("garage-bellevue", "peugeot", "3008", "Hybrid 225 e-EAT8 GT",
                    "Peugeot 3008 Hybrid 225 GT", 29_900, 2023, 1, 21_600,
                    FuelType.PLUGIN_HYBRID, Gearbox.AUTOMATIC, BodyType.SUV, 225, VehicleCondition.USED,
                    ExteriorColor.BLUE, "Lyon", "69003", 9),
            new Vehicle("garage-bellevue", "dacia", "duster", "TCe 130 Journey",
                    "Dacia Duster TCe 130 Journey", 23_500, 2026, 9, 12,
                    FuelType.PETROL, Gearbox.MANUAL, BodyType.SUV, 130, VehicleCondition.NEW,
                    ExteriorColor.GREEN, "Lyon", "69003", 12),
            new Vehicle("garage-bellevue", "toyota", "corolla", "Touring Sports 140h Dynamic",
                    "Toyota Corolla Touring Sports Hybride 140h", 23_900, 2023, 3, 41_200,
                    FuelType.HYBRID_PETROL, Gearbox.AUTOMATIC, BodyType.ESTATE, 140, VehicleCondition.USED,
                    ExteriorColor.SILVER, "Bron", "69500", 17),
            new Vehicle("garage-bellevue", "bmw", "serie-3", "320d xDrive 190 M Sport",
                    "BMW Série 3 320d xDrive M Sport", 29_900, 2021, 5, 78_900,
                    FuelType.DIESEL, Gearbox.AUTOMATIC, BodyType.SEDAN, 190, VehicleCondition.USED,
                    ExteriorColor.BLUE, "Lyon", "69006", 23),
            new Vehicle("garage-bellevue", "mercedes-benz", "classe-a", "A 200 163 AMG Line",
                    "Mercedes Classe A 200 AMG Line", 25_490, 2021, 10, 49_300,
                    FuelType.PETROL, Gearbox.AUTOMATIC, BodyType.HATCHBACK, 163, VehicleCondition.USED,
                    ExteriorColor.WHITE, "Lyon", "69002", 31),
            new Vehicle("garage-bellevue", "tesla", "model-y", "Propulsion",
                    "Tesla Model Y Propulsion — livrable immédiatement", 44_990, 2026, 8, 25,
                    FuelType.ELECTRIC, Gearbox.AUTOMATIC, BodyType.SUV, 299, VehicleCondition.NEW,
                    ExteriorColor.GREY, "Lyon", "69007", 38),
            new Vehicle("camille", "fiat", "500", "1.0 Hybrid 70 Dolcevita",
                    "Fiat 500 Hybrid Dolcevita, toit panoramique", 11_900, 2021, 4, 29_700,
                    FuelType.HYBRID_PETROL, Gearbox.MANUAL, BodyType.HATCHBACK, 70, VehicleCondition.USED,
                    ExteriorColor.BEIGE, "Nantes", "44000", 3),
            new Vehicle("camille", "citroen", "c3", "PureTech 83 Shine",
                    "Citroën C3 PureTech 83 Shine, entretien à jour", 9_800, 2019, 7, 71_500,
                    FuelType.PETROL, Gearbox.MANUAL, BodyType.HATCHBACK, 83, VehicleCondition.USED,
                    ExteriorColor.ORANGE, "Nantes", "44300", 14),
            new Vehicle("thomas", "renault", "megane", "Estate 1.5 Blue dCi 115 Business",
                    "Renault Mégane Estate dCi 115 Business", 9_900, 2019, 2, 142_000,
                    FuelType.DIESEL, Gearbox.MANUAL, BodyType.ESTATE, 115, VehicleCondition.USED,
                    ExteriorColor.GREY, "Strasbourg", "67000", 8),
            new Vehicle("thomas", "dacia", "sandero", "SCe 75 Essentiel",
                    "Dacia Sandero SCe 75, faible kilométrage", 7_200, 2018, 12, 58_400,
                    FuelType.PETROL, Gearbox.MANUAL, BodyType.HATCHBACK, 75, VehicleCondition.USED,
                    ExteriorColor.WHITE, "Strasbourg", "67200", 52),
            // The first 5008, 2009 to 2016, was a seven-seat monospace; the one sold since
            // 2017 is an SUV. Written by hand rather than generated: at ten years old the
            // generator's depreciation prices it below what such a car really fetches.
            new Vehicle("thomas", "peugeot", "5008", "1.6 BlueHDi 120 Allure",
                    "Peugeot 5008 BlueHDi 120 Allure 7 places", 8_900, 2015, 9, 148_000,
                    FuelType.DIESEL, Gearbox.MANUAL, BodyType.MPV, 120, VehicleCondition.USED,
                    ExteriorColor.GREY, "Strasbourg", "67000", 27),
            new Vehicle("garage-bellevue", "peugeot", "5008", "1.2 PureTech 130 Allure",
                    "Peugeot 5008 PureTech 130 Allure 7 places, entretien à jour", 10_490, 2016, 4, 96_500,
                    FuelType.PETROL, Gearbox.MANUAL, BodyType.MPV, 130, VehicleCondition.USED,
                    ExteriorColor.BLACK, "Lyon", "69008", 44));

    // ---- the market sample ----------------------------------------------------------------------

    /**
     * One model of {@link #MARKET_SAMPLE}: its template (the versions, prices and body come from
     * there, so a sample car and a generated one of the same version agree in everything) and the
     * years of first registration it is given {@link #MARKET_PER_YEAR} listings in.
     */
    record MarketModel(String makeSlug, String modelSlug, List<Integer> years) {
    }

    /** Listings per model and year: the five a year needs for its point on Tendances du marché. */
    static final int MARKET_PER_YEAR = 5;

    /** How many listings {@link #MARKET_SAMPLE} holds: a constant, for the property that limits it. */
    static final int MARKET_SAMPLE_SIZE = 150;

    /**
     * The popular models the market sample fills, and the years: three each, within the years the
     * template's versions were sold, so every model has a page on Tendances du marché (ten
     * listings over two years of five), over three years, and those with listings already reach
     * the twenty a spread of prices needs.
     */
    static final List<MarketModel> MARKET_MODELS = List.of(
            new MarketModel("peugeot", "208", List.of(2021, 2022, 2023)),
            new MarketModel("peugeot", "308", List.of(2022, 2023, 2024)),
            new MarketModel("peugeot", "3008", List.of(2020, 2021, 2022)),
            new MarketModel("renault", "clio", List.of(2022, 2023, 2024)),
            new MarketModel("renault", "captur", List.of(2022, 2023, 2024)),
            new MarketModel("citroen", "c3", List.of(2019, 2020, 2021)),
            new MarketModel("volkswagen", "golf", List.of(2020, 2021, 2022)),
            new MarketModel("volkswagen", "polo", List.of(2021, 2022, 2023)),
            new MarketModel("dacia", "sandero", List.of(2022, 2023, 2024)),
            new MarketModel("toyota", "yaris", List.of(2020, 2021, 2022)));

    /**
     * Listings added on top of everything else, so that Tendances du marché has models to show:
     * {@link #MARKET_PER_YEAR} per model and year of {@link #MARKET_MODELS}, 150 in all. Added to a
     * database already seeded, in this order, and counted in the ledger ({@code MARKET}), so a boot
     * that stopped partway carries on where it stopped and a second one adds nothing.
     *
     * <p>Made as the generated listings are: from a fixed seed, the version one sold that year,
     * mileage following age, the asking price from the same depreciation and the same spread of
     * sellers' keenness, sold by the demo's dealers from their own towns (Bordeaux, Mérignac,
     * Marseille, Aix-en-Provence, Lille, Roubaix, Lyon). Private sellers are left out: twenty cars
     * for sale is a dealer's stock, not a person's.
     */
    static final List<Vehicle> MARKET_SAMPLE = marketSample();

    private static List<Vehicle> marketSample() {
        List<Vehicle> sample = new java.util.ArrayList<>();
        int index = 0;
        for (MarketModel model : MARKET_MODELS) {
            Template template = TEMPLATES.stream()
                    .filter(t -> t.makeSlug().equals(model.makeSlug()) && t.modelSlug().equals(model.modelSlug()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("No template for " + model));
            for (int year : model.years()) {
                List<Variant> sold = template.variants().stream()
                        .filter(variant -> variant.firstYear() <= year && year <= variant.lastYear())
                        .flatMap(variant -> java.util.Collections.nCopies(variant.share(), variant).stream())
                        .toList();
                if (sold.isEmpty()) {
                    throw new IllegalStateException("No version of " + template.name() + " was sold in " + year);
                }
                for (int turn = 0; turn < MARKET_PER_YEAR; turn++) {
                    Variant variant = sold.get(turn % sold.size());
                    java.util.Random random = new java.util.Random(java.util.Objects.hash(
                            20_261_207L, model.makeSlug(), model.modelSlug(), year, turn));
                    Base base = BASES.get(index++ % DEALER_BASES);
                    int month = 1 + random.nextInt(12);
                    double age = ageInYears(year, month);
                    int mileage = Math.max(1_500, roundTo((int) (age * (10_000 + random.nextInt(7_000))), 100));
                    long price = askingPrice(variant.newPriceEuros(), variant.fuel(), age, mileage,
                            ASKING[random.nextInt(ASKING.length)]);
                    String note = TITLE_NOTES.get(random.nextInt(TITLE_NOTES.size()));
                    if (note.equals(LOW_MILEAGE) && mileage > 0.8 * age * KM_PER_YEAR) {
                        note = "";
                    }
                    sample.add(new Vehicle(
                            base.sellerKey(), template.makeSlug(), template.modelSlug(), variant.version(),
                            template.name() + " " + variant.version() + note,
                            price, year, month, mileage,
                            variant.fuel(), variant.gearbox(), template.body(), variant.powerHp(),
                            VehicleCondition.USED, COLOURS[random.nextInt(COLOURS.length)],
                            base.city(), base.postalCode(), random.nextInt(120)));
                }
            }
        }
        return List.copyOf(sample);
    }
}
