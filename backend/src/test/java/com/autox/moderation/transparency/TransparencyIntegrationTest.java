package com.autox.moderation.transparency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.autox.scheduling.ScheduledTaskCoordinator;
import com.autox.support.AbstractIntegrationTest;
import com.autox.support.ListingTestFixtures;
import com.autox.support.MutableClock;
import com.autox.user.UserRole;
import com.autox.user.UserStatus;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

/** The « Transparence » page's figures (decision D9), from the decision log. */
class TransparencyIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    @Autowired
    private TransparencyRepository repository;
    @Autowired
    private ScheduledTaskCoordinator coordinator;

    private JsonNode seller;
    private JsonNode moderator;
    private String listing;
    private int year;

    @BeforeEach
    void setUp() throws Exception {
        cleaner.truncateTransactionalTables();
        jdbcTemplate.update("DELETE FROM transparency_report");
        jdbcTemplate.update("DELETE FROM detection_event");
        year = LocalDate.now(PARIS).getYear();
        seller = register(uniqueEmail("t-seller"), UserRole.PROFESSIONNEL);
        String email = uniqueEmail("t-moderator");
        createUser(email, UserRole.ADMIN, UserStatus.ACTIVE);
        moderator = json(mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", "correct-horse-battery"))))
                .andExpect(status().isOk()).andReturn());
        listing = publishedListing();
        JsonNode reporter = register(uniqueEmail("t-reporter"), UserRole.PARTICULIER);
        JsonNode flagger = register(uniqueEmail("t-flagger"), UserRole.PARTICULIER);
        // Three notices: an account’s, decided in 2 hours; a trusted flagger’s, in 4; one without an account, closed
        // as upheld an hour after it was filed, when the listing is refused below.
        report(reporter.at("/user/id").asText(), false, "SCAM", "REMOVED", 2);
        report(flagger.at("/user/id").asText(), true, "SCAM", "DISMISSED", 4);
        jdbcTemplate.update("""
                INSERT INTO listing_report (id, listing_id, reason, created_at, reporter_name, reporter_email, good_faith)
                VALUES (?, ?::uuid, 'MISLEADING', now() - interval '1 hour', 'Visiteur', 'visiteur@exemple.fr', true)""",
                UUID.randomUUID(), listing);
        // Flagged by detection, then refused by a person.
        jdbcTemplate.update("INSERT INTO detection_event (listing_id, kind, score, at) VALUES (?::uuid, 'FLAGGED', 45,"
                + " now() - interval '1 hour')", listing);
        mockMvc.perform(post("/api/v1/admin/listings/" + listing + "/reject").header(HttpHeaders.AUTHORIZATION, bearer(moderator))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reasonCode", "SUSPECTED_FRAUD"))))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("public: the running year's figures, labelled as the demo period before the launch")
    void publicPage() throws Exception {
        mockMvc.perform(get("/api/v1/transparency"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("public")))
                .andExpect(jsonPath("$.years[-1]").value(year))
                .andExpect(jsonPath("$.figures.year").value(year))
                .andExpect(jsonPath("$.figures.yearInProgress").value(true))
                .andExpect(jsonPath("$.figures.demoPeriod").value(true))
                .andExpect(jsonPath("$.figures.notices.total").value(3))
                .andExpect(jsonPath("$.figures.notices.listingReasons[0].code").value("SCAM"))
                .andExpect(jsonPath("$.figures.notices.listingReasons[0].count").value(2))
                .andExpect(jsonPath("$.figures.notices.fromAccounts").value(1))
                .andExpect(jsonPath("$.figures.notices.fromTrustedFlaggers").value(1))
                .andExpect(jsonPath("$.figures.notices.fromPeopleWithoutAccount").value(1))
                .andExpect(jsonPath("$.figures.notices.upheld").value(2))
                .andExpect(jsonPath("$.figures.notices.dismissed").value(1))
                .andExpect(jsonPath("$.figures.notices.open").value(0))
                .andExpect(jsonPath("$.figures.notices.medianHoursToDecision").value(2.0))
                .andExpect(jsonPath("$.figures.actions.byRestriction[0].code").value("LISTING_REJECTED"))
                .andExpect(jsonPath("$.figures.actions.bySource[0].code").value("USER_NOTICE"))
                .andExpect(jsonPath("$.figures.detection.listingsFlagged").value(1))
                .andExpect(jsonPath("$.figures.detection.flaggedThenRemoved").value(1))
                .andExpect(jsonPath("$.figures.accounts.warnings").value(0));
        mockMvc.perform(get("/api/v1/transparency?year=" + (year - 5))).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("after the launch the figures are no longer the demo's, and start on the launch day")
    void launch() {
        LocalDate today = LocalDate.now(PARIS);
        MutableClock clock = new MutableClock(java.time.Instant.now());
        TransparencyFigures launched = reports(clock, today.toString()).year(year);
        assertThat(launched.demoPeriod()).isFalse();
        assertThat(launched.from()).isEqualTo(today);
        assertThat(reports(clock, today.plusDays(1).toString()).year(year).demoPeriod()).isTrue();
    }

    @Test
    @DisplayName("a year that is over is frozen: what the retention sweep deletes later does not change it")
    void freeze() {
        MutableClock clock = new MutableClock(LocalDate.of(year + 1, 1, 2).atStartOfDay(PARIS).toInstant());
        TransparencyReports reports = reports(clock, "");
        reports.refresh(clock.instant());
        assertThat(jdbcTemplate.queryForObject("SELECT final FROM transparency_report WHERE year = ?", Boolean.class, year))
                .isTrue();

        jdbcTemplate.update("DELETE FROM listing_report");
        reports.refresh(clock.instant());
        TransparencyFigures frozen = reports.year(year);
        assertThat(frozen.notices().total()).isEqualTo(3);
        assertThat(frozen.yearInProgress()).isFalse();
        assertThat(frozen.to()).isEqualTo(LocalDate.of(year, 12, 31));
        assertThat(reports.years()).contains(year, year + 1);
    }

    private TransparencyReports reports(MutableClock clock, String launchDate) {
        return new TransparencyReports(repository, objectMapper, clock, coordinator, launchDate);
    }

    private void report(String reporterId, boolean trusted, String reason, String resolution, int hours) {
        jdbcTemplate.update("""
                INSERT INTO listing_report (id, listing_id, reporter_id, reason, created_at, resolution, resolved_at,
                                            good_faith, trusted_flagger)
                VALUES (?, ?::uuid, ?::uuid, ?, now() - make_interval(hours => ?), ?, now(), true, ?)""",
                UUID.randomUUID(), listing, reporterId, reason, hours, resolution, trusted);
    }

    private String publishedListing() throws Exception {
        String id = json(mockMvc.perform(post("/api/v1/listings").header(HttpHeaders.AUTHORIZATION, bearer(seller))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ListingTestFixtures.freeTextListingPayload())))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        attachReadyPhoto(id);
        mockMvc.perform(post("/api/v1/listings/" + id + "/publish").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
                .andExpect(status().is2xxSuccessful());
        return id;
    }
}
