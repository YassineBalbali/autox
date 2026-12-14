package com.autox.moderation.queue;

import com.autox.listing.dto.ModeratedListing;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** A listing's detail panel: the listing with detection's reasons, its open reports, its seller. */
@Schema(name = "ModerationQueueListing")
public record QueueListing(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ModeratedListing listing,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<QueueReport> reports,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) SellerHistory seller) {
}
