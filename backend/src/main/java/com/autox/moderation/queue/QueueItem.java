package com.autox.moderation.queue;

import com.autox.user.UserRole;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One row of the moderation queue: a listing, a message, an appeal or an account that needs a decision,
 * whatever brought it there.
 *
 * @param kind          what the row is about
 * @param id            the listing's, the message's, the appeal's or the account's id, by {@code kind}
 * @param why           why it is here, in the order the chips show it
 * @param priority      the score plus 20 per open report, plus 1000 when held, plus 500 with a trusted flagger's
 *                      report, minus 1000 when its only reports are deprioritised ones; 30 for an appeal or an
 *                      account. The queue's order: highest first, then the oldest
 * @param waitingSince  when it started waiting: its first open report, its hold, or its publication when it
 *                      awaits review, or the appeal
 * @param title         the listing's title (for a message, the listing the conversation is about)
 * @param thumbnailUrl  the listing's cover, small; null without one
 * @param personName    the seller, the message's author or the appellant
 * @param personRole    their role; null for an appeal from someone not signed in
 * @param openReports   open reports on the listing or the message
 * @param reportReasons the reasons those reports give, each once (listing or message report reasons)
 * @param riskScore     what detection found; null when not scored or not a listing
 * @param excerpt       the reported message, or the appeal's text; null for a listing
 * @param listingId     the listing concerned, when there is one
 * @param suggestion    for an account: the step suggested
 */
@Schema(name = "ModerationQueueItem")
public record QueueItem(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Kind kind,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<Why> why,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int priority,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant waitingSince,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String title,
        String thumbnailUrl,
        Long priceAmount,
        String currencyCode,
        Long leasingMonthly,
        String personName,
        UserRole personRole,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int openReports,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<String> reportReasons,
        Integer riskScore,
        String excerpt,
        UUID listingId,
        AccountStep suggestion) {

    @Schema(name = "ModerationQueueKind", enumAsRef = true)
    public enum Kind { LISTING, MESSAGE, APPEAL, ACCOUNT }

    /** The « why it's here » chips. */
    @Schema(name = "ModerationQueueWhy", enumAsRef = true)
    public enum Why {
        /** Held before publication by detection: off the site until a moderator decides. */
        HELD,
        /** A report from a trusted flagger (Art. 22): first, with a badge. */
        TRUSTED_FLAGGER,
        /** Reports on the listing. */
        REPORTED,
        /** Detection's score at or above the flag. */
        FLAGGED,
        /** Online, never reviewed. */
        PENDING_REVIEW,
        /** Online, changed by its seller after a moderator had accepted it. */
        EDITED,
        /** Reports on a message. */
        MESSAGE_REPORTED,
        /** Someone contests a decision. */
        APPEAL,
        /** A seller's refusals and removals call for the ladder's next step (D11). */
        REPEAT_OFFENDER,
        /** Someone's reports are mostly unfounded (Art. 23(2)). */
        REPORTER_MISUSE,
        /** Here only for reports from someone whose reports are at the bottom for now. */
        LOW_PRIORITY
    }

    /** The queue's filter on where a row comes from. */
    @Schema(name = "ModerationQueueSource", enumAsRef = true)
    public enum Source { HELD, REVIEW, REPORTS, FLAGGED, MESSAGES, APPEALS, ACCOUNTS }
}
