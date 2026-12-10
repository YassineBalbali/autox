-- AutoX V35: statements of reasons (DSA Art. 17) and the reporters' acknowledgements (Art. 16).
--
-- Every restriction a moderator imposes (a listing refused or taken down, a message hidden, an
-- account suspended, a dealer page hidden) produces one statement: what was done, on what
-- facts, what triggered it, under which rule, and how to contest it. The person concerned gets it
-- by e-mail and finds it in their account. The row keeps the text as it was sent.
--
-- Its fields follow the EU transparency database's statement (decision, ground, category, source,
-- automated detection/decision, dates), so the decisions can be exported in that format later.
-- AutoX is assumed a small enterprise and sends nothing there for now (decision D10).

CREATE TABLE statement_of_reasons (
    id                   UUID         PRIMARY KEY,
    -- Who it is addressed to: the seller, the sender of the message, the account holder.
    user_id              UUID         NOT NULL REFERENCES app_user (id),
    restriction          VARCHAR(24)  NOT NULL,
    -- The listing, the message, or the account (for a suspension or a hidden dealer page).
    subject_id           UUID         NOT NULL,
    -- What the restriction was about, in words, as it stood: a listing's title, a message's date
    -- and conversation. The listing can change or go; the statement says what was decided on.
    subject_label        VARCHAR(300),
    -- ModerationReason or MessageReportReason by name; null for an account (its facts say why).
    reason_code          VARCHAR(40),
    -- The texts as sent, so the statement reads tomorrow as it read the day it was sent:
    -- what was done, the reason in words, what triggered the decision.
    summary_text         TEXT         NOT NULL,
    reason_label         VARCHAR(200),
    trigger_text         TEXT         NOT NULL,
    -- What the moderator chose to tell the person, in their words. Never the internal note.
    facts                TEXT,
    -- CONTRACTUAL: against the terms of use; ILLEGAL: against the law (from M2's notices).
    ground               VARCHAR(16)  NOT NULL DEFAULT 'CONTRACTUAL',
    -- The rule, as written to the person: the article of the terms and its sentence.
    rule_text            TEXT         NOT NULL,
    source               VARCHAR(24)  NOT NULL,
    automated_detection  BOOLEAN      NOT NULL DEFAULT false,
    automated_decision   BOOLEAN      NOT NULL DEFAULT false,
    -- The first report that led to the decision, when one did: the time to decide is measured from it.
    notice_received_at   TIMESTAMPTZ,
    decided_at           TIMESTAMPTZ  NOT NULL,
    -- Undone: the listing reinstated, the account reactivated, the page put back.
    reversed_at          TIMESTAMPTZ,
    CONSTRAINT ck_sor_restriction CHECK (restriction IN
        ('LISTING_REJECTED', 'LISTING_REMOVED', 'MESSAGE_HIDDEN', 'ACCOUNT_SUSPENDED', 'DEALER_PAGE_HIDDEN')),
    CONSTRAINT ck_sor_ground CHECK (ground IN ('CONTRACTUAL', 'ILLEGAL')),
    CONSTRAINT ck_sor_source CHECK (source IN
        ('USER_NOTICE', 'TRUSTED_FLAGGER', 'AUTOMATED_DETECTION', 'OWN_INITIATIVE', 'AUTHORITY_ORDER')),
    CONSTRAINT ck_sor_notice CHECK (source <> 'USER_NOTICE' OR notice_received_at IS NOT NULL),
    CONSTRAINT ck_sor_facts CHECK (facts IS NULL OR length(facts) <= 2000),
    CONSTRAINT ck_sor_reversed CHECK (reversed_at IS NULL OR reversed_at >= decided_at)
);

CREATE INDEX ix_sor_user ON statement_of_reasons (user_id, decided_at DESC);
CREATE INDEX ix_sor_subject ON statement_of_reasons (subject_id) WHERE reversed_at IS NULL;
CREATE INDEX ix_sor_decided ON statement_of_reasons (decided_at);

COMMENT ON TABLE statement_of_reasons IS
    'DSA Art. 17: one row per restriction, as sent to the person concerned. Deleted with the account, or 12 months after the decision.';

-- ---- the listing decisions' log: what triggered each one --------------------------------
ALTER TABLE moderation_action ADD COLUMN source VARCHAR(24) NOT NULL DEFAULT 'OWN_INITIATIVE';
ALTER TABLE moderation_action ADD COLUMN notice_received_at TIMESTAMPTZ;
ALTER TABLE moderation_action ADD CONSTRAINT ck_moderation_source CHECK (source IN
    ('USER_NOTICE', 'TRUSTED_FLAGGER', 'AUTOMATED_DETECTION', 'OWN_INITIATIVE', 'AUTHORITY_ORDER'));
COMMENT ON COLUMN moderation_action.source IS
    'What led to the decision: a report (USER_NOTICE), a moderator''s own review (OWN_INITIATIVE), etc.';

-- ---- the e-mails ---------------------------------------------------------------------------
ALTER TABLE outbox_email DROP CONSTRAINT ck_outbox_email_type;
ALTER TABLE outbox_email ADD CONSTRAINT ck_outbox_email_type CHECK (email_type IN
    ('PASSWORD_RESET', 'EMAIL_VERIFICATION', 'NEW_MESSAGE', 'SAVED_SEARCH_DIGEST', 'ACCOUNT_DELETED',
     'PRO_APPROVED', 'PRO_REJECTED', 'STATEMENT_OF_REASONS', 'REPORT_RECEIVED', 'REPORT_OUTCOME'));
