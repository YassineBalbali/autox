-- Trust & safety M2: notices from anyone (DSA Art. 16), the extended reasons, and the internal
-- complaint-handling system (Art. 20). docs/trust-safety-plan.md §2.1, §2.3.

-- ---- notices: the extended reasons, the good-faith statement, people not signed in -----------
ALTER TABLE listing_report DROP CONSTRAINT ck_listing_report_reason;
ALTER TABLE listing_report ADD CONSTRAINT ck_listing_report_reason CHECK (reason IN
    ('ILLEGAL_CONTENT', 'COUNTERFEIT', 'STOLEN_VEHICLE', 'SCAM', 'MISLEADING', 'INAPPROPRIATE', 'OTHER'));

-- A report from someone not signed in has no account: their name and the address they confirmed.
ALTER TABLE listing_report ALTER COLUMN reporter_id DROP NOT NULL;
ALTER TABLE listing_report ADD COLUMN reporter_name  VARCHAR(100);
ALTER TABLE listing_report ADD COLUMN reporter_email VARCHAR(255);
-- « Je déclare de bonne foi… » ticked. False on the reports filed before it was asked.
ALTER TABLE listing_report ADD COLUMN good_faith BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE listing_report ADD CONSTRAINT ck_listing_report_author CHECK (
    (reporter_id IS NOT NULL AND reporter_name IS NULL AND reporter_email IS NULL)
    OR (reporter_id IS NULL AND reporter_name IS NOT NULL AND reporter_email IS NOT NULL));
-- One report per address and listing, as one per account.
CREATE UNIQUE INDEX ux_listing_report_once_by_address ON listing_report (listing_id, lower(reporter_email))
    WHERE reporter_id IS NULL;
-- The retention job finds the notices from people not signed in by when they were decided.
CREATE INDEX ix_listing_report_anonymous_resolved ON listing_report (resolved_at)
    WHERE reporter_id IS NULL AND resolved_at IS NOT NULL;

-- A notice waits here until its author opens the link sent to their address; it reaches the
-- moderators then, as a listing_report. Unconfirmed, it is deleted when the link expires.
CREATE TABLE pending_notice (
    id             UUID         PRIMARY KEY,
    listing_id     UUID         NOT NULL REFERENCES listing (id) ON DELETE CASCADE,
    reporter_name  VARCHAR(100) NOT NULL,
    reporter_email VARCHAR(255) NOT NULL,
    reason         VARCHAR(20)  NOT NULL,
    note           VARCHAR(1000),
    -- SHA-256 of the token in the link, hex: the link itself is not stored.
    token_hash     CHAR(64)     NOT NULL UNIQUE,
    created_at     TIMESTAMPTZ  NOT NULL,
    expires_at     TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_pending_notice_reason CHECK (reason IN
        ('ILLEGAL_CONTENT', 'COUNTERFEIT', 'STOLEN_VEHICLE', 'SCAM', 'MISLEADING', 'INAPPROPRIATE', 'OTHER'))
);
CREATE INDEX ix_pending_notice_expires ON pending_notice (expires_at);

-- ---- contesting a report's outcome --------------------------------------------------------------
-- A dismissed report's author gets a link to contest it; its SHA-256 is kept with the report.
ALTER TABLE listing_report ADD COLUMN appeal_token_hash CHAR(64) UNIQUE;
ALTER TABLE message_report ADD COLUMN appeal_token_hash CHAR(64) UNIQUE;

-- Who took the decision a statement explains: an appeal goes to someone else where possible.
ALTER TABLE statement_of_reasons ADD COLUMN decided_by UUID REFERENCES app_user (id);

