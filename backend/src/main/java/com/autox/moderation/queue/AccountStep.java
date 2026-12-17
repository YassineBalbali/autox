package com.autox.moderation.queue;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A step the queue can suggest about an account (DSA Art. 23, decision D11). Suggested only: a
 * moderator applies it or dismisses it.
 *
 * <p><b>Sellers, the ladder</b>: two refusals or removals for fraud, or three for any reason, within
 * 12 months, that still stand → {@link #WARN}; one more after the warning → {@link #SUSPEND_30_DAYS};
 * one more after that suspension → {@link #SUSPEND_PERMANENTLY}. A step more than 12 months old no
 * longer counts.
 *
 * <p><b>Reporters</b>: at least ten of their reports decided in 90 days, fewer than one in ten upheld →
 * {@link #WARN_REPORTER}; still so, with a report dismissed since the warning →
 * {@link #DEPRIORITISE_REPORTS}, their reports at the bottom of the queue for 90 days. Not a ban.
 */
@Schema(name = "ModerationAccountStep", enumAsRef = true)
public enum AccountStep {
    WARN,
    SUSPEND_30_DAYS,
    SUSPEND_PERMANENTLY,
    WARN_REPORTER,
    DEPRIORITISE_REPORTS;

    /** About someone's reports rather than their listings. */
    public boolean aboutReports() {
        return this == WARN_REPORTER || this == DEPRIORITISE_REPORTS;
    }
}
