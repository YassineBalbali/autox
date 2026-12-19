-- Push notifications for new messages (docs/features-plan.md, section 4; features M2).
--
-- push_device: one row per signed-in phone that allowed notifications. The token is FCM's
-- registration token, a credential for sending to that phone: it is never exported or logged.
-- Rows go at sign-out, when FCM reports the token dead, after 60 days without the app opened
-- signed in (DataRetentionSweeper), and with the account (AccountDeletionService).
CREATE TABLE push_device (
    id           uuid PRIMARY KEY,
    user_id      uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    token        text        NOT NULL,
    app_version  varchar(40),
    created_at   timestamptz NOT NULL DEFAULT now(),
    last_seen_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_push_device_token UNIQUE (token),
    CONSTRAINT ck_push_device_token CHECK (length(token) BETWEEN 1 AND 4096)
);
CREATE INDEX ix_push_device_user ON push_device (user_id);
CREATE INDEX ix_push_device_last_seen ON push_device (last_seen_at);

-- One row per person who changed a setting; without a row, the defaults apply.
CREATE TABLE notification_setting (
    user_id       uuid PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    messages_push boolean     NOT NULL DEFAULT true,
    updated_at    timestamptz NOT NULL DEFAULT now()
);

-- What to send, the mail outbox's shape for another sender. Ids only in data: no message text,
-- no name (D2, D9). The title and body are the notification's own words, built from the
-- listing's public label.
CREATE TABLE outbox_push (
    id              uuid PRIMARY KEY,
    device_id       uuid         NOT NULL REFERENCES push_device (id) ON DELETE CASCADE,
    user_id         uuid         NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    kind            varchar(20)  NOT NULL,
    collapse_key    varchar(100) NOT NULL,
    title           varchar(200) NOT NULL,
    body            varchar(300) NOT NULL,
    data            jsonb        NOT NULL DEFAULT '{}'::jsonb,
    status          varchar(10)  NOT NULL DEFAULT 'PENDING',
    attempts        integer      NOT NULL DEFAULT 0,
    next_attempt_at timestamptz  NOT NULL DEFAULT now(),
    last_error      varchar(500),
    created_at      timestamptz  NOT NULL DEFAULT now(),
    sent_at         timestamptz,
    CONSTRAINT ck_outbox_push_kind CHECK (kind IN ('MESSAGE')),
    CONSTRAINT ck_outbox_push_status CHECK (status IN ('PENDING', 'SENT', 'FAILED'))
);
CREATE INDEX ix_outbox_push_due ON outbox_push (next_attempt_at) WHERE status = 'PENDING';
-- The per-conversation throttle reads a person's recent pushes for one conversation.
CREATE INDEX ix_outbox_push_throttle ON outbox_push (user_id, collapse_key, created_at);
