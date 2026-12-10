-- AutoX V33: « Pro vérifié par AutoX », and the dealer's address on their page.
--
-- A professional account starts unverified. An administrator looks the SIRET up in the public
-- register and approves or rejects it; only an approved professional shows the badge. Changing the
-- SIRET or the company name sends an approved (or rejected) account back to the queue.
--
-- Every decision is kept in pro_verification_decision, with what was approved: not in
-- admin_user_action, which the retention job empties after a year (V27), while a badge granted
-- two years ago is still on show and has to be traceable.

-- ---- where a professional stands ---------------------------------------------------------
ALTER TABLE pro_profile ADD COLUMN verification_status VARCHAR(16) NOT NULL DEFAULT 'PENDING';
-- When the account entered the queue: registration, or the change that sent it back. The queue's order.
ALTER TABLE pro_profile ADD COLUMN verification_requested_at TIMESTAMPTZ;
ALTER TABLE pro_profile ADD COLUMN verification_decided_at TIMESTAMPTZ;
-- A rejection's reason, as the professional was told it. Null otherwise.
ALTER TABLE pro_profile ADD COLUMN verification_reason TEXT;

-- The professionals already here have been checked by nobody: they start in the queue, oldest first.
UPDATE pro_profile SET verification_requested_at = created_at;
ALTER TABLE pro_profile ALTER COLUMN verification_requested_at SET NOT NULL;
ALTER TABLE pro_profile ALTER COLUMN verification_requested_at SET DEFAULT now();

ALTER TABLE pro_profile ADD CONSTRAINT ck_pro_profile_verification_status
    CHECK (verification_status IN ('PENDING', 'APPROVED', 'REJECTED'));
ALTER TABLE pro_profile ADD CONSTRAINT ck_pro_profile_verification_decided
    CHECK ((verification_status = 'PENDING') = (verification_decided_at IS NULL));
ALTER TABLE pro_profile ADD CONSTRAINT ck_pro_profile_verification_reason
    CHECK ((verification_status = 'REJECTED') = (verification_reason IS NOT NULL)
           AND (verification_reason IS NULL OR length(verification_reason) <= 1000));

CREATE INDEX ix_pro_profile_verification_queue ON pro_profile (verification_requested_at, user_id)
    WHERE verification_status = 'PENDING';

-- ---- the log of decisions ----------------------------------------------------------------
-- One row per decision, and one per return to the queue (admin_id null: the professional changed
-- their SIRET or company name). What was decided on is copied: the profile can change afterwards.
-- Kept while the account exists, erased with it like the company profile.
CREATE TABLE pro_verification_decision (
    id                  UUID         PRIMARY KEY,
    pro_user_id         UUID         NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    admin_id            UUID,
    admin_email         VARCHAR(255),
    decision            VARCHAR(16)  NOT NULL,
    reason              TEXT,
    company_name        VARCHAR(160) NOT NULL,
    registration_number VARCHAR(40),
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_pro_verification_decision        CHECK (decision IN ('APPROVED', 'REJECTED', 'PENDING')),
    CONSTRAINT ck_pro_verification_decision_admin  CHECK ((decision = 'PENDING') = (admin_id IS NULL)),
    CONSTRAINT ck_pro_verification_decision_reason CHECK ((decision <> 'REJECTED' OR reason IS NOT NULL)
                                                          AND (reason IS NULL OR length(reason) <= 1000))
);

CREATE INDEX ix_pro_verification_decision_pro ON pro_verification_decision (pro_user_id, created_at DESC);

CREATE FUNCTION pro_verification_decision_is_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    -- A deleted account's rows go with it; nothing else removes one.
    IF TG_OP = 'DELETE' AND NOT EXISTS (SELECT 1 FROM app_user WHERE id = OLD.pro_user_id AND deleted_at IS NULL) THEN
        RETURN OLD;
    END IF;
    -- An administrator who deletes their account: their address is cleared, as in admin_user_action (V26).
    IF TG_OP = 'UPDATE' AND NEW.admin_email IS NULL
       AND (NEW.id, NEW.pro_user_id, NEW.decision, NEW.created_at) = (OLD.id, OLD.pro_user_id, OLD.decision, OLD.created_at)
       AND NEW.admin_id IS NOT DISTINCT FROM OLD.admin_id
       AND NEW.reason IS NOT DISTINCT FROM OLD.reason
       AND NEW.company_name = OLD.company_name
       AND NEW.registration_number IS NOT DISTINCT FROM OLD.registration_number THEN
        RETURN NEW;
    END IF;
    RAISE EXCEPTION 'pro_verification_decision is append-only';
END;
$$;

CREATE TRIGGER tr_pro_verification_decision_append_only BEFORE UPDATE OR DELETE ON pro_verification_decision
    FOR EACH ROW EXECUTE FUNCTION pro_verification_decision_is_append_only();

COMMENT ON TABLE pro_verification_decision IS
    'Append-only log of « Pro vérifié » decisions, with the SIRET and company name decided on. Erased only with the account.';

-- ---- the two e-mails a decision sends ------------------------------------------------------
ALTER TABLE outbox_email DROP CONSTRAINT ck_outbox_email_type;
ALTER TABLE outbox_email ADD CONSTRAINT ck_outbox_email_type CHECK (email_type IN
    ('PASSWORD_RESET', 'EMAIL_VERIFICATION', 'NEW_MESSAGE', 'SAVED_SEARCH_DIGEST', 'ACCOUNT_DELETED',
     'PRO_APPROVED', 'PRO_REJECTED'));

-- ---- the establishment's address on the dealer page -----------------------------------------
-- Off unless the dealer turns it on: a sole trader's establishment can be their home.
ALTER TABLE pro_profile ADD COLUMN show_address BOOLEAN NOT NULL DEFAULT false;

COMMENT ON COLUMN pro_profile.verification_status IS
    'PENDING until an administrator approves or rejects; only APPROVED shows « Pro vérifié par AutoX ».';
COMMENT ON COLUMN pro_profile.show_address IS
    'Whether address_line1/2 appear on the public dealer page and directions use them. Off by default.';
