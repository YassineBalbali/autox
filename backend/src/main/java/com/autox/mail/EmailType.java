package com.autox.mail;

/** Mirrors {@code ck_outbox_email_type}. */
public enum EmailType {
    PASSWORD_RESET,
    EMAIL_VERIFICATION,
    NEW_MESSAGE,
    SAVED_SEARCH_DIGEST,
    ACCOUNT_DELETED,
    PRO_APPROVED,
    PRO_REJECTED,
    /** A moderation decision explained to the person it restricts (DSA Art. 17). */
    STATEMENT_OF_REASONS,
    /** A report has arrived (DSA Art. 16(4)). */
    REPORT_RECEIVED,
    /** What a report led to (DSA Art. 16(5)). */
    REPORT_OUTCOME,
    /** The link that confirms a notice from someone not signed in. */
    NOTICE_CONFIRMATION,
    /** The answer to an appeal (DSA Art. 20(5)). */
    APPEAL_DECIDED,
    /** Listings held before publication for more than a day, to the administrators (D3). */
    HELD_LISTINGS_ALERT,
    /** The administrators' alert at 80 % of the daily allowance (decision D8). */
    EMAIL_BUDGET_ALERT,
    /** The opt-in daily e-mail of price drops on a person's favourites (features M3, D11). */
    PRICE_DROP_DIGEST
}
