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
 * message and price-drop notifications on the phone, the price-drop e-mail off (D11).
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
            boolean messagesPush,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
                    description = "A notification on the phone when a favourite's price drops.")
            boolean priceDropPush,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
                    description = "One e-mail a day at most listing the price drops on favourites. Off by default.")
            boolean priceDropEmail) {

        public static final Settings DEFAULTS = new Settings(true, true, false);
    }

    @Schema(name = "NotificationSettingsUpdate", description = "The switches to change; those left out keep their value.")
    public record Update(Boolean messagesPush, Boolean priceDropPush, Boolean priceDropEmail) {

        public Update(Boolean messagesPush) {
            this(messagesPush, null, null);
        }
    }

    @Transactional(readOnly = true)
    public Settings of(UUID userId) {
        List<Settings> found = jdbc.query("""
                SELECT messages_push, price_drop_push, price_drop_email FROM notification_setting WHERE user_id = :user""",
                new MapSqlParameterSource("user", userId), (rs, row) -> new Settings(rs.getBoolean("messages_push"),
                        rs.getBoolean("price_drop_push"), rs.getBoolean("price_drop_email")));
        return found.isEmpty() ? Settings.DEFAULTS : found.getFirst();
    }

    @Transactional
    public Settings update(UUID userId, Update update) {
        Settings current = of(userId);
        Settings next = new Settings(
                update.messagesPush() == null ? current.messagesPush() : update.messagesPush(),
                update.priceDropPush() == null ? current.priceDropPush() : update.priceDropPush(),
                update.priceDropEmail() == null ? current.priceDropEmail() : update.priceDropEmail());
        jdbc.update("""
                INSERT INTO notification_setting (user_id, messages_push, price_drop_push, price_drop_email, updated_at)
                     VALUES (:user, :messages, :dropPush, :dropEmail, now())
                ON CONFLICT (user_id) DO UPDATE
                      SET messages_push = EXCLUDED.messages_push, price_drop_push = EXCLUDED.price_drop_push,
                          price_drop_email = EXCLUDED.price_drop_email, updated_at = now()""",
                new MapSqlParameterSource("user", userId).addValue("messages", next.messagesPush())
                        .addValue("dropPush", next.priceDropPush()).addValue("dropEmail", next.priceDropEmail()));
        return next;
    }

    /** The price-drop e-mail's unsubscribe link: off, whatever the rest. */
    @Transactional
    public void stopPriceDropEmail(UUID userId) {
        update(userId, new Update(null, null, false));
    }
}
