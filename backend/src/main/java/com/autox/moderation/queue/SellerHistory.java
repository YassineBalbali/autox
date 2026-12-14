package com.autox.moderation.queue;

import com.autox.user.UserRole;
import com.autox.user.UserStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What a moderator needs to know about the person behind a listing or a message.
 *
 * @param proVerification the pro's verification (PENDING, APPROVED, REJECTED); null for a private seller
 * @param listingsPublished every listing they published, deleted ones included
 * @param listingsOnline    those online now
 * @param removals          moderators' refusals and takedowns that still stand, by reason
 * @param reportsUpheld     reports on their listings or messages that led to a takedown or a hidden message
 * @param reportsDismissed  reports on them dismissed
 * @param suspensions       times their account was suspended
 * @param lastSuspendedAt   the latest of those; null if never
 */
@Schema(name = "ModerationSellerHistory")
public record SellerHistory(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String displayName,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UserRole role,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UserStatus status,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant memberSince,
        String proVerification,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int listingsPublished,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int listingsOnline,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<Removal> removals,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int reportsUpheld,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int reportsDismissed,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int suspensions,
        Instant lastSuspendedAt) {

    /** Refusals and takedowns for one reason (a ModerationReason). */
    @Schema(name = "ModerationSellerRemoval")
    public record Removal(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String reason,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int count) {
    }
}
