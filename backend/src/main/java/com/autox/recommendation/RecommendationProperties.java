package com.autox.recommendation;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * « Pour vous » (docs/features-plan.md, section 6), bound from {@code autox.recommendations.*}.
 *
 * @param enabled the switch, {@code AUTOX_RECOMMENDATIONS_ENABLED}, off by default. Off, the
 *                capabilities say so and the endpoints answer 404
 */
@ConfigurationProperties(prefix = "autox.recommendations")
public record RecommendationProperties(boolean enabled) {
}
