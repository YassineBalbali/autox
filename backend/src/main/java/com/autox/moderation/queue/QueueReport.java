package com.autox.moderation.queue;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * An open report, with its author's record: how their reports have been decided so far.
 *
 * @param reportId    the report: the id the message actions take
 * @param reason      a listing or a message report reason
 * @param reporterName an account's name, or the name a notice gave
 * @param account     false for a notice from someone not signed in
 * @param goodFaith   whether the good-faith statement was ticked (listing reports)
 * @param record      the author's reports, this one included
 * @param trustedFlagger      made by a trusted flagger (Art. 22), as the account was then
 * @param deprioritisedUntil  until when its author's reports are at the bottom of the queue; null when they are not
 */
@Schema(name = "ModerationQueueReport")
public record QueueReport(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID reportId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String reason,
        String note,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant reportedAt,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String reporterName,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean account,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean goodFaith,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ReporterRecord record,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean trustedFlagger,
        Instant deprioritisedUntil) {

    /**
     * @param total     every report by this person, on listings and messages
     * @param upheld    those that led to a takedown or a hidden message
     * @param dismissed those dismissed
     */
    @Schema(name = "ModerationReporterRecord")
    public record ReporterRecord(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int total,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int upheld,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int dismissed) {
    }
}
