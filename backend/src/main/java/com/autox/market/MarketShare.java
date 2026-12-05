package com.autox.market;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * How many live listings have one fuel or one body type.
 *
 * @param code a {@code FuelType} or {@code BodyType} value, or {@code OTHER}: the categories with
 *             fewer than three listings, listings with no body type and the body type {@code OTHER},
 *             together
 */
@Schema(name = "MarketShare")
public record MarketShare(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String code,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int count) {

    static final String OTHER = "OTHER";
}
