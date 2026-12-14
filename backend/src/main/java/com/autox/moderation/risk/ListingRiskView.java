package com.autox.moderation.risk;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * A listing's risk as a moderator reads it: the score, whether it is flagged, and each reason in
 * a sentence that says what was found and what it was compared with.
 *
 * @param score      the sum of the reasons' weights, at most 100
 * @param flagged    true from a score of 30: the listing is read first in the queue
 * @param reasons    strongest first; empty when nothing was found
 * @param computedAt when the listing was last scored
 */
public record ListingRiskView(int score, boolean flagged, List<Reason> reasons, Instant computedAt) {

    /**
     * One reason.
     *
     * @param signal the signal that found it
     * @param code   the plan's number for it: « S1 »
     * @param weight what it adds to the score
     * @param text   the moderator's sentence: « Prix à 41 % de la médiane de 12 annonces comparables (12 900 €) »
     * @param phrase the words found, as the seller wrote them, for the description to highlight; null
     *               when the signal is not about wording
     */
    @Schema(name = "ListingRiskReason")
    public record Reason(RiskSignal signal, String code, int weight, String text, String phrase) {
    }
}
