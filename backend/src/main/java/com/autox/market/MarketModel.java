package com.autox.market;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * A catalogue model with enough live listings for its own trends: what the picker offers, and
 * what a listing page checks before linking to them.
 *
 * @param listingCount the live listings the model's trends are computed from
 */
@Schema(name = "MarketModel")
public record MarketModel(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID makeId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String make,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID modelId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String model,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int listingCount) {
}
