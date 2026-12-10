package com.autox.mail;

/** Mirrors {@code ck_outbox_email_type}. */
public enum EmailType {
    PASSWORD_RESET,
    EMAIL_VERIFICATION,
    NEW_MESSAGE,
    SAVED_SEARCH_DIGEST,
    ACCOUNT_DELETED,
    PRO_APPROVED,
    PRO_REJECTED
}
