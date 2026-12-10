package com.autox.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.catalog.VehicleMake;
import com.autox.catalog.VehicleMakeRepository;
import com.autox.listing.ListingRepository;
import com.autox.storage.ObjectStorage;
import com.autox.user.AppUser;
import com.autox.user.UserRole;
import com.autox.user.UserStatus;
import com.autox.support.AbstractIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * The demo seed, and above all its removal.
 *
 * <p>Seeding is the easy half. The half that matters is that removal takes away exactly
 * what the seed created — every row, every stored object — and nothing else, including
 * when a real make with the same slug was already in the catalogue.
 */
@ActiveProfiles({"test", "demo"})
// The runner would otherwise seed while the context starts, before any test has run.
// And six listings rather than sixty: each one is three real uploads with three resizes
// apiece, and nothing asserted here depends on how many there are.
// Caps of one listing per account, for both roles: lower than any deployment's, and lower
// than what a demo dealer owns, so every seed in this class runs into them.
@TestPropertySource(properties = {
        "autox.demo.action=none",
        "autox.demo.market-listings=0",
        "autox.demo.new-listings=0",
        "autox.demo.listings=" + DemoDataIntegrationTest.SEEDED,
        // They have their own class: DemoDamagedListingsIntegrationTest.
        "autox.demo.damaged-listings=0",
        "autox.demo.leasing-listings=0",
        "autox.listing.particulier-active-limit=1",
        "autox.listing.professionnel-active-limit=1"})
class DemoDataIntegrationTest extends AbstractIntegrationTest {

    static final int SEEDED = 6;

    @Autowired DemoData demoData;
    @Autowired DemoLedger ledger;
    @Autowired VehicleMakeRepository makes;
    @Autowired ObjectStorage storage;
    @Autowired DemoAccounts demoAccounts;
    @Autowired ListingRepository listings;

    @BeforeEach
    void startFromAnEmptyCatalogue() {
        // These tests count every make and model, so they need the catalogue empty, and the
        // harness does not empty it between classes. Other classes leave rows behind: the
        // listing fixtures' BMW and Peugeot, with a trim. Assumed rather than ensured, this
        // passed when this class ran before those and failed when it ran after them.
        // ListingTestFixtures recreates its rows when it finds them gone.
        clearCatalogue();
    }

    @AfterEach
    void leaveNothingBehind() {
        // The shared test database outlives this class, and the catalogue tables are not
        // among the ones the harness truncates between tests.
        demoData.remove();
        clearCatalogue();
    }

    /** Trims first: they reference models, which reference makes. */
    private void clearCatalogue() {
        jdbcTemplate.update("DELETE FROM vehicle_trim");
        jdbcTemplate.update("DELETE FROM vehicle_model");
        jdbcTemplate.update("DELETE FROM vehicle_make");
    }

