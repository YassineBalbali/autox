package com.autox.favourite;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Favourites on the account and price-drop alerts, bound from {@code autox.favourites.*}
 * (docs/features-plan.md, section 5).
 *
 * @param enabled the switch, {@code AUTOX_FAVOURITES_SYNC_ENABLED}, off by default. Off, the
 *                capabilities say so, the endpoints answer 404 and the daily job does nothing;
 *                favourites already stored stay until their account or listing goes
 */
@ConfigurationProperties(prefix = "autox.favourites")
public record FavouritesProperties(boolean enabled) {
}
