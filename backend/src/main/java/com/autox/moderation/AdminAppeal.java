package com.autox.moderation;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * An open appeal, for the administrators.
 *
 * @param restriction            what the contested decision restricted; null for a dismissed report
 * @param appellantName          who contests: the account's display name, or the name a notice gave
 * @param contested              the contested decision, in words: the statement's summary, or the report
 * @param reason                 its reason in words
 * @param details                what the moderator told the person, or what the reporter wrote
 * @param decidedAt              when the contested decision was taken
 * @param listingId              the listing concerned, to open it, when there is one
 * @param originalModeratorName  who took the contested decision, when known
 * @param decidedByYou           whether the caller took the contested decision
 * @param anotherModeratorMustDecide whether the caller took it and someone else can decide: the caller cannot
 */
public record AdminAppeal(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Kind kind,
        Restriction restriction,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant submittedAt,
        String appellantName,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String text,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String contested,
        String reason,
        String details,
        Instant decidedAt,
        UUID listingId,
        String originalModeratorName,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean decidedByYou,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean anotherModeratorMustDecide) {

    /** What is contested. */
    @Schema(name = "AppealKind", enumAsRef = true)
    public enum Kind {
        /** A restriction, by the person it restricted. */
        DECISION,
        /** A dismissed report on a listing, by its author. */
        LISTING_REPORT,
        /** A dismissed report on a message, by its author. */
        MESSAGE_REPORT
    }
}