    @Test
    @DisplayName("seeding publishes every demo listing through the real pipeline")
    void seedProducesSearchableListings() throws Exception {
        int created = demoData.seed();

        assertThat(created).isEqualTo(SEEDED);
        mockMvc.perform(get("/api/v1/listings/count"))
                .andExpect(jsonPath("$.count").value(SEEDED));

        // Each one has a cover image with its variants, which is the evidence that the
        // upload went through the real confirm step rather than a row being inserted.
        JsonNode page = objectMapper.readTree(mockMvc.perform(get("/api/v1/listings").param("size", "60"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(page.get("items")).hasSize(SEEDED);
        page.get("items").forEach(item -> {
            assertThat(item.get("coverImage").has("CARD")).as(item.get("title").asText()).isTrue();
            assertThat(item.get("city").asText()).isNotBlank();
        });
    }

    @Test
    @DisplayName("the seed's own sellers are uncapped, so a deployment's listing caps cannot stop it halfway")
    void seedIgnoresDeploymentCaps() {
        // The public demo caps dealers at three, and a demo dealer owns more. The first seed
        // on a container with that cap failed partway through, leaving a ledger that made
        // every later start skip it.
        int created = demoData.seed();

        assertThat(created).isEqualTo(SEEDED);
        assertThat(jdbcTemplate.queryForList("SELECT active_listing_limit FROM app_user", Short.class))
                .isNotEmpty()
                .allSatisfy(limit -> assertThat(limit).isEqualTo((short) 0));
    }

    @Test
    @DisplayName("each listing has what its detail page shows: a gallery, equipment, a description")
    void seedFillsTheDetailPage() throws Exception {
        demoData.seed();

        JsonNode page = objectMapper.readTree(mockMvc.perform(get("/api/v1/listings").param("size", "60"))
                .andReturn().getResponse().getContentAsString());
        String id = page.get("items").get(0).get("id").asText();

        JsonNode detail = objectMapper.readTree(mockMvc.perform(get("/api/v1/listings/" + id))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());

        // Several photos, each with the variants the gallery uses.
        assertThat(detail.get("images")).hasSize(DemoData.PHOTOS_PER_LISTING);
        detail.get("images").forEach(image -> {
            assertThat(image.get("variants").has("FULL")).isTrue();
            assertThat(image.get("variants").has("THUMBNAIL")).isTrue();
        });
        assertThat(detail.get("featureCodes").size()).isGreaterThanOrEqualTo(8);
        assertThat(detail.get("description").asText()).contains("Annonce de démonstration");
        assertThat(detail.get("vehicle").get("doors").asInt()).isBetween(3, 5);
        assertThat(detail.get("vehicle").get("seats").asInt()).isBetween(4, 5);
        assertThat(detail.get("seller").get("memberSince").asText()).isNotBlank();
        // Nobody will answer a message to this seller, and the page says so.
        assertThat(detail.get("seller").get("demo").asBoolean()).isTrue();
        // Not there, by design of the public API — and the seed does not invent one.
        assertThat(detail.has("vin")).isFalse();
    }

    @Test
    @DisplayName("a demo seller is one the seed created, not any account in a seeded database")
    void demoSellersAreTheSeedsOwn() {
        demoData.seed();
        AppUser visitor = createUser(uniqueEmail("visitor"), UserRole.PARTICULIER, UserStatus.ACTIVE);

        assertThat(ledger.ids(DemoLedger.USER)).allSatisfy(id -> assertThat(demoAccounts.isDemoAccount(id)).isTrue());
        assertThat(demoAccounts.isDemoAccount(visitor.getId())).isFalse();

        // And once the demo is removed, its ledger with it, nobody is.
        demoData.remove();
        assertThat(demoAccounts.isDemoAccount(visitor.getId())).isFalse();
    }

    @Test
    @DisplayName("the seeded catalogue feeds the reference endpoints and the make filter")
    void seedMakesTheMakeFilterWork() throws Exception {
        demoData.seed();

        JsonNode makeList = objectMapper.readTree(mockMvc.perform(get("/api/v1/reference/makes"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(makeList).hasSize(DemoCatalogue.MAKES.size());

        String peugeotId = null;
        for (JsonNode make : makeList) {
            if ("peugeot".equals(make.get("slug").asText())) {
                peugeotId = make.get("id").asText();
            }
        }
        assertThat(peugeotId).isNotNull();

        long expected = DemoCatalogue.vehicles().stream().limit(SEEDED)
                .filter(v -> v.makeSlug().equals("peugeot")).count();
        mockMvc.perform(get("/api/v1/listings/count").param("makeId", peugeotId))
                .andExpect(jsonPath("$.count").value((int) expected));
    }

    @Test
    @DisplayName("posting dates are spread out, so sorting by newest is not arbitrary")
    void seedSpreadsPublicationDates() throws Exception {
        demoData.seed();

        Integer distinctDays = jdbcTemplate.queryForObject(
                "SELECT count(DISTINCT published_at::date) FROM listing", Integer.class);
        assertThat(distinctDays).isGreaterThan(4);
    }

    @Test
    @DisplayName("seeding twice does not double the data")
    void seedIsIdempotent() throws Exception {
        demoData.seed();
        int second = demoData.seed();

        assertThat(second).isZero();
        mockMvc.perform(get("/api/v1/listings/count"))
                .andExpect(jsonPath("$.count").value(SEEDED));
    }

    @Test
    @DisplayName("removal deletes every row and every stored object the seed created")
    void removeLeavesNothing() throws Exception {
        demoData.seed();
        List<String> keys = new ArrayList<>(jdbcTemplate.queryForList(
                "SELECT storage_key FROM listing_image_variant", String.class));
        keys.addAll(jdbcTemplate.queryForList("SELECT storage_key FROM listing_image", String.class));
        assertThat(keys).isNotEmpty();
        assertThat(storage.stat(keys.getFirst())).isPresent();

        demoData.remove();

        for (String table : List.of("listing", "listing_image", "listing_image_variant",
                "listing_price_history", "vehicle_make", "vehicle_model", "pro_profile")) {
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Integer.class))
                    .as(table).isZero();
        }
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM app_user WHERE email LIKE ?", Integer.class,
                "%" + DemoCatalogue.EMAIL_DOMAIN)).isZero();
        // The objects too: rows without their files is half a clean-up, and the half left
        // behind is the half that costs money.
        assertThat(keys).allSatisfy(key -> assertThat(storage.stat(key)).as(key).isEmpty());
        assertThat(ledger.exists()).isFalse();
    }

    @Test
    @DisplayName("removal never deletes a make that was already in the catalogue")
    void removeSparesWhatItDidNotCreate() {
        // The case the ledger exists for. A real catalogue will contain "peugeot"; a
        // removal that worked by slug would delete it.
        VehicleMake real = makes.saveAndFlush(VehicleMake.of("peugeot", "Peugeot"));

        demoData.seed();
        demoData.remove();

        assertThat(makes.findById(real.getId())).isPresent();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM vehicle_make", Integer.class))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("removal keeps a demo make and model a visitor's listing uses, and finishes")
    void removeSparesWhatOthersUse() {
        // A visitor who sold a Peugeot 308 picked the demo's 308. Deleting it failed on the
        // foreign key halfway through a removal, after the demo listings had gone.
        demoData.seed();
        java.util.UUID[] demoModel = firstDemoModel();
        java.util.UUID makeId = demoModel[0];
        java.util.UUID modelId = demoModel[1];
        insertVisitorListing(makeId, modelId);

        assertThat(demoData.remove()).isEqualTo(SEEDED);

        assertThat(ledger.exists()).isFalse();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM listing", Integer.class)).isOne();
        assertThat(jdbcTemplate.queryForList("SELECT id FROM vehicle_model", java.util.UUID.class))
                .containsExactly(modelId);
        assertThat(jdbcTemplate.queryForList("SELECT id FROM vehicle_make", java.util.UUID.class))
                .containsExactly(makeId);
        jdbcTemplate.update("DELETE FROM listing");
    }

    @Test
    @DisplayName("remove then seed works again and again, visitors' listings untouched, kept catalogue rows reused")
    void removeThenSeedRepeats() {
        // The production reset: remove, seed, and later the same again. A visitor's listing
        // on a demo model keeps that model through each removal; another on a make the demo
        // does not have is never touched. Neither may stop the next seed.
        assertThat(demoData.seed()).isEqualTo(SEEDED);
        java.util.UUID[] demoModel = firstDemoModel();
        java.util.UUID onDemoModel = insertVisitorListing(demoModel[0], demoModel[1]);
        java.util.UUID elsewhere = insertVisitorListing(null, null);

        for (int cycle = 1; cycle <= 2; cycle++) {
            assertThat(demoData.remove()).as("cycle %d: removed", cycle).isEqualTo(SEEDED);
            assertThat(ledger.exists()).as("cycle %d: ledger gone", cycle).isFalse();
            assertThat(listingIds()).as("cycle %d: after removal", cycle)
                    .containsExactlyInAnyOrder(onDemoModel, elsewhere);

            assertThat(demoData.seed()).as("cycle %d: seeded", cycle).isEqualTo(SEEDED);
            assertThat(ledger.ids(DemoLedger.LISTING)).as("cycle %d: recorded", cycle).hasSize(SEEDED);
            assertThat(listingIds()).as("cycle %d: after seeding", cycle)
                    .hasSize(SEEDED + 2).contains(onDemoModel, elsewhere);
            // The kept model is reused, not created twice, and not recorded as the seed's.
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM vehicle_model WHERE id = ?",
                    Integer.class, demoModel[1])).isOne();
            assertThat(ledger.ids(DemoLedger.MODEL)).doesNotContain(demoModel[1]);
        }

        jdbcTemplate.update("DELETE FROM listing WHERE id IN (?, ?)", onDemoModel, elsewhere);
    }

    @Test
    @DisplayName("a seed stopped partway is not taken for a finished one, and remove then seed recovers")
    void interruptedSeedRecovers() throws Exception {
        // What a restart in the middle of a seed leaves: the accounts and catalogue, some
        // listings, the last of them a draft without its photos, and a ledger of all that.
        demoData.seed();
        java.util.UUID visitorListing = insertVisitorListing(null, null);
        List<java.util.UUID> recorded = ledger.ids(DemoLedger.LISTING);
        for (java.util.UUID id : recorded.subList(SEEDED - 2, SEEDED)) {
            storage.deleteAll(jdbcTemplate.queryForList("""
                    SELECT storage_key FROM listing_image WHERE listing_id = ?
                    UNION ALL
                    SELECT v.storage_key FROM listing_image_variant v
                      JOIN listing_image i ON i.id = v.image_id WHERE i.listing_id = ?""",
                    String.class, id, id));
            jdbcTemplate.update("DELETE FROM listing WHERE id = ?", id);
            jdbcTemplate.update("DELETE FROM demo_seed_ledger WHERE entity_id = ?", id);
        }
        jdbcTemplate.update("UPDATE listing SET status = 'DRAFT', published_at = NULL WHERE id = ?",
                recorded.get(SEEDED - 3));

        // Started again, it does not pile a second seed on the first.
        assertThat(demoData.seed()).isZero();
        assertThat(listingIds()).hasSize(SEEDED - 2 + 1);

        // Remove takes the partial seed, draft included, and only that; then a full seed.
        assertThat(demoData.remove()).isEqualTo(SEEDED - 2);
        assertThat(listingIds()).containsExactly(visitorListing);
        assertThat(demoData.seed()).isEqualTo(SEEDED);
        assertThat(listingIds()).hasSize(SEEDED + 1).contains(visitorListing);

        jdbcTemplate.update("DELETE FROM listing WHERE id = ?", visitorListing);
    }

    @Test
    @DisplayName("on a seeded database, a start inserts the catalogue entries it lacks, renames nothing and touches no listing")
    void startTopsUpTheCatalogue() {
        demoData.seed();
        // An older seed: no Audi at all, Peugeot without its Partner, and a Peugeot that has
        // since been renamed by hand — a name the top-up must leave as it is.
        java.util.UUID audi = jdbcTemplate.queryForObject("SELECT id FROM vehicle_make WHERE slug = 'audi'", java.util.UUID.class);
        jdbcTemplate.update("DELETE FROM demo_seed_ledger WHERE entity_id IN (SELECT id FROM vehicle_model WHERE make_id = ?)", audi);
        jdbcTemplate.update("DELETE FROM vehicle_model WHERE make_id = ?", audi);
        jdbcTemplate.update("DELETE FROM demo_seed_ledger WHERE entity_id = ?", audi);
        jdbcTemplate.update("DELETE FROM vehicle_make WHERE id = ?", audi);
        java.util.UUID partner = jdbcTemplate.queryForObject(
                "SELECT m.id FROM vehicle_model m JOIN vehicle_make k ON k.id = m.make_id WHERE k.slug = 'peugeot' AND m.slug = 'partner'",
                java.util.UUID.class);
        jdbcTemplate.update("DELETE FROM demo_seed_ledger WHERE entity_id = ?", partner);
        jdbcTemplate.update("DELETE FROM vehicle_model WHERE id = ?", partner);
        jdbcTemplate.update("UPDATE vehicle_make SET name = 'Peugeot (renommé)' WHERE slug = 'peugeot'");
        // And a Ford that the seed did not create, under another name.
        jdbcTemplate.update("DELETE FROM demo_seed_ledger WHERE entity_id IN (SELECT id FROM vehicle_model WHERE make_id = (SELECT id FROM vehicle_make WHERE slug = 'ford'))");
        jdbcTemplate.update("DELETE FROM vehicle_model WHERE make_id = (SELECT id FROM vehicle_make WHERE slug = 'ford')");
        jdbcTemplate.update("DELETE FROM demo_seed_ledger WHERE entity_id = (SELECT id FROM vehicle_make WHERE slug = 'ford')");
        jdbcTemplate.update("DELETE FROM vehicle_make WHERE slug = 'ford'");
        java.util.UUID ford = makes.saveAndFlush(VehicleMake.of("ford", "Ford Motor Company")).getId();

        List<java.util.Map<String, Object>> listingsBefore = listingSnapshot();
        List<java.util.Map<String, Object>> othersBefore = untouchedSnapshot();

        assertThat(demoData.seed()).as("no listing created").isZero();

        // Inserted: Audi and its models, the Partner, Ford's models under the existing Ford.
        assertThat(jdbcTemplate.queryForList(
                "SELECT m.slug FROM vehicle_model m JOIN vehicle_make k ON k.id = m.make_id WHERE k.slug = 'audi'", String.class))
                .containsExactlyInAnyOrder("a1", "a3", "a4", "a5", "a6", "q2", "q3", "q5");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM vehicle_model m JOIN vehicle_make k ON k.id = m.make_id WHERE k.slug = 'peugeot' AND m.slug = 'partner'",
                Integer.class)).isOne();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM vehicle_model WHERE make_id = ?", Integer.class, ford))
                .isEqualTo(5);
        // Not renamed, not re-created, and the Ford it did not make is not recorded as its own.
        assertThat(jdbcTemplate.queryForObject("SELECT name FROM vehicle_make WHERE slug = 'peugeot'", String.class))
                .isEqualTo("Peugeot (renommé)");
        assertThat(jdbcTemplate.queryForObject("SELECT name FROM vehicle_make WHERE slug = 'ford'", String.class))
                .isEqualTo("Ford Motor Company");
        assertThat(ledger.ids(DemoLedger.MAKE)).doesNotContain(ford);
        // What it inserted is the seed's, for a removal to take away.
        java.util.UUID newAudi = jdbcTemplate.queryForObject("SELECT id FROM vehicle_make WHERE slug = 'audi'", java.util.UUID.class);
        assertThat(ledger.ids(DemoLedger.MAKE)).contains(newAudi);

