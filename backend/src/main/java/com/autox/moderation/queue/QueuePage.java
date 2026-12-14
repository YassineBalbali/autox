package com.autox.moderation.queue;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;

/**
 * A page of the queue, with how many rows each source has (whatever the filters), for the tabs.
 */
@Schema(name = "ModerationQueuePage")
public record QueuePage(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<QueueItem> items,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int page,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int size,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long totalElements,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean hasNext,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long all,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Map<QueueItem.Source, Long> bySource) {
}
