package com.autox.moderation.queue;

import com.autox.moderation.Restriction;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An account's detail panel in the queue: what is suggested about it, and the facts the suggestion
 * rests on, for a moderator to apply it or not (DSA Art. 23, decision D11).
 *
 * @param account                   the account's history, as for a seller
 * @param suggestions               what is suggested now; empty once decided
 * @param countedRemovals           the refusals and removals the ladder counts now, oldest first
 * @param reportsDecided            their reports decided in the last 90 days
 * @param steps                     warnings, suspensions and deprioritisations of the last 12 months, newest first
 * @param trustedFlagger            a trusted flagger (Art. 22)
 * @param reportsDeprioritisedUntil until when their reports are at the bottom of the queue; null when they are not
 */
@Schema(name = "ModerationQueueAccount")
public record QueueAccount(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) SellerHistory account,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<Suggestion> suggestions,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<CountedRemoval> countedRemovals,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ReportsDecided reportsDecided,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<StepTaken> steps,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean trustedFlagger,
        Instant reportsDeprioritisedUntil) {

    /** A step suggested, and the latest fact it rests on. */
    @Schema(name = "ModerationAccountSuggestion")
    public record Suggestion(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) AccountStep step,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant since) {
    }

    /** A refusal or removal that counts: its statement, the listing as it was named, the reason. */
    @Schema(name = "ModerationCountedRemoval")
    public record CountedRemoval(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID statementId,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean refused,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID listingId,
            String title,
            String reason,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant decidedAt) {
    }

    /** A reporter's last 90 days. */
    @Schema(name = "ModerationReportsDecided")
    public record ReportsDecided(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int decided,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int upheld) {
    }

    /** A warning, a suspension or reports put at the bottom, as decided. */
    @Schema(name = "ModerationAccountStepTaken")
    public record StepTaken(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID statementId,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Restriction restriction,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant decidedAt,
            Instant endsAt,
            Instant reversedAt) {
    }
}
