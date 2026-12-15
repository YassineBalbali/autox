-- AutoX V40: holding before publication (trust & safety M5, decisions D1 and D3).
--
-- A listing whose detection score is 60 or more, or that carries a copied photo with a bait price,
-- or whose seller shares a phone or e-mail with a suspended account, is held: PENDING_REVIEW, off
-- the site, « en cours de vérification » for its seller, until a moderator decides. No automatic
-- publication. At 24 hours the seller receives a statement of reasons and the administrators an
-- alert e-mail.
--
-- PENDING_REVIEW was reserved in ck_listing_status since V3 for exactly this; no change there.

-- When the listing was held; null whenever it is not held.
ALTER TABLE listing ADD COLUMN held_at TIMESTAMPTZ;
-- When the 24-hour statement and alert went for this hold. A later hold has a later held_at.
ALTER TABLE listing ADD COLUMN hold_notified_at TIMESTAMPTZ;
ALTER TABLE listing ADD CONSTRAINT ck_listing_held CHECK ((status = 'PENDING_REVIEW') = (held_at IS NOT NULL));

CREATE INDEX ix_listing_held ON listing (held_at) WHERE status = 'PENDING_REVIEW';

COMMENT ON COLUMN listing.held_at IS
    'Held before publication by detection (M5) since this time; set exactly while the status is PENDING_REVIEW.';

-- The statement a seller receives when a hold passes 24 hours.
ALTER TABLE statement_of_reasons DROP CONSTRAINT ck_sor_restriction;
ALTER TABLE statement_of_reasons ADD CONSTRAINT ck_sor_restriction CHECK (restriction IN
    ('LISTING_REJECTED', 'LISTING_REMOVED', 'LISTING_HELD', 'MESSAGE_HIDDEN', 'ACCOUNT_SUSPENDED',
     'DEALER_PAGE_HIDDEN'));

-- The administrators' alert, at the same time.
ALTER TABLE outbox_email DROP CONSTRAINT ck_outbox_email_type;
ALTER TABLE outbox_email ADD CONSTRAINT ck_outbox_email_type CHECK (email_type IN
    ('PASSWORD_RESET', 'EMAIL_VERIFICATION', 'NEW_MESSAGE', 'SAVED_SEARCH_DIGEST', 'ACCOUNT_DELETED',
     'PRO_APPROVED', 'PRO_REJECTED', 'STATEMENT_OF_REASONS', 'REPORT_RECEIVED', 'REPORT_OUTCOME',
     'NOTICE_CONFIRMATION', 'APPEAL_DECIDED', 'HELD_LISTINGS_ALERT'));
