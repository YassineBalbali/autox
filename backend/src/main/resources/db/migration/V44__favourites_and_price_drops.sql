-- Favourites on the account, and price-drop alerts (docs/features-plan.md, section 5; features M3).
--
-- favourite: which listings a signed-in person follows, when, and at what price. The price is the
-- listing's own when saved (or the device's copy, merged at sign-in), in minor units, as listing
-- prices are. alerted_price_amount is the lowest price already alerted: a drop counts only below
-- it, so raising a price and lowering it back triggers nothing. Sellers never see these rows.
CREATE TABLE favourite (
    user_id              uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    -- A listing is hard-deleted 30 days after its deletion (DataRetentionSweeper): its favourites go with it.
    listing_id           uuid        NOT NULL REFERENCES listing (id) ON DELETE CASCADE,
    saved_at             timestamptz NOT NULL DEFAULT now(),
    saved_price_amount   bigint      NOT NULL,
    saved_currency_code  varchar(3)  NOT NULL,
    alerted_price_amount bigint,
    alerted_at           timestamptz,
    PRIMARY KEY (user_id, listing_id),
    CONSTRAINT ck_favourite_saved_price CHECK (saved_price_amount >= 0),
    CONSTRAINT ck_favourite_alerted_price CHECK (alerted_price_amount IS NULL OR alerted_price_amount >= 0)
);
CREATE INDEX ix_favourite_listing ON favourite (listing_id);
CREATE INDEX ix_favourite_user_saved ON favourite (user_id, saved_at DESC);

-- The two price-drop switches: the phone on by default, the e-mail off until asked for (D11).
ALTER TABLE notification_setting
    ADD COLUMN price_drop_push  boolean NOT NULL DEFAULT true,
    ADD COLUMN price_drop_email boolean NOT NULL DEFAULT false;

ALTER TABLE outbox_push DROP CONSTRAINT ck_outbox_push_kind;
ALTER TABLE outbox_push ADD CONSTRAINT ck_outbox_push_kind CHECK (kind IN ('MESSAGE', 'PRICE_DROP'));

-- The opt-in daily e-mail of price drops on favourites (D11).
ALTER TABLE outbox_email DROP CONSTRAINT ck_outbox_email_type;
ALTER TABLE outbox_email ADD CONSTRAINT ck_outbox_email_type CHECK (email_type IN
    ('PASSWORD_RESET', 'EMAIL_VERIFICATION', 'NEW_MESSAGE', 'SAVED_SEARCH_DIGEST', 'ACCOUNT_DELETED',
     'PRO_APPROVED', 'PRO_REJECTED', 'STATEMENT_OF_REASONS', 'REPORT_RECEIVED', 'REPORT_OUTCOME',
     'NOTICE_CONFIRMATION', 'APPEAL_DECIDED', 'HELD_LISTINGS_ALERT', 'EMAIL_BUDGET_ALERT', 'PRICE_DROP_DIGEST'));
