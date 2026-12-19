package com.autox.push;

import com.autox.common.UuidV7;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The phones that may be notified: {@code push_device}. A token belongs to one phone, so it is
 * unique: registering a token another account had moves it (the phone changed hands, or someone
 * else signed in on it), and the previous account stops being notified on that phone.
 */
@Service
public class PushDevices {

    private final NamedParameterJdbcTemplate jdbc;

    public PushDevices(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Registers or refreshes a phone for this person; idempotent on the token. */
    @Transactional
    public void register(UUID userId, String token, String appVersion) {
        jdbc.update("""
                INSERT INTO push_device (id, user_id, token, app_version)
                     VALUES (:id, :user, :token, :version)
                ON CONFLICT (token) DO UPDATE
                      SET user_id = EXCLUDED.user_id, app_version = EXCLUDED.app_version, last_seen_at = now(),
                          created_at = CASE WHEN push_device.user_id = EXCLUDED.user_id
                                            THEN push_device.created_at ELSE now() END""",
                new MapSqlParameterSource("id", UuidV7.generate()).addValue("user", userId)
                        .addValue("token", token).addValue("version", appVersion));
    }

    /** Sign-out: this phone, for this person. Another person's row with the token is left alone. */
    @Transactional
    public void remove(UUID userId, String token) {
        jdbc.update("DELETE FROM push_device WHERE user_id = :user AND token = :token",
                new MapSqlParameterSource("user", userId).addValue("token", token));
    }

    /** Every phone of this person: account deletion. */
    @Transactional
    public int removeAll(UUID userId) {
        return jdbc.update("DELETE FROM push_device WHERE user_id = :user", new MapSqlParameterSource("user", userId));
    }

    /** Phones not opened signed in since {@code before}: the 60-day sweep. */
    @Transactional
    public int removeUnusedSince(Instant before) {
        return jdbc.update("DELETE FROM push_device WHERE last_seen_at < :before",
                new MapSqlParameterSource("before", Timestamp.from(before)));
    }

    /** For the data export: never the token, which is a credential for sending to that phone. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> describe(UUID userId) {
        return jdbc.queryForList("""
                SELECT app_version AS "appVersion", created_at AS "registeredAt", last_seen_at AS "lastSeenAt"
                  FROM push_device WHERE user_id = :user ORDER BY created_at""",
                new MapSqlParameterSource("user", userId));
    }
}
