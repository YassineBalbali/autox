package com.autox.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Detection's configuration, bound from {@code autox.detection.*}.
 *
 * @param contactKey the key of the keyed hash of phone numbers and e-mail addresses (S6), at least
 *                   32 bytes. No default: a key in version control would let anyone who reads the
 *                   database test a phone number against it. Changing it makes every stored digest
 *                   unmatchable, the suspended accounts' included.
 */
@Validated
@ConfigurationProperties(prefix = "autox.detection")
public record DetectionProperties(@NotBlank String contactKey) {
}
