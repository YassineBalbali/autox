package com.autox.moderation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * What led to a moderation decision. Stored by name in {@code moderation_action.source} and
 * {@code statement_of_reasons.source}; the person concerned is told it (DSA Art. 17(3)(b)).
 */
@Schema(enumAsRef = true)
public enum DecisionSource {
    /** One or more reports from users (Art. 16). */
    USER_NOTICE,
    /** A report from a trusted flagger (Art. 22). None today. */
    TRUSTED_FLAGGER,
    /** Our own automatic detection flagged it; a moderator decided. None before M3. */
    AUTOMATED_DETECTION,
    /** A moderator's own review. */
    OWN_INITIATIVE,
    /** An order from an authority (Art. 9). */
    AUTHORITY_ORDER
}
