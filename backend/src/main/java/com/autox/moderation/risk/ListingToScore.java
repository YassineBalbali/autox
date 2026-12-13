package com.autox.moderation.risk;

import java.util.UUID;

/**
 * A listing was published, renewed, or edited while published: detection reads it again once the
 * change has committed ({@link RiskScoring}).
 */
public record ListingToScore(UUID listingId) {
}
