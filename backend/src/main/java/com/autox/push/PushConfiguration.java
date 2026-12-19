package com.autox.push;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The real sender when the Firebase project and key are set, the log otherwise. Chosen from the
 * settings, not from which beans exist, as for mail.
 */
@Configuration
class PushConfiguration {

    private static final Logger log = LoggerFactory.getLogger(PushConfiguration.class);

    @Bean
    PushSender pushSender(PushProperties properties, ObjectMapper json, Clock clock) {
        if (properties.fcmConfigured()) {
            return new FcmPushSender(properties, json, clock);
        }
        if (properties.enabled()) {
            log.warn("Push is on but AUTOX_PUSH_FCM_PROJECT_ID or AUTOX_PUSH_FCM_CREDENTIALS is not set: "
                    + "notifications are written to the log, not sent");
        }
        return new LoggingPushSender();
    }
}
