package com.autox.moderation.risk;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The signals of detection v1 (docs/trust-safety-plan.md §1.1), each with its weight. S2 (copied
 * photos) and S6 (contact details shared across accounts) come later.
 */
@Schema(enumAsRef = true)
public enum RiskSignal {

    /** S1. Price under 60 % of the median of at least five comparables; under 70 %: mild; under 45 %: strong. */
    PRICE_BELOW_MARKET("S1", 25),

    /** S3. A phrase of the known scam scripts: one reason per rule, at most two counted. */
    SCAM_WORDING("S3", 20),

    /**
     * S4. A phone number, an address, a link or « WhatsApp » in the title or the description; more
     * when the seller asks to be reached only off the site.
     */
    CONTACT_IN_TEXT("S4", 15),

    /** S5. A new private account publishing fast, or an unverified dealer publishing a lot. */
    BURST_PUBLISHING("S5", 20),

    /** S7. Mileage, year, condition or power that cannot all be true. Typo-prone: low weight. */
    IMPOSSIBLE_VALUES("S7", 10),

    /** S8. The seller lost a listing to a fraud decision, or had two reports upheld in 90 days. */
    SELLER_HISTORY("S8", 25);

    /** S1's weight when the price is under {@link ListingRiskScorer#MILD_RATIO}, not under {@link ListingRiskScorer#LOW_RATIO}. */
    static final int MILD_PRICE_WEIGHT = 15;

    /** S1's weight when the price is under {@link ListingRiskScorer#STRONG_RATIO}. */
    static final int STRONG_PRICE_WEIGHT = 40;

    /** S4's weight when the seller asks to be reached only off the site (« uniquement par mail »). */
    static final int OFF_SITE_ONLY_WEIGHT = 25;

    /** S3 counts at most this much, whatever the number of rules found. */
    static final int WORDING_CAP = 40;

    private final String label;
    private final int weight;

    RiskSignal(String label, int weight) {
        this.label = label;
        this.weight = weight;
    }

    /** « S1 »… as the plan numbers them. */
    public String label() {
        return label;
    }

    public int weight() {
        return weight;
    }
}
