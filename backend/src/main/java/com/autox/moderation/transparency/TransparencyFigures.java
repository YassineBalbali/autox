package com.autox.moderation.transparency;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * A year's moderation figures, computed from the decision log (DSA Art. 15 and 24; decision D9). Counts
 * only, nothing about anyone.
 *
 * @param year           the calendar year, Paris time
 * @param from           the first day counted: 1 January, or the launch day in the year of the launch
 * @param to             the last day counted: 31 December, or yesterday while the year runs
 * @param yearInProgress the year is not over: the figures are as of {@code computedAt}
 * @param demoPeriod     before the public launch: test and demonstration activity, not real users'
 * @param computedAt     when they were computed; a year once over is frozen
 */
@Schema(name = "TransparencyFigures")
public record TransparencyFigures(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int year,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LocalDate from,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LocalDate to,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean yearInProgress,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean demoPeriod,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant computedAt,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Notices notices,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Actions actions,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Appeals appeals,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Detection detection,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Accounts accounts) {

    /** One line of a breakdown: a code (a reason, a restriction, a source) and its count. */
    @Schema(name = "TransparencyCount")
    public record Count(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String code,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long count) {
    }

    /**
     * Reports received (Art. 16), on listings and on messages.
     *
     * @param listingReasons            by reason, listing reports (ListingReportReason)
     * @param messageReasons            by reason, message reports (MessageReportReason)
     * @param fromAccounts              made by signed-in users (trusted flaggers apart)
     * @param fromPeopleWithoutAccount  notices from people not signed in, address confirmed
     * @param fromTrustedFlaggers       made by trusted flaggers (Art. 22)
     * @param upheld                    that led to a listing taken down or a message hidden
     * @param dismissed                 dismissed
     * @param open                      not decided yet
     * @param medianHoursToDecision     from the report to its decision, for those decided; null when none was
     */
    @Schema(name = "TransparencyNotices")
    public record Notices(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long total,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<Count> listingReasons,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<Count> messageReasons,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long fromAccounts,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long fromPeopleWithoutAccount,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long fromTrustedFlaggers,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long upheld,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long dismissed,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long open,
            Double medianHoursToDecision) {
    }

    /**
     * Decisions taken (Art. 17): one per statement of reasons.
     *
     * @param byRestriction      by what was done (Restriction)
     * @param bySource           by what led to it (DecisionSource)
     * @param automatedDecisions applied by automatic means: holds before publication past 24 hours
     * @param reversed           undone since, on appeal or by a moderator
     */
    @Schema(name = "TransparencyActions")
    public record Actions(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long total,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<Count> byRestriction,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<Count> bySource,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long automatedDecisions,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long reversed) {
    }

    /**
     * Appeals (Art. 20), by sellers and by reporters.
     *
     * @param upheld   the decision kept
     * @param reversed the decision undone
     */
    @Schema(name = "TransparencyAppeals")
    public record Appeals(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long received,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long upheld,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long reversed,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long open,
            Double medianHoursToDecision) {
    }

    /**
     * Automatic detection: listings it flagged to moderators or held before publication, and how many of
     * those a moderator then refused or took down.
     */
    @Schema(name = "TransparencyDetection")
    public record Detection(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long listingsFlagged,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long flaggedThenRemoved,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long listingsHeld,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long heldThenRemoved) {
    }

    /** Measures on accounts (Art. 23): the repeat-offender ladder, and reporters' misuse. */
    @Schema(name = "TransparencyAccounts")
    public record Accounts(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long warnings,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long suspensionsFor30Days,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long suspensionsWithoutEnd,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long reporterWarnings,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long reportersDeprioritised) {
    }
}
