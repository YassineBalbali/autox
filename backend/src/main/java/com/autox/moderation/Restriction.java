package com.autox.moderation;

import io.swagger.v3.oas.annotations.media.Schema;

/** What a moderator restricted, and how. Stored by name in {@code statement_of_reasons.restriction}. */
@Schema(enumAsRef = true)
public enum Restriction {
    /** A listing refused at its first review: off the site. */
    LISTING_REJECTED,
    /** A listing taken down after being online: off the site. */
    LISTING_REMOVED,
    /** A message hidden from both sides of the conversation. */
    MESSAGE_HIDDEN,
    /** An account that can no longer sign in, its listings off the site. */
    ACCOUNT_SUSPENDED,
    /** A dealer's public page hidden from the public. */
    DEALER_PAGE_HIDDEN
}
