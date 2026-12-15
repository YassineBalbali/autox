package com.autox.moderation.risk;

import com.autox.config.DetectionProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * S6's store: a keyed hash of each account's normalised phone numbers and e-mail address
 * ({@code contact_fingerprint}, V39). The clear values are never stored here; with the key, a
 * digest can only be matched, not read back.
 *
 * <p>An account's digests are written again whenever detection scores one of its listings, when it
 * is suspended, and by the backfill for accounts that have none. When a suspended account is
 * deleted its digests stay {@link #KEPT_AFTER_SUSPENDED_ACCOUNT} (decision D4); any other account's
 * go with it.
 */
@Component
public class ContactFingerprints {

    /** How long a deleted suspended account's digests are kept (decision D4). */
    public static final Period KEPT_AFTER_SUSPENDED_ACCOUNT = Period.ofMonths(12);

    /** The minimum key length, as for the token signing key. */
    static final int MIN_KEY_BYTES = 32;

    /** Mailboxes where dots in the local part are ignored. */
    private static final Set<String> DOTLESS_DOMAINS = Set.of("gmail.com", "googlemail.com");

    private final NamedParameterJdbcTemplate jdbc;
    private final byte[] key;
    /** Which key this is, stored with each digest; not the key. */
    private final String keyId;

    public ContactFingerprints(NamedParameterJdbcTemplate jdbc, DetectionProperties properties) {
        this.jdbc = jdbc;
        this.key = properties.contactKey().getBytes(StandardCharsets.UTF_8);
        if (key.length < MIN_KEY_BYTES) {
            throw new IllegalStateException("autox.detection.contact-key must be at least " + MIN_KEY_BYTES
                    + " bytes; it is " + key.length + ".");
        }
        this.keyId = java.util.HexFormat.of().formatHex(mac("AUTOX-CONTACT-KEY-ID".getBytes(StandardCharsets.UTF_8)), 0, 8);
    }

    /** The identifier stored with each digest, so that a key change can be told apart from no change. */
    String keyId() {
        return keyId;
    }

    /** Another account that shares a contact detail with this one. */
    public record Shared(UUID userId, String displayName, String kind, boolean suspended, boolean deleted) {
    }

    /** One detail, normalised: what is hashed. */
    record Detail(String kind, String value) {
    }

    /** Writes the account's digests again from what it holds now. Nothing for an account deleted. */
    public void refresh(UUID userId) {
        MapSqlParameterSource id = new MapSqlParameterSource("id", userId);
        List<Detail> details = new ArrayList<>();
        jdbc.query("""
                SELECT u.email, u.phone_e164, p.contact_phone_e164
                  FROM app_user u LEFT JOIN pro_profile p ON p.user_id = u.id
                 WHERE u.id = :id AND u.deleted_at IS NULL""", id, rs -> {
            details.addAll(details(rs.getString("email"), rs.getString("phone_e164"),
                    rs.getString("contact_phone_e164")));
        });
        jdbc.update("DELETE FROM contact_fingerprint WHERE user_id = :id AND account_deleted_at IS NULL", id);
        for (Detail detail : details) {
            jdbc.update("""
                    INSERT INTO contact_fingerprint (user_id, kind, digest, key_id) VALUES (:id, :kind, :digest, :keyId)
                    ON CONFLICT DO NOTHING""",
                    new MapSqlParameterSource("id", userId).addValue("kind", detail.kind())
                            .addValue("digest", digest(detail)).addValue("keyId", keyId));
        }
    }

    /**
     * The account is being deleted; call before its details are erased. A suspended account's
     * digests are kept from {@code at}; any other account's are deleted.
     */
    public void accountDeleted(UUID userId, boolean suspended, Instant at) {
        if (!suspended) {
            jdbc.update("DELETE FROM contact_fingerprint WHERE user_id = :id", new MapSqlParameterSource("id", userId));
            return;
        }
        refresh(userId);
        jdbc.update("UPDATE contact_fingerprint SET account_deleted_at = :at WHERE user_id = :id",
                new MapSqlParameterSource("id", userId).addValue("at", Timestamp.from(at)));
    }

    /** Deletes what was kept of suspended accounts deleted over {@link #KEPT_AFTER_SUSPENDED_ACCOUNT} ago. */
    public int purge(Instant now) {
        // A deleted account's digests made with another key can never match again: their clear
        // values are gone, so nothing can hash them anew. Kept, they would only be data.
        return jdbc.update("""
                DELETE FROM contact_fingerprint
                 WHERE account_deleted_at < :before
                    OR (account_deleted_at IS NOT NULL AND key_id IS DISTINCT FROM :keyId)""",
                new MapSqlParameterSource("before",
                        Timestamp.from(now.atOffset(ZoneOffset.UTC).minus(KEPT_AFTER_SUSPENDED_ACCOUNT).toInstant()))
                        .addValue("keyId", keyId));
    }

    /**
     * The other accounts that share one of this account's digests, suspended ones first. A deleted
     * account is here only if it was suspended: nothing else of it is kept.
     */
    public List<Shared> sharedWith(UUID userId) {
        return jdbc.query("""
                SELECT DISTINCT o.user_id, u.display_name, o.kind,
                       (u.status = 'SUSPENDED' OR o.account_deleted_at IS NOT NULL) AS suspended,
                       o.account_deleted_at IS NOT NULL AS deleted
                  FROM contact_fingerprint mine
                  JOIN contact_fingerprint o ON o.digest = mine.digest AND o.user_id <> mine.user_id
                  JOIN app_user u ON u.id = o.user_id
                 WHERE mine.user_id = :id AND mine.account_deleted_at IS NULL
                 ORDER BY suspended DESC, o.kind, o.user_id""",
                new MapSqlParameterSource("id", userId),
                (rs, n) -> new Shared(rs.getObject("user_id", UUID.class), rs.getString("display_name"),
                        rs.getString("kind"), rs.getBoolean("suspended"), rs.getBoolean("deleted")));
    }

    /** Accounts that exist and have no digest yet: the backfill's work. */
    public List<UUID> unfingerprinted(int limit) {
        return jdbc.queryForList("""
                SELECT u.id FROM app_user u
                 WHERE u.deleted_at IS NULL
                   AND (NOT EXISTS (SELECT 1 FROM contact_fingerprint f WHERE f.user_id = u.id)
                        OR EXISTS (SELECT 1 FROM contact_fingerprint f
                                    WHERE f.user_id = u.id AND f.account_deleted_at IS NULL
                                      AND f.key_id IS DISTINCT FROM :keyId))
                 ORDER BY u.created_at, u.id
                 LIMIT :limit""", new MapSqlParameterSource("limit", limit).addValue("keyId", keyId), UUID.class);
    }

    // ---- normalisation and hashing ---------------------------------------------------------------

    static List<Detail> details(String email, String... phones) {
        Set<Detail> details = new LinkedHashSet<>();
        String mailbox = normaliseEmail(email);
        if (mailbox != null) {
            details.add(new Detail("EMAIL", mailbox));
        }
        for (String phone : phones) {
            String number = normalisePhone(phone);
            if (number != null) {
                details.add(new Detail("PHONE", number));
            }
        }
        return List.copyOf(details);
    }

    /**
     * The mailbox an address delivers to: lower case, without a « +tag », and for Gmail-like
     * domains without the dots of the local part, which they ignore.
     */
    static String normaliseEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        String address = email.strip().toLowerCase(Locale.ROOT);
        int at = address.lastIndexOf('@');
        if (at <= 0 || at == address.length() - 1) {
            return null;
        }
        String local = address.substring(0, at);
        String domain = address.substring(at + 1);
        int plus = local.indexOf('+');
        if (plus > 0) {
            local = local.substring(0, plus);
        }
        if (domain.equals("googlemail.com")) {
            domain = "gmail.com";
        }
        if (DOTLESS_DOMAINS.contains(domain)) {
            local = local.replace(".", "");
        }
        return local + "@" + domain;
    }

    /** E.164 already, as accounts store it: only spaces and dashes a dealer's form may have kept. */
    static String normalisePhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String digits = phone.replaceAll("[\\s.\\-()]", "");
        return digits.matches("\\+[1-9][0-9]{6,18}") ? digits : null;
    }

    byte[] digest(Detail detail) {
        return mac((detail.kind() + ":" + detail.value()).getBytes(StandardCharsets.UTF_8));
    }

    private byte[] mac(byte[] input) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(input);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }
}
