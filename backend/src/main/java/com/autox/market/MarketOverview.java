package com.autox.market;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Live sale listings by fuel and by body type, for the whole site or one make.
 *
 * @param makeId       the make asked for, or null for every make
 * @param listingCount the live sale listings counted
 * @param demoCount    how many of them are the demo seed's: the page says so when it is not zero
 * @param sharesShown  whether there are enough listings for percentages ({@code minimums.shares})
 * @param fuels        most first, « Autres » last
 * @param bodyTypes    most first, « Autres » last
 * @param generatedAt  when these figures were computed; they are reused for 15 minutes
 */
@Schema(name = "MarketOverview")
public record MarketOverview(
        UUID makeId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int listingCount,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int demoCount,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean sharesShown,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<MarketShare> fuels,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<MarketShare> bodyTypes,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) MarketMinimums minimums,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant generatedAt) {
}
