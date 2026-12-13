package com.autox.moderation;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * An appeal as its author sees it.
 *
 * @param reasons the moderator's reasons, once decided
 */
public record AppealSummary(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) AppealStatus status,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant submittedAt,
        Instant decidedAt,
        String reasons) {
}
