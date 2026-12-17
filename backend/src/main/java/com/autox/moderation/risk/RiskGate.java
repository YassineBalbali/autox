package com.autox.moderation.risk;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

/**
 * Detection at publication, inside the seller's transaction, so that a listing it holds is never
 * online, not even for the instant between a commit and a later check (decision D1).
 *
 * <p>The listing is scored in a savepoint: a failure rolls back the scoring alone, is logged, and the
 * publication goes ahead unscored (scored again once it commits, by {@link RiskScoring}). Detection
 * never stands in the seller's way by failing.
 *
 * <p>The savepoint is plain JDBC, on the connection the seller's transaction holds: Hibernate's
 * transaction manager refuses {@code PROPAGATION_NESTED}. Scoring writes through JDBC only
 * ({@code listing_risk}, {@code contact_fingerprint}), so rolling back to the savepoint undoes all
 * of it; the listing itself was flushed before.
 */
@Component
public class RiskGate {

    private static final Logger log = LoggerFactory.getLogger(RiskGate.class);

    /** From this score a listing is held before publication (decision D2). */
    public static final int HOLD_AT = 60;

    private final ListingRiskScorer scorer;
    private final DataSource dataSource;

    public RiskGate(ListingRiskScorer scorer, DataSource dataSource) {
        this.scorer = scorer;
        this.dataSource = dataSource;
    }

    /**
     * Whether detection holds a listing with this assessment (decision D1): a score of
     * {@value #HOLD_AT} or more; a copied photo with a bait price (S2 with S1 under 60 % of the
     * market, not the mild step); or a contact detail shared with a suspended account (S6, strong).
     */
    public static boolean holds(ListingRiskScorer.Assessment assessment) {
        boolean baitPrice = assessment.reasons().stream()
                .anyMatch(reason -> reason.signal() == RiskSignal.PRICE_BELOW_MARKET
                        && reason.weight() >= RiskSignal.PRICE_BELOW_MARKET.weight());
        boolean returningSuspended = assessment.reasons().stream()
                .anyMatch(reason -> reason.signal() == RiskSignal.SHARED_CONTACT
                        && reason.weight() >= RiskSignal.STRONG_SHARED_CONTACT_WEIGHT);
        return assessment.score() >= HOLD_AT
                || (assessment.has(RiskSignal.PHOTO_REUSED) && baitPrice)
                || returningSuspended;
    }

    /** The listing was held on this assessment: kept for the yearly figures. */
    public void recordHold(UUID listingId, ListingRiskScorer.Assessment assessment) {
        scorer.recordHold(listingId, assessment.score());
    }

    /** Scores the listing as it stands in the current transaction. Empty when scoring failed. */
    public Optional<ListingRiskScorer.Assessment> screen(UUID listingId) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        Savepoint savepoint;
        try {
            savepoint = connection.setSavepoint();
        } catch (SQLException e) {
            log.warn("Listing {}: no savepoint, so it is published unscored", listingId, e);
            return Optional.empty();
        }
        try {
            Optional<ListingRiskScorer.Assessment> assessment = scorer.scoreInCurrentTransaction(listingId);
            connection.releaseSavepoint(savepoint);
            return assessment;
        } catch (RuntimeException | SQLException e) {
            try {
                connection.rollback(savepoint);
            } catch (SQLException rollback) {
                e.addSuppressed(rollback);
            }
            log.warn("Listing {} could not be scored at publication; it is published unscored", listingId, e);
            return Optional.empty();
        }
    }
}
