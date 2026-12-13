package com.autox.moderation;

import io.swagger.v3.oas.annotations.media.Schema;

/** Where an appeal stands (DSA Art. 20). */
@Schema(enumAsRef = true)
public enum AppealStatus {
    /** Received; a moderator has not decided yet. */
    PENDING,
    /** The contested decision stands. */
    UPHELD,
    /** The contested decision was undone. */
    REVERSED
}
