package com.autox.moderation;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * A statement of reasons (DSA Art. 17), as it was sent to the person concerned: the texts are
 * the ones written at the decision, not rebuilt from today's wording.
 *
 * @param summary     what was done, its scope and its duration
 * @param reasonLabel the reason in words; null for an account, whose {@code facts} say why
 * @param facts       what the moderator chose to tell the person; null when they added nothing
 * @param trigger     what led to the decision, and that a person took it
 * @param rule        the rule applied: the article of the terms of use, quoted
 * @param reversedAt  when the decision was undone (the listing put back, the account reactivated)
 * @param appeal      the person's appeal against it, if they made one
 */
public record StatementOfReasons(
        UUID id,
        Restriction restriction,
        @Schema(description = "The listing, the message, or the account the restriction applies to.")
        UUID subjectId,
        String subjectLabel,
        String summary,
        String reasonCode,
        String reasonLabel,
        String facts,
        String trigger,
        DecisionGround ground,
        String rule,
        DecisionSource source,
        boolean automatedDetection,
        boolean automatedDecision,
        Instant noticeReceivedAt,
        Instant decidedAt,
        Instant reversedAt,
        @Schema(description = "When a time-limited restriction ends (a 30-day suspension, reports at the bottom of "
                + "the queue for 90 days); null when it has no end.")
        Instant endsAt,
        @Schema(description = "Until when the decision can be contested: six months after it.")
        Instant contestableUntil,
        AppealSummary appeal) {
}