-- ---- the internal complaint-handling system -------------------------------------------------------
CREATE TABLE moderation_appeal (
    id                    UUID          PRIMARY KEY,
    -- What is contested: a statement of reasons (by the person it restricted), or a dismissed
    -- report (by its author). Exactly one.
    statement_id          UUID          REFERENCES statement_of_reasons (id) ON DELETE CASCADE,
    listing_report_id     UUID          REFERENCES listing_report (id) ON DELETE CASCADE,
    message_report_id     UUID          REFERENCES message_report (id) ON DELETE CASCADE,
    -- The person contesting: their account, or the address of a notice from someone not signed in.
    appellant_id          UUID          REFERENCES app_user (id),
    appellant_email       VARCHAR(255),
    text                  VARCHAR(4000) NOT NULL,
    created_at            TIMESTAMPTZ   NOT NULL,
    -- Who took the contested decision, when known.
    original_moderator_id UUID          REFERENCES app_user (id),
    decision              VARCHAR(8),
    reasons               VARCHAR(2000),
    decided_by            UUID          REFERENCES app_user (id),
    decided_at            TIMESTAMPTZ,
    -- Decided by the moderator who took the contested decision: allowed only when no other
    -- administrator could, and recorded (Art. 20(6)).
    same_moderator        BOOLEAN       NOT NULL DEFAULT FALSE,
    CONSTRAINT ck_appeal_subject CHECK (num_nonnulls(statement_id, listing_report_id, message_report_id) = 1),
    CONSTRAINT ck_appeal_appellant CHECK (num_nonnulls(appellant_id, appellant_email) = 1),
    CONSTRAINT ck_appeal_decision CHECK (decision IS NULL OR decision IN ('UPHELD', 'REVERSED')),
    CONSTRAINT ck_appeal_decided CHECK (
        (decision IS NULL AND reasons IS NULL AND decided_by IS NULL AND decided_at IS NULL)
        OR (decision IS NOT NULL AND reasons IS NOT NULL AND decided_by IS NOT NULL AND decided_at IS NOT NULL)),
    -- One appeal per decision.
    CONSTRAINT ux_appeal_statement UNIQUE (statement_id),
    CONSTRAINT ux_appeal_listing_report UNIQUE (listing_report_id),
    CONSTRAINT ux_appeal_message_report UNIQUE (message_report_id)
);
-- The administrators' list: open appeals, oldest first.
CREATE INDEX ix_appeal_open ON moderation_appeal (created_at) WHERE decision IS NULL;
-- The retention job: decided appeals by when they were decided.
CREATE INDEX ix_appeal_decided ON moderation_appeal (decided_at) WHERE decided_at IS NOT NULL;
CREATE INDEX ix_appeal_appellant ON moderation_appeal (appellant_id);

-- ---- e-mails and throttling --------------------------------------------------------------------
ALTER TABLE outbox_email DROP CONSTRAINT ck_outbox_email_type;
ALTER TABLE outbox_email ADD CONSTRAINT ck_outbox_email_type CHECK (email_type IN
    ('PASSWORD_RESET', 'EMAIL_VERIFICATION', 'NEW_MESSAGE', 'SAVED_SEARCH_DIGEST', 'ACCOUNT_DELETED',
     'PRO_APPROVED', 'PRO_REJECTED', 'STATEMENT_OF_REASONS', 'REPORT_RECEIVED', 'REPORT_OUTCOME',
     'NOTICE_CONFIRMATION', 'APPEAL_DECIDED'));

ALTER TABLE throttle_counter DROP CONSTRAINT ck_throttle_scope;
ALTER TABLE throttle_counter ADD CONSTRAINT ck_throttle_scope CHECK (scope IN
    ('ACCOUNT', 'IP', 'PUBLIC_READ', 'PASSWORD_RESET', 'PASSWORD_RESET_IP', 'REGISTRATION_IP',
     'MESSAGE_SEND', 'CONVERSATION_START', 'SEARCH_INTERPRET', 'EMAIL_VERIFICATION',
     'DATA_EXPORT', 'LISTING_REPORT',
     'ASSISTANT_ADDRESS', 'ASSISTANT_ANON_DAY', 'ASSISTANT_ACCOUNT_DAY',
     'NOTICE_IP', 'APPEAL'));
