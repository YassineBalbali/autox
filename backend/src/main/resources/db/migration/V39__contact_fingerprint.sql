-- AutoX V39: S6, contact details shared across accounts (trust & safety M5, docs/trust-safety-plan.md §1.1).
--
-- A keyed hash (HMAC-SHA256, the key in AUTOX_CONTACT_KEY) of each account's normalised phone
-- numbers and e-mail address: never the clear value. Two accounts with the same digest share the
-- detail. Against a suspended account the signal is strong: the scammer is back under a new name.
--
-- Kept while the account exists. When a suspended account is deleted, its digests stay 12 months
-- (decision D4), so that it cannot come back by deleting itself; any other account's go with it.

CREATE TABLE contact_fingerprint (
    user_id            UUID         NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    kind               VARCHAR(8)   NOT NULL,
    digest             BYTEA        NOT NULL,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- Set when a suspended account is deleted: the digest is kept 12 months from then.
    account_deleted_at TIMESTAMPTZ,
    PRIMARY KEY (user_id, kind, digest),
    CONSTRAINT ck_contact_fingerprint_kind CHECK (kind IN ('PHONE', 'EMAIL')),
    CONSTRAINT ck_contact_fingerprint_digest CHECK (length(digest) = 32)
);

CREATE INDEX ix_contact_fingerprint_digest ON contact_fingerprint (digest);

COMMENT ON TABLE contact_fingerprint IS
    'S6: keyed hashes of each account''s normalised phones and e-mail, never the values. A suspended account''s are kept 12 months after its deletion (D4); others go with the account.';