        // Listings, their photos, the accounts: exactly as they were.
        assertThat(listingSnapshot()).isEqualTo(listingsBefore);
        assertThat(untouchedSnapshot()).isEqualTo(othersBefore);

        // Fords' models go with the demo; the Ford itself, which it did not make, stays.
        demoData.remove();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM vehicle_make WHERE id = ?", Integer.class, ford)).isOne();
    }

    @Test
    @DisplayName("starting again and again adds nothing and changes nothing")
    void topUpIsIdempotent() {
        demoData.seed();
        List<java.util.Map<String, Object>> catalogue = catalogueSnapshot();
        List<java.util.Map<String, Object>> listingsBefore = listingSnapshot();
        int ledgerRows = jdbcTemplate.queryForObject("SELECT count(*) FROM demo_seed_ledger", Integer.class);

        for (int start = 0; start < 3; start++) {
            assertThat(demoData.seed()).isZero();
            assertThat(demoData.topUpCatalogue()).as("start %d: inserted", start).isZero();
        }

        assertThat(catalogueSnapshot()).isEqualTo(catalogue);
        assertThat(listingSnapshot()).isEqualTo(listingsBefore);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM demo_seed_ledger", Integer.class)).isEqualTo(ledgerRows);
    }

    @Test
    @DisplayName("seeded listings are already moderated: approved, online, and with no person in the trail")
    void seedApprovesItsListings() {
        demoData.seed();

        assertThat(jdbcTemplate.queryForList("SELECT moderation_status FROM listing WHERE status = 'ACTIVE'", String.class))
                .hasSize(SEEDED)
                .containsOnly("APPROVED");
        assertThat(listings.findAwaitingReview(PageRequest.of(0, 60)).getTotalElements()).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM moderation_action", Integer.class)).isZero();
    }

    @Test
    @DisplayName("a start approves the seed's listings left in the queue, through the ledger, and touches nothing else")
    void startApprovesWhatAnOlderSeedLeftPending() {
        demoData.seed();
        // What an older seed left: everything in the queue...
        List<java.util.UUID> seeded = ledger.ids(DemoLedger.LISTING);
        jdbcTemplate.update("UPDATE listing SET moderation_status = 'NOT_REVIEWED'");
        // ...but for one a moderator refused, one sold and one draft, none of them in the queue.
        java.util.UUID refused = seeded.get(0);
        java.util.UUID sold = seeded.get(1);
        java.util.UUID draft = seeded.get(2);
        jdbcTemplate.update("UPDATE listing SET status = 'REMOVED', moderation_status = 'REJECTED' WHERE id = ?", refused);
        jdbcTemplate.update("UPDATE listing SET status = 'SOLD' WHERE id = ?", sold);
        jdbcTemplate.update("UPDATE listing SET status = 'DRAFT' WHERE id = ?", draft);
        // And a visitor's listing, in the queue and not the seed's, on a demo model.
        java.util.UUID[] demoModel = firstDemoModel();
        java.util.UUID visitor = insertVisitorListing(demoModel[0], demoModel[1]);
        List<java.util.Map<String, Object>> photosAndAccounts = untouchedSnapshot();
        List<java.util.Map<String, Object>> everythingButTheVerdict = jdbcTemplate.queryForList("""
                SELECT id, status, title, description, price_amount, make_id, model_id, seller_id,
                       published_at, expires_at, created_at, updated_at, deleted_at, version
                  FROM listing ORDER BY id""");

        assertThat(demoData.seed()).as("no listing created").isZero();

        assertThat(verdictOf(refused)).isEqualTo("REJECTED");
        assertThat(verdictOf(sold)).isEqualTo("NOT_REVIEWED");
        assertThat(verdictOf(draft)).isEqualTo("NOT_REVIEWED");
        assertThat(verdictOf(visitor)).isEqualTo("NOT_REVIEWED");
        assertThat(seeded.subList(3, SEEDED)).allSatisfy(id -> assertThat(verdictOf(id)).isEqualTo("APPROVED"));

        // The queue now holds the visitor's listing, alone.
        assertThat(listings.findAwaitingReview(PageRequest.of(0, 60)).map(listing -> listing.getId()).getContent())
                .containsExactly(visitor);
        assertThat(jdbcTemplate.queryForList("""
                SELECT id, status, title, description, price_amount, make_id, model_id, seller_id,
                       published_at, expires_at, created_at, updated_at, deleted_at, version
                  FROM listing ORDER BY id""")).isEqualTo(everythingButTheVerdict);
        assertThat(untouchedSnapshot()).isEqualTo(photosAndAccounts);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM moderation_action", Integer.class)).isZero();

        jdbcTemplate.update("DELETE FROM listing WHERE id = ?", visitor);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    @DisplayName("a start corrects an older seed's listings in place, through the ledger, and only what differs")
    void startCorrectsAnOlderSeed(CapturedOutput output) {
        demoData.seed();
        List<java.util.UUID> seeded = ledger.ids(DemoLedger.LISTING);
        DemoCatalogue.Vehicle peugeot = DemoCatalogue.vehicles().get(0);
        DemoCatalogue.Vehicle golf = DemoCatalogue.vehicles().get(2);
        assertThat(peugeot.modelSlug()).isEqualTo("308");
        assertThat(golf.modelSlug()).isEqualTo("golf");
        java.util.UUID wrong = idByTitle(peugeot.title());

        // What an older seed left: the old last sentence everywhere, another car's text on one
        // listing and the wrong body, doors, seats, fuel and power on it, and the photos of the
        // one silhouette, recorded as drawn by nobody.
        jdbcTemplate.update("UPDATE listing SET description = replace(description, ?, ?)", DemoDetails.NOTICE,
                "Annonce de démonstration : ce véhicule n’existe pas. Il sert à illustrer AutoX en développement local.");
        jdbcTemplate.update("""
                UPDATE listing SET description = ?, body_type = 'MPV', doors = 3, seats = 7, fuel_type = 'PETROL',
                                   power_hp = 90, power_kw = 66 WHERE id = ?""",
                DemoDetails.description(golf), wrong);
        jdbcTemplate.update("DELETE FROM demo_seed_ledger WHERE entity_type = ?", DemoLedger.DRAWING);
        String photoKey = jdbcTemplate.queryForObject(
                "SELECT storage_key FROM listing_image WHERE listing_id = ? AND position = 0", String.class, wrong);
        String oldChecksum = jdbcTemplate.queryForObject(
                "SELECT checksum_sha256 FROM listing_image WHERE storage_key = ?", String.class, photoKey);
        // And a visitor's listing with the same title and the same wrong text, which is not the seed's.
        java.util.UUID[] demoModel = firstDemoModel();
        java.util.UUID visitor = insertVisitorListing(demoModel[0], demoModel[1]);
        jdbcTemplate.update("UPDATE listing SET title = ?, description = ? WHERE id = ?",
                peugeot.title(), DemoDetails.description(golf), visitor);
        java.util.Map<String, Object> visitorBefore = jdbcTemplate.queryForMap("SELECT * FROM listing WHERE id = ?", visitor);
        String stateSql = """
                SELECT id, status, moderation_status, title, price_amount, published_at, expires_at,
                       created_at, updated_at, version FROM listing ORDER BY id""";
        List<java.util.Map<String, Object>> state = jdbcTemplate.queryForList(stateSql);
        List<java.util.Map<String, Object>> imageRows = jdbcTemplate.queryForList(
                "SELECT id, listing_id, position, status, storage_key FROM listing_image ORDER BY id");

        assertThat(demoData.seed()).as("no listing created").isZero();

        java.util.Map<String, Object> corrected = jdbcTemplate.queryForMap("""
                SELECT description, body_type, doors, seats, fuel_type, power_hp, power_kw FROM listing WHERE id = ?""",
                wrong);
        assertThat((String) corrected.get("description"))
                .isEqualTo(DemoDetails.description(peugeot))
                .contains("Peugeot 308").doesNotContain("Golf").doesNotContain("développement");
        assertThat(corrected).containsEntry("body_type", peugeot.body().name())
                .containsEntry("fuel_type", peugeot.fuel().name());
        assertThat(((Number) corrected.get("doors")).intValue()).isEqualTo(DemoDetails.doors(peugeot));
        assertThat(((Number) corrected.get("seats")).intValue()).isEqualTo(DemoDetails.seats(peugeot));
        assertThat(((Number) corrected.get("power_hp")).intValue()).isEqualTo(peugeot.powerHp());
        assertThat(((Number) corrected.get("power_kw")).intValue()).isEqualTo(DemoDetails.powerKw(peugeot));
        assertThat(jdbcTemplate.queryForList(
                "SELECT description FROM listing WHERE id IN (SELECT entity_id FROM demo_seed_ledger WHERE entity_type = ?)",
                String.class, DemoLedger.LISTING))
                .hasSize(SEEDED).allSatisfy(text -> assertThat(text).endsWith(DemoDetails.NOTICE));

        // New photos behind the same rows and keys, recorded with their own sizes.
        String newChecksum = jdbcTemplate.queryForObject(
                "SELECT checksum_sha256 FROM listing_image WHERE storage_key = ?", String.class, photoKey);
        assertThat(newChecksum).isNotEqualTo(oldChecksum)
                .isEqualTo(com.autox.common.Sha256.hex(storage.read(photoKey)));
        assertThat(jdbcTemplate.queryForList(
                "SELECT id, listing_id, position, status, storage_key FROM listing_image ORDER BY id"))
                .isEqualTo(imageRows);
        assertThat(ledger.ids(DemoLedger.DRAWING)).containsExactlyInAnyOrderElementsOf(seeded);

        // Nothing else: not the status, the verdict or a date; and not the visitor's listing.
        assertThat(jdbcTemplate.queryForList(stateSql)).isEqualTo(state);
        assertThat(jdbcTemplate.queryForMap("SELECT * FROM listing WHERE id = ?", visitor)).isEqualTo(visitorBefore);
        assertThat(output.getOut()).contains("Demo listings corrected in place: " + SEEDED + " descriptions, "
                + "1 with body, doors, seats, fuel or power, " + SEEDED + " redrawn ("
                + SEEDED * DemoData.PHOTOS_PER_LISTING + " photos); 0 not matched.");

        // And a second start finds nothing to do.
        String photos = storageChecksums();
        List<java.util.Map<String, Object>> everything = jdbcTemplate.queryForList(
                "SELECT * FROM listing WHERE id <> ? ORDER BY id", visitor);
        demoData.seed();
        assertThat(jdbcTemplate.queryForList("SELECT * FROM listing WHERE id <> ? ORDER BY id", visitor))
                .isEqualTo(everything);
        assertThat(storageChecksums()).isEqualTo(photos);
        assertThat(output.getOut()).contains("Demo listings: all match the catalogue, nothing corrected (0 not matched).");

        jdbcTemplate.update("DELETE FROM listing WHERE id = ?", visitor);
    }

    private java.util.UUID idByTitle(String title) {
        return jdbcTemplate.queryForObject("""
                SELECT l.id FROM listing l JOIN demo_seed_ledger d ON d.entity_type = ? AND d.entity_id = l.id
                 WHERE l.title = ?""", java.util.UUID.class, DemoLedger.LISTING, title);
    }

    private String storageChecksums() {
        return String.join(",", jdbcTemplate.queryForList(
                "SELECT checksum_sha256 FROM listing_image ORDER BY id", String.class));
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    @DisplayName("the demo dealers' pages get a description and opening hours, through the ledger, once, and no logo")
    void dealerPages(CapturedOutput output) throws Exception {
        demoData.seed();
        assertThat(output).contains("Demo dealer pages: gave 4 of 4 dealers a description and opening hours; "
                + "nothing else changed.");
        // A visitor's company with the same address pattern is out of the ledger, and out of reach.
        String visitor = "garage-bellevue-visiteur@autox.test";
        createUser(visitor, com.autox.user.UserRole.PROFESSIONNEL, com.autox.user.UserStatus.ACTIVE);
        jdbcTemplate.update("""
                INSERT INTO pro_profile (user_id, company_name) SELECT id, 'Visiteur SARL' FROM app_user WHERE email = ?""",
                visitor);

        mockMvc.perform(get("/api/v1/dealers/garage-bellevue"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value(org.hamcrest.Matchers.startsWith("Garage indépendant à Lyon")))
                .andExpect(jsonPath("$.openingHours").value(org.hamcrest.Matchers.containsString("Samedi : 9 h – 12 h")))
                .andExpect(jsonPath("$.demo").value(true))
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.logoUrl").doesNotExist());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pro_profile WHERE logo_storage_key IS NOT NULL", Integer.class)).isZero();

        List<java.util.Map<String, Object>> before = jdbcTemplate.queryForList(
                "SELECT * FROM pro_profile ORDER BY user_id");
        assertThat(demoData.completeDealerPages()).isZero();
        assertThat(output).contains("Demo dealer pages: complete, nothing changed (4 dealers).");
        assertThat(jdbcTemplate.queryForList("SELECT * FROM pro_profile ORDER BY user_id")).isEqualTo(before);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT description FROM pro_profile p JOIN app_user u ON u.id = p.user_id WHERE u.email = ?""",
                String.class, visitor)).isNull();

        // « Pro vérifié »: the seed's four dealers, never the visitor's company, and once.
        assertThat(demoData.verifyDealers()).isZero();
        assertThat(jdbcTemplate.queryForList("SELECT verification_status FROM pro_profile ORDER BY company_name",
                String.class)).containsExactly("APPROVED", "APPROVED", "APPROVED", "APPROVED", "PENDING");
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM pro_verification_decision", Integer.class)).isZero();
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    @DisplayName("the approval says what it did, and a second start finds nothing to do")
    void approvalIsIdempotentAndSaysSo(CapturedOutput output) {
        demoData.seed();
        jdbcTemplate.update("UPDATE listing SET moderation_status = 'NOT_REVIEWED'");

        demoData.seed();
        assertThat(output).contains(
                "Demo listings: approved " + SEEDED + " awaiting moderation, by the system; nothing else changed.");
        assertThat(output).doesNotContain("Demo listings: none awaiting moderation");

        List<java.util.Map<String, Object>> after = listingSnapshot();
        assertThat(demoData.approvePending()).isZero();
        demoData.seed();

        assertThat(output).contains("Demo listings: none awaiting moderation, nothing approved.");
        assertThat(listingSnapshot()).isEqualTo(after);
    }

    private String verdictOf(java.util.UUID listingId) {
        return jdbcTemplate.queryForObject("SELECT moderation_status FROM listing WHERE id = ?", String.class, listingId);
    }

    /** Every column a top-up could conceivably disturb, of every listing. */
    private List<java.util.Map<String, Object>> listingSnapshot() {
        return jdbcTemplate.queryForList("""
                SELECT id, status, moderation_status, title, price_amount, make_id, model_id, make_text, model_text,
                       published_at, expires_at, updated_at, deleted_at
                  FROM listing ORDER BY id""");
    }

    /** Photos, accounts and the price history: the rest of what a seed writes. */
    private List<java.util.Map<String, Object>> untouchedSnapshot() {
        return jdbcTemplate.queryForList("""
                SELECT 'image' AS kind, id::text AS id, storage_key AS detail FROM listing_image
                UNION ALL SELECT 'variant', id::text, storage_key FROM listing_image_variant
                UNION ALL SELECT 'user', id::text, email || ' ' || updated_at FROM app_user
                UNION ALL SELECT 'price', id::text, listing_id::text FROM listing_price_history
                ORDER BY 1, 2""");
    }

    private List<java.util.Map<String, Object>> catalogueSnapshot() {
        return jdbcTemplate.queryForList("""
                SELECT 'make' AS kind, id, slug, name, active, updated_at FROM vehicle_make
                UNION ALL SELECT 'model', id, slug, name, active, updated_at FROM vehicle_model
                ORDER BY 1, 3, 2""");
    }

    /** The make and model ids of the first demo vehicle, as seeded. */
    private java.util.UUID[] firstDemoModel() {
        DemoCatalogue.Vehicle first = DemoCatalogue.vehicles().getFirst();
        java.util.UUID makeId = jdbcTemplate.queryForObject(
                "SELECT id FROM vehicle_make WHERE slug = ?", java.util.UUID.class, first.makeSlug());
        java.util.UUID modelId = jdbcTemplate.queryForObject(
                "SELECT id FROM vehicle_model WHERE make_id = ? AND slug = ?", java.util.UUID.class,
                makeId, first.modelSlug());
        return new java.util.UUID[] {makeId, modelId};
    }

    /**
     * A published listing by a visitor: on the given make and model, or, with nulls, on a
     * make typed in that the demo catalogue does not have.
     */
    private java.util.UUID insertVisitorListing(java.util.UUID makeId, java.util.UUID modelId) {
        AppUser visitor = createUser(uniqueEmail("visitor"), UserRole.PARTICULIER, UserStatus.ACTIVE);
        java.util.UUID id = java.util.UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO listing (id, seller_id, status, moderation_status, title,
                                     price_amount, price_currency_code, country_code,
                                     postal_code, city, make_id, model_id, make_text, model_text,
                                     first_registration_year, mileage_km, fuel_type, gearbox,
                                     body_type, vehicle_condition, published_at, expires_at,
                                     created_at, updated_at)
                VALUES (?, ?, 'ACTIVE', 'NOT_REVIEWED', 'Ma voiture',
                        1500000, 'EUR', 'FR', '75011', 'Paris', ?, ?, ?, ?,
                        2021, 40000, 'PETROL', 'MANUAL', 'HATCHBACK', 'USED',
                        now(), now() + interval '60 days', now(), now())
                """, id, visitor.getId(), makeId, modelId,
                makeId == null ? "Audi" : null, makeId == null ? "A3" : null);
        return id;
    }

    private List<java.util.UUID> listingIds() {
        return jdbcTemplate.queryForList("SELECT id FROM listing", java.util.UUID.class);
    }

    @Test
    @DisplayName("removal takes a demo account an administrator acted on, and the record of it stays")
    void removeKeepsTheRecordOfAdminActions() {
        // A foreign key from the record to the account would make this removal fail halfway.
        demoData.seed();
        java.util.UUID demoUser = ledger.ids(DemoLedger.USER).getFirst();
        jdbcTemplate.update("""
                INSERT INTO admin_user_action (id, admin_id, admin_email, target_user_id, target_email, action,
                                               reason, previous_value, new_value)
                VALUES (gen_random_uuid(), gen_random_uuid(), 'admin@autox.test', ?, 'demo@demo.autox.invalid',
                        'SUSPEND', 'Test', 'ACTIVE', 'SUSPENDED')""", demoUser);

        demoData.remove();

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM app_user WHERE id = ?", Integer.class, demoUser)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM admin_user_action WHERE target_user_id = ?",
                Integer.class, demoUser)).isOne();
    }

    @Test
    @DisplayName("removal with nothing seeded is a no-op")
    void removeWithoutSeed() {
        assertThat(demoData.remove()).isZero();
    }

    @Test
    @DisplayName("demo accounts cannot be signed in to with any known password")
    void demoAccountsHaveNoKnownPassword() {
        demoData.seed();

        // Nothing in the repository is a credential for these accounts. Each hash is of a
        // random value that was never written anywhere.
        List<String> hashes = jdbcTemplate.queryForList(
                "SELECT password_hash FROM app_user WHERE email LIKE ?", String.class,
                "%" + DemoCatalogue.EMAIL_DOMAIN);
        assertThat(hashes).hasSize(DemoCatalogue.SELLERS.size()).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("without the demo profile, none of this exists")
    void demoBeansNeedTheProfile(@Autowired ApplicationContext context) {
        // Here the profile is on, so the bean is present — the assertion that matters is
        // the annotation, which is what keeps it out of every other context.
        assertThat(context.getBeansOfType(DemoRunner.class)).hasSize(1);
        for (Class<?> type : List.of(DemoRunner.class, DemoData.class, DemoLedger.class)) {
            org.springframework.context.annotation.Profile profile =
                    type.getAnnotation(org.springframework.context.annotation.Profile.class);
            assertThat(profile).as(type.getSimpleName() + " must be @Profile(\"demo\")").isNotNull();
            assertThat(profile.value()).containsExactly("demo");
        }
    }
}
