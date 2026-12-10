package com.autox.moderation;

import io.swagger.v3.oas.annotations.media.Schema;

/** Whether a restriction rests on the terms of use or on the law (DSA Art. 17(3)(d), (e)). */
@Schema(enumAsRef = true)
public enum DecisionGround {
    /** Against the terms of use. */
    CONTRACTUAL,
    /** Against the law. */
    ILLEGAL
}
