package com.autox.moderation;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * A dismissed report, as the link in its outcome e-mail shows it to its author.
 *
 * @param what             what was reported, in words: « l’annonce « … » »
 * @param decidedAt        when it was dismissed; null while it is back in the queue after an appeal
 * @param contestableUntil until when the dismissal can be contested
 * @param appeal           the appeal against it, if one was made
 */
public record ReportAppealView(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String what,
        Instant decidedAt,
        Instant contestableUntil,
        AppealSummary appeal) {
}
