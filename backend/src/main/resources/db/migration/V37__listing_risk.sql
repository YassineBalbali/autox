-- Trust & safety M3: detection v1. docs/trust-safety-plan.md §1.
--
-- One row per scored listing: the score (the sum of the signals' weights, at most 100) and the
-- reasons behind it, codes with their parameters, so the moderator reads what was found and
-- what it was compared with. Recomputed at each publication and each edit of a published
-- listing; flag-only in this version: a score changes the order of the moderation queue and
-- nothing a visitor or the seller sees.

CREATE TABLE listing_risk (
    listing_id  UUID        PRIMARY KEY REFERENCES listing (id) ON DELETE CASCADE,
    score       SMALLINT    NOT NULL,
    -- [{"code": "PRICE_BELOW_MARKET", "weight": 25, "params": {...}}, ...]
    reasons     JSONB       NOT NULL,
    computed_at TIMESTAMPTZ NOT NULL,
    -- The rules' version (ListingRiskScorer.VERSION): a score from older rules can be told apart.
    version     SMALLINT    NOT NULL,
    CONSTRAINT ck_listing_risk_score CHECK (score BETWEEN 0 AND 100),
    CONSTRAINT ck_listing_risk_reasons CHECK (jsonb_typeof(reasons) = 'array')
);

-- The queue reads the flagged ones first.
CREATE INDEX ix_listing_risk_flagged ON listing_risk (score) WHERE score >= 30;
