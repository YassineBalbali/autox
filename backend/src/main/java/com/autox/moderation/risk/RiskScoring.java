package com.autox.moderation.risk;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Scores a listing once its publication or its edit has committed: the scorer then reads what
 * buyers read, and the seller's other publications of the same day.
 *
 * <p>Flag only, and never in the seller's way: the seller's request has already succeeded when
 * this runs, and a failure here is logged, not thrown. A listing left unscored stays in the queue
 * in its date order, as every listing did before detection.
 */
@Component
public class RiskScoring {

    private static final Logger log = LoggerFactory.getLogger(RiskScoring.class);

    private final ListingRiskScorer scorer;
    private final TransactionTemplate separately;

    public RiskScoring(ListingRiskScorer scorer, PlatformTransactionManager transactions) {
        this.scorer = scorer;
        this.separately = new TransactionTemplate(transactions);
        // After commit the seller's transaction is over: the score is written in one of its own.
        this.separately.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(ListingToScore event) {
        try {
            separately.executeWithoutResult(status -> scorer.score(event.listingId()).ifPresent(assessment -> {
                logIfFlagged(assessment);
                if (assessment.has(RiskSignal.BURST_PUBLISHING)) {
                    // The burst is the seller's: the listings before this one belong to it too.
                    scorer.burstSiblings(assessment.listingId())
                            .forEach(sibling -> scorer.score(sibling).ifPresent(this::logIfFlagged));
                }
            }));
        } catch (RuntimeException e) {
            log.warn("Listing {} could not be scored", event.listingId(), e);
        }
    }

    private void logIfFlagged(ListingRiskScorer.Assessment assessment) {
        if (assessment.flagged()) {
            log.info("Listing {} flagged by detection: score {} ({})", assessment.listingId(), assessment.score(),
                    assessment.reasons().stream().map(reason -> reason.signal().label()).toList());
        }
    }
}
