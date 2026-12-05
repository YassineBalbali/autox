package com.autox.market;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Whether Tendances du marché is on: the clients ask before offering the page.
 *
 * @param available false while {@code AUTOX_MARKET_TRENDS_ENABLED} is off; the figures then answer 404
 */
@Schema(name = "MarketCapabilities")
public record MarketCapabilities(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean available) {
}
