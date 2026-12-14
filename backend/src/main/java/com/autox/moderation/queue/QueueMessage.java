package com.autox.moderation.queue;

import com.autox.messaging.dto.ReportedMessage;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * A reported message's detail panel: the message in its conversation, every open report on it, and
 * its author.
 */
@Schema(name = "ModerationQueueMessage")
public record QueueMessage(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ReportedMessage message,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<QueueReport> reports,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) SellerHistory author) {
}
