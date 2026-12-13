package com.autox.moderation;

import com.autox.common.Sha256;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * The tokens in the links of the notice and appeal e-mails: 32 random bytes, URL-safe. Only their
 * SHA-256 is stored, so the table alone does not open the links.
 */
public final class LinkTokens {

    private static final SecureRandom RANDOM = new SecureRandom();

    private LinkTokens() {
    }

    public static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** The stored form of a token. */
    public static String hash(String token) {
        return Sha256.hex(token);
    }
}
