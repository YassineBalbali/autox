-- AutoX V42: trust & safety M6. Repeat offenders and reporters' misuse (DSA Art. 23, decision D11),
-- trusted flaggers (Art. 22, readiness only), the yearly transparency figures (decision D9).
--
-- Nothing here decides anything on its own. The queue suggests a warning, a suspension or putting
-- someone's reports at the bottom; a moderator applies it or dismisses it, and the person receives a
-- statement of reasons they can contest, as for any restriction.

-- ---- statements: three new restrictions, and an end for the ones that have one ----------------
-- ACCOUNT_WARNED: a seller warned after repeated refusals or removals (the ladder's first step).
-- REPORTER_WARNED: someone whose reports are mostly unfounded, warned.
-- REPORTS_DEPRIORITISED: their reports examined after the others for 90 days (Art. 23(2)); not a ban.
ALTER TABLE statement_of_reasons ALTER COLUMN restriction TYPE VARCHAR(32);
ALTER TABLE statement_of_reasons DROP CONSTRAINT ck_sor_restriction;
ALTER TABLE statement_of_reasons ADD CONSTRAINT ck_sor_restriction CHECK (restriction IN
    ('LISTING_REJECTED', 'LISTING_REMOVED', 'LISTING_HELD', 'MESSAGE_HIDDEN', 'ACCOUNT_SUSPENDED',
     'DEALER_PAGE_HIDDEN', 'ACCOUNT_WARNED', 'REPORTER_WARNED', 'REPORTS_DEPRIORITISED'));

-- When a time-limited restriction ends: a 30-day suspension, 90 days of reports at the bottom. Null:
-- no end (a suspension without one, a warning, a listing decision).
ALTER TABLE statement_of_reasons ADD COLUMN ends_at TIMESTAMPTZ;
ALTER TABLE statement_of_reasons ADD CONSTRAINT ck_sor_ends CHECK (ends_at IS NULL OR ends_at > decided_at);
COMMENT ON COLUMN statement_of_reasons.ends_at IS
    'End of a time-limited restriction (a 30-day suspension, reports deprioritised for 90 days); null when it has none.';

CREATE INDEX ix_sor_account_steps ON statement_of_reasons (user_id, decided_at DESC)
    WHERE restriction IN ('ACCOUNT_WARNED', 'ACCOUNT_SUSPENDED', 'REPORTER_WARNED', 'REPORTS_DEPRIORITISED');

-- ---- a suggestion a moderator chose not to follow --------------------------------------------
-- The suggestions themselves are computed from the log each time; only « Ne rien faire » is stored,
-- so the same suggestion does not come back until something new happens (a later removal, a later
-- dismissed report).
CREATE TABLE account_suggestion_dismissal (
    id            UUID         PRIMARY KEY,
    user_id       UUID         NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    step          VARCHAR(24)  NOT NULL,
    dismissed_by  UUID         NOT NULL REFERENCES app_user (id),
    dismissed_at  TIMESTAMPTZ  NOT NULL,
    note          VARCHAR(500),
    CONSTRAINT ck_suggestion_step CHECK (step IN
        ('WARN', 'SUSPEND_30_DAYS', 'SUSPEND_PERMANENTLY', 'WARN_REPORTER', 'DEPRIORITISE_REPORTS'))
);
CREATE INDEX ix_suggestion_dismissal_user ON account_suggestion_dismissal (user_id, step, dismissed_at DESC);
COMMENT ON TABLE account_suggestion_dismissal IS
    'A repeat-offender or reporter-misuse suggestion a moderator dismissed. Deleted with the account, or after 12 months.';

-- ---- trusted flaggers (Art. 22): readiness only ----------------------------------------------
ALTER TABLE app_user ADD COLUMN trusted_flagger BOOLEAN NOT NULL DEFAULT false;
COMMENT ON COLUMN app_user.trusted_flagger IS
    'An organisation designated trusted flagger by a Digital Services Coordinator: its reports go first, with a badge. Set by an administrator.';

-- Whether a report came from a trusted flagger, as it was when the report was made: the flag can be
-- withdrawn later, the report's place in the queue and in the yearly figures stay what they were.
ALTER TABLE listing_report ADD COLUMN trusted_flagger BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE message_report ADD COLUMN trusted_flagger BOOLEAN NOT NULL DEFAULT false;

ALTER TABLE admin_user_action ALTER COLUMN action TYPE VARCHAR(24);
ALTER TABLE admin_user_action DROP CONSTRAINT ck_admin_user_action;
ALTER TABLE admin_user_action ADD CONSTRAINT ck_admin_user_action
    CHECK (action IN ('SUSPEND', 'REACTIVATE', 'CHANGE_ROLE', 'HIDE_DEALER_PAGE', 'SHOW_DEALER_PAGE',
                      'GRANT_TRUSTED_FLAGGER', 'REVOKE_TRUSTED_FLAGGER'));

-- ---- detection's flags and holds, kept for the yearly figures --------------------------------
-- listing_risk holds a listing's latest score only; a flag later scored away, or a hold decided,
-- leaves nothing there. One row each time a listing crosses the flag, or is held.
CREATE TABLE detection_event (
    id          BIGSERIAL    PRIMARY KEY,
    -- No foreign key: the figures outlive a purged listing. Nothing personal.
    listing_id  UUID         NOT NULL,
    kind        VARCHAR(8)   NOT NULL,
    score       SMALLINT     NOT NULL,
    at          TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_detection_event_kind CHECK (kind IN ('FLAGGED', 'HELD'))
);
CREATE INDEX ix_detection_event_at ON detection_event (at);
COMMENT ON TABLE detection_event IS
    'A listing flagged (score at or above 30) or held by detection, for the transparency figures. Kept two years.';

-- What existed before: today's flags and holds.
INSERT INTO detection_event (listing_id, kind, score, at)
SELECT listing_id, 'FLAGGED', score, computed_at FROM listing_risk WHERE score >= 30;
INSERT INTO detection_event (listing_id, kind, score, at)
SELECT l.id, 'HELD', coalesce(r.score, 0), l.held_at
  FROM listing l LEFT JOIN listing_risk r ON r.listing_id = l.id
 WHERE l.status = 'PENDING_REVIEW' AND l.held_at IS NOT NULL;

-- ---- the yearly transparency figures, frozen once the year is over --------------------------
-- The log they come from is kept 12 months (statements, notices from people not signed in), so a
-- year's figures are computed and stored as it ends, before the retention sweep reaches its rows.
CREATE TABLE transparency_report (
    year         SMALLINT     PRIMARY KEY,
    figures      JSONB        NOT NULL,
    computed_at  TIMESTAMPTZ  NOT NULL,
    -- False while the year runs (refreshed daily); true once it is over and frozen.
    final        BOOLEAN      NOT NULL DEFAULT false
);
COMMENT ON TABLE transparency_report IS
    'Aggregate moderation figures per calendar year (Paris time), as published on the « Transparence » page. Nothing personal.';

-- ---- the e-mail budget alert (decision D8) ---------------------------------------------------
ALTER TABLE outbox_email DROP CONSTRAINT ck_outbox_email_type;
ALTER TABLE outbox_email ADD CONSTRAINT ck_outbox_email_type CHECK (email_type IN
    ('PASSWORD_RESET', 'EMAIL_VERIFICATION', 'NEW_MESSAGE', 'SAVED_SEARCH_DIGEST', 'ACCOUNT_DELETED',
     'PRO_APPROVED', 'PRO_REJECTED', 'STATEMENT_OF_REASONS', 'REPORT_RECEIVED', 'REPORT_OUTCOME',
     'NOTICE_CONFIRMATION', 'APPEAL_DECIDED', 'HELD_LISTINGS_ALERT', 'EMAIL_BUDGET_ALERT'));
