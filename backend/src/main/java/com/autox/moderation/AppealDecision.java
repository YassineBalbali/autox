package com.autox.moderation;

import io.swagger.v3.oas.annotations.media.Schema;

/** What a moderator decides on an appeal. */
@Schema(enumAsRef = true)
public enum AppealDecision {
    /** The contested decision stands. */
    UPHOLD,
    /** The contested decision is undone: the listing put back, the message shown, the account reactivated, the page shown; or the report back in the queue. */
    REVERSE
}
