package com.autox.demo;

import static org.assertj.core.api.Assertions.assertThat;

import com.autox.support.AbstractIntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * The market sample, for Tendances du marché: on a first seed, and added to a database already
 * seeded, which is how production gets it. Additive: listings and their ledger rows, nothing else.
 */
@ActiveProfiles({"test", "demo"})
@TestPropertySource(properties = {
        "autox.demo.action=none",
        "autox.demo.listings=" + DemoMarketSampleIntegrationTest.SEEDED,
        "autox.demo.damaged-listings=0",
        "autox.demo.leasing-listings=0",
        "autox.demo.new-listings=0",
        "autox.demo.market-listings=" + DemoMarketSampleIntegrationTest.MARKET})
class DemoMarketSampleIntegrationTest extends AbstractIntegrationTest {

    static final int SEEDED = 2;
    static final int MARKET = 4;

    @Autowired DemoData demoData;
    @Autowired DemoLedger ledger;

    @BeforeEach
    void startFromAnEmptyCatalogue() {
        clearCatalogue();
    }

    @AfterEach
    void leaveNothingBehind() {
        demoData.remove();
        clearCatalogue();
    }

    private void clearCatalogue() {
        jdbcTemplate.update("DELETE FROM vehicle_trim");
        jdbcTemplate.update("DELETE FROM vehicle_model");
        jdbcTemplate.update("DELETE FROM vehicle_make");
    }

    /** As a database seeded before the sample existed has it: the last {@code count} sample listings gone. */
    private void forgetLast(int count) {
        List<UUID> market = jdbcTemplate.queryForList("""
                SELECT entity_id FROM demo_seed_ledger WHERE entity_type = ? ORDER BY created_at, entity_id""",
                UUID.class, DemoLedger.MARKET);
        for (UUID id : market.subList(market.size() - count, market.size())) {
            jdbcTemplate.update("DELETE FROM listing WHERE id = ?", id);
            jdbcTemplate.update("DELETE FROM demo_seed_ledger WHERE entity_id = ?", id);
        }
    }

    private List<Map<String, Object>> everythingElse() {
        return jdbcTemplate.queryForList("""
                SELECT id, seller_id, status, moderation_status, title, description, price_amount, published_at,
                       updated_at FROM listing
                 WHERE id NOT IN (SELECT entity_id FROM demo_seed_ledger WHERE entity_type = 'MARKET')
                 ORDER BY id""");
    }

    @Test
    @DisplayName("a first seed includes it: used cars from the dealers, online, approved, recorded twice")
    void firstSeed() {
        assertThat(demoData.seed()).isEqualTo(SEEDED + MARKET);

        List<UUID> market = ledger.ids(DemoLedger.MARKET);
        assertThat(market).hasSize(MARKET);
        assertThat(ledger.ids(DemoLedger.LISTING)).containsAll(market);
        assertThat(jdbcTemplate.queryForList("""
                SELECT l.status || ' ' || l.moderation_status || ' ' || l.vehicle_condition || ' ' || u.role
                  FROM listing l JOIN app_user u ON u.id = l.seller_id WHERE l.id = ANY(?)""", String.class,
                (Object) market.toArray(UUID[]::new)))
                .hasSize(MARKET).containsOnly("ACTIVE APPROVED USED PROFESSIONNEL");
        assertThat(jdbcTemplate.queryForList("SELECT title FROM listing WHERE id = ANY(?) ORDER BY title", String.class,
                (Object) market.toArray(UUID[]::new)))
                .containsExactlyInAnyOrderElementsOf(DemoCatalogue.MARKET_SAMPLE.subList(0, MARKET).stream()
                        .map(DemoCatalogue.Vehicle::title).toList());
        // Three photos each, as every demo listing has.
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM listing_image WHERE listing_id = ANY(?)",
                Integer.class, (Object) market.toArray(UUID[]::new))).isEqualTo(MARKET * DemoData.PHOTOS_PER_LISTING);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    @DisplayName("a start on a seeded database adds what is missing and changes nothing else; again, adds nothing")
    void addedToASeededDatabase(CapturedOutput output) {
        demoData.seed();
        forgetLast(MARKET);
        List<Map<String, Object>> before = everythingElse();
        Integer users = jdbcTemplate.queryForObject("SELECT count(*) FROM app_user", Integer.class);
        Integer makes = jdbcTemplate.queryForObject("SELECT count(*) FROM vehicle_make", Integer.class);
        Integer models = jdbcTemplate.queryForObject("SELECT count(*) FROM vehicle_model", Integer.class);

        assertThat(demoData.seed()).as("no reseed").isZero();

        assertThat(ledger.ids(DemoLedger.MARKET)).hasSize(MARKET);
        assertThat(everythingElse()).isEqualTo(before);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM app_user", Integer.class)).isEqualTo(users);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM vehicle_make", Integer.class)).isEqualTo(makes);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM vehicle_model", Integer.class)).isEqualTo(models);
        assertThat(output).contains("Demo market sample: added " + MARKET + " of " + MARKET + " listings; other listings untouched.");

        List<UUID> added = ledger.ids(DemoLedger.MARKET);
        demoData.seed();
        assertThat(ledger.ids(DemoLedger.MARKET)).containsExactlyInAnyOrderElementsOf(added);
        assertThat(output).contains("Demo market sample: complete, nothing added (" + MARKET + " listings).");
    }

    @Test
    @DisplayName("a start that stopped partway carries on where it stopped, without a duplicate")
    void resumes() {
        demoData.seed();
        forgetLast(MARKET - 1);
        assertThat(ledger.ids(DemoLedger.MARKET)).hasSize(1);

        demoData.seed();

        List<UUID> market = ledger.ids(DemoLedger.MARKET);
        assertThat(market).hasSize(MARKET);
        assertThat(jdbcTemplate.queryForList("SELECT title FROM listing WHERE id = ANY(?)", String.class,
                (Object) market.toArray(UUID[]::new)))
                .containsExactlyInAnyOrderElementsOf(DemoCatalogue.MARKET_SAMPLE.subList(0, MARKET).stream()
                        .map(DemoCatalogue.Vehicle::title).toList());
    }

    @Test
    @DisplayName("removal takes the sample with the rest of the demo")
    void removed() {
        demoData.seed();
        demoData.remove();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM listing", Integer.class)).isZero();
    }
}
