package com.autox.push;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Push notifications to the Android app, bound from {@code autox.push.*} (docs/features-plan.md,
 * section 4; docs/firebase-setup.md for the owner's side).
 *
 * @param enabled        the switch, {@code AUTOX_PUSH_ENABLED}, off by default. Off, the capabilities
 *                       say so, the device and settings endpoints answer 404 and nothing is queued
 * @param fcmProjectId   the Firebase project that sends, {@code AUTOX_PUSH_FCM_PROJECT_ID}
 * @param fcmCredentials the service account's JSON key, base64, {@code AUTOX_PUSH_FCM_CREDENTIALS}.
 *                       A secret. Blank, notifications are written to the log instead of sent, which
 *                       is what tests and local runs do
 * @param fcmBaseUrl     FCM's API root; configurable so the real client's test can use a local server
 * @param tokenUrl       Google's OAuth token endpoint; the same reason
 * @param timeout        how long one call to Google may take to connect, and to answer
 * @param idleCheck      how often the poller looks at the database when it knows of nothing to send:
 *                       a hint lost in a restart costs at most this delay. Once a day, so that push
 *                       adds at most one wake of the database
 * @param throttle       at most one notification per conversation per person in this window: a burst
 *                       of messages is one notification, not ten
 */
@ConfigurationProperties(prefix = "autox.push")
public record PushProperties(
        boolean enabled,
        String fcmProjectId,
        String fcmCredentials,
        String fcmBaseUrl,
        String tokenUrl,
        Duration timeout,
        Duration idleCheck,
        Duration throttle) {

    public PushProperties {
        fcmBaseUrl = blank(fcmBaseUrl) ? "https://fcm.googleapis.com" : fcmBaseUrl;
        tokenUrl = blank(tokenUrl) ? "https://oauth2.googleapis.com/token" : tokenUrl;
        timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
        idleCheck = idleCheck == null ? Duration.ofHours(24) : idleCheck;
        throttle = throttle == null ? Duration.ofMinutes(5) : throttle;
    }

    /** Whether a real sender can be built: both the project and its key are set. */
    public boolean fcmConfigured() {
        return !blank(fcmProjectId) && !blank(fcmCredentials);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
