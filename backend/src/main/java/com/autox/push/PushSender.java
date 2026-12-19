package com.autox.push;

import java.util.Map;

/**
 * Delivers one notification to one phone. One method, so a provider is one class, as for
 * {@code EmailSender}: {@link FcmPushSender} in production, {@link LoggingPushSender} in tests and
 * on a machine without Firebase keys.
 */
public interface PushSender {

    /**
     * @return {@link Outcome#SENT}, or {@link Outcome#TOKEN_GONE} when the provider says the token
     *         will never work again (the app was uninstalled, or the token was deleted)
     * @throws PushDeliveryException for anything worth trying again: a timeout, 429, 5xx
     */
    Outcome send(Notification notification);

    enum Outcome { SENT, TOKEN_GONE }

    /**
     * What to show. {@code tag} groups on the phone: a second notification with the same tag
     * replaces the first. {@code data} holds ids only.
     */
    record Notification(String token, String channel, String tag, String title, String body,
                        Map<String, String> data, String reference) {
    }
}
