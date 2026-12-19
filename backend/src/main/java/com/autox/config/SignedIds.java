package com.autox.config;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * An id and its HMAC, for links that need no sign-in and nothing stored (an e-mail's unsubscribe
 * link). The key is derived from the JWT secret under the caller's own label, so a token signed for
 * one purpose can never be taken for another. Rotating that secret ends every token already sent.
 */
public final class SignedIds {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public SignedIds(AuthProperties auth, String label) {
        Mac derive = mac(new SecretKeySpec(auth.jwtSecret().getBytes(StandardCharsets.UTF_8), ALGORITHM));
        this.key = new SecretKeySpec(derive.doFinal(label.getBytes(StandardCharsets.UTF_8)), ALGORITHM);
    }

    public String sign(UUID id) {
        byte[] bytes = bytes(id);
        Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
        return base64.encodeToString(bytes) + "." + base64.encodeToString(mac(key).doFinal(bytes));
    }

    /** The id this token was signed for, or empty if it was not signed here under this label. */
    public Optional<UUID> verify(String token) {
        int dot = token == null ? -1 : token.indexOf('.');
        if (dot < 0) {
            return Optional.empty();
        }
        try {
            Base64.Decoder base64 = Base64.getUrlDecoder();
            byte[] id = base64.decode(token.substring(0, dot));
            byte[] signature = base64.decode(token.substring(dot + 1));
            if (id.length != 16 || !MessageDigest.isEqual(mac(key).doFinal(id), signature)) {
                return Optional.empty();
            }
            ByteBuffer buffer = ByteBuffer.wrap(id);
            return Optional.of(new UUID(buffer.getLong(), buffer.getLong()));
        } catch (IllegalArgumentException notBase64) {
            return Optional.empty();
        }
    }

    private static byte[] bytes(UUID id) {
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }

    private static Mac mac(SecretKeySpec key) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac;
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("HmacSHA256 is not available", impossible);
        }
    }
}
