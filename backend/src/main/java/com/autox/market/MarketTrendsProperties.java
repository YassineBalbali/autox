package com.autox.market;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Tendances du marché, bound from {@code autox.market-trends.*} (docs/features-plan.md, M1).
 *
 * @param enabled  the switch, {@code AUTOX_MARKET_TRENDS_ENABLED}, off by default. Off, the
 *                 capabilities say so and the figures answer 404
 * @param cacheTtl how long one answer is reused, 15 minutes: the figures move only when listings do,
 *                 and a visitor should not wake the database more often than a search would
 */
@ConfigurationProperties(prefix = "autox.market-trends")
public record MarketTrendsProperties(boolean enabled, Duration cacheTtl) {

    public MarketTrendsProperties {
        cacheTtl = cacheTtl == null ? Duration.ofMinutes(15) : cacheTtl;
    }
}
