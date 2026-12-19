package com.autox.push;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A person's notification switches, {@code notification_setting}. Without a row, the defaults:
 * message notifications on the phone.
 */
@Service
public class NotificationSettings {

    private final NamedParameterJdbcTemplate jdbc;

    public NotificationSettings(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Schema(name = "NotificationSettings", description = "The signed-in person's notification switches.")
    public record Settings(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
                    description = "A notification on the phone for each new message (at most one per conversation every few minutes).")
            boolean messagesPush) {

        public static final Settings DEFAULTS = new Settings(true);
    }

    @Schema(name = "NotificationSettingsUpdate", description = "The switches to change; those left out keep their value.")
    public record Update(Boolean messagesPush) {
    }

    @Transactional(readOnly = true)
    public Settings of(UUID userId) {
        List<Settings> found = jdbc.query("SELECT messages_push FROM notification_setting WHERE user_id = :user",
                new MapSqlParameterSource("user", userId), (rs, row) -> new Settings(rs.getBoolean("messages_push")));
        return found.isEmpty() ? Settings.DEFAULTS : found.getFirst();
    }

    @Transactional
    public Settings update(UUID userId, Update update) {
        Settings current = of(userId);
        Settings next = new Settings(update.messagesPush() == null ? current.messagesPush() : update.messagesPush());
        jdbc.update("""
                INSERT INTO notification_setting (user_id, messages_push, updated_at)
                     VALUES (:user, :messages, now())
                ON CONFLICT (user_id) DO UPDATE SET messages_push = EXCLUDED.messages_push, updated_at = now()""",
                new MapSqlParameterSource("user", userId).addValue("messages", next.messagesPush()));
        return next;
    }
}
