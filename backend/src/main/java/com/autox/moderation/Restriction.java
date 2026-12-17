package com.autox.moderation;

import io.swagger.v3.oas.annotations.media.Schema;

/** What a moderator restricted, and how. Stored by name in {@code statement_of_reasons.restriction}. */
@Schema(enumAsRef = true)
public enum Restriction {
    /** A listing refused at its first review: off the site. */
    LISTING_REJECTED,
    /** A listing taken down after being online: off the site. */
    LISTING_REMOVED,
    /** A listing held before publication by detection for over 24 hours, not yet decided (M5, D3). */
    LISTING_HELD,
    /** A message hidden from both sides of the conversation. */
    MESSAGE_HIDDEN,
    /** An account that can no longer sign in, its listings off the site; for 30 days, or without an end. */
    ACCOUNT_SUSPENDED,
    /** A dealer's public page hidden from the public. */
    DEALER_PAGE_HIDDEN,
    /** A seller warned after repeated refusals or removals: the first step of the ladder (M6, D11). */
    ACCOUNT_WARNED,
    /** Someone whose reports are mostly unfounded, warned (Art. 23(2)). */
    REPORTER_WARNED,
    /** Their reports examined after the others for 90 days (Art. 23(2)). Not a ban: every report is still read. */
    REPORTS_DEPRIORITISED;

    /** Whether it restricts an account rather than a piece of content. */
    public boolean aboutAccount() {
        return switch (this) {
            case ACCOUNT_SUSPENDED, DEALER_PAGE_HIDDEN, ACCOUNT_WARNED, REPORTER_WARNED, REPORTS_DEPRIORITISED -> true;
            case LISTING_REJECTED, LISTING_REMOVED, LISTING_HELD, MESSAGE_HIDDEN -> false;
        };
    }
}
