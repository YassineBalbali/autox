package com.autox.market;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The fewest listings behind each figure (docs/features-plan.md, 3.4), sent so the pages can say
 * « N sur 20 » without a copy of the rule.
 *
 * @param point     a year's median
 * @param model     a model's page, which also needs {@code modelPoints} year points
 * @param histogram the spread of prices
 * @param shares    percentages by fuel and body type; under it, counts only
 */
@Schema(name = "MarketMinimums")
public record MarketMinimums(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int point,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int model,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int modelPoints,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int histogram,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int shares) {

    static final MarketMinimums RULE = new MarketMinimums(MarketStatistics.POINT_MINIMUM,
            MarketStatistics.MODEL_MINIMUM, MarketStatistics.MODEL_POINTS_MINIMUM,
            MarketStatistics.HISTOGRAM_MINIMUM, MarketStatistics.SHARES_MINIMUM);
}
