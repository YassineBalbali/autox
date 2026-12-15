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
     * @param phrase   the words found, as the seller wrote them, for the description to highlight; null
     *                 when the signal is not about wording
     * @param photo    for a copied photo (S2): ours beside the earlier one; null otherwise
     * @param accounts for a shared contact (S6): the other accounts, at most five; empty otherwise
     */
    @Schema(name = "ListingRiskReason")
    public record Reason(RiskSignal signal, String code, int weight, String text, String phrase,
                         PhotoEvidence photo,
                         @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<SharedAccount> accounts) {
    }

    /**
     * A copied photo, for the moderator to compare by eye.
     *
     * @param ourUrl         this listing's photo, small; null once it is gone
     * @param theirUrl       the earlier photo, small; null once its listing is gone (only the hash is kept)
     * @param theirListingId the listing the earlier photo belongs to
     * @param theirTitle     its title; null once it is gone
     * @param theirListingGone true when that listing was deleted or purged
     * @param distance       bits apart out of 64; 0 is the same file
     */
    @Schema(name = "ListingRiskPhotoEvidence")
    public record PhotoEvidence(String ourUrl, String theirUrl,
                                @Schema(requiredMode = Schema.RequiredMode.REQUIRED) java.util.UUID theirListingId,
                                String theirTitle,
                                @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean theirListingGone,
                                @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int distance) {
    }

    /**
     * Another account with the same phone or e-mail. The contact itself is never shown: only its
     * keyed digest is stored.
     *
     * @param userId      the account
     * @param displayName its public name; null once deleted
     * @param suspended   suspended, or deleted while suspended
     * @param deleted     the account was deleted
     */
    @Schema(name = "ListingRiskSharedAccount")
    public record SharedAccount(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) java.util.UUID userId,
                                String displayName,
                                @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean suspended,
                                @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean deleted) {
    }
}
