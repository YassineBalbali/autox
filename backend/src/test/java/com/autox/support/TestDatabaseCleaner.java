package com.autox.support;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Empties the tables tests write to, leaving the reference data seeded by {@code V5}
 * in place. Truncating is cheaper than rolling back, and unlike
 * {@code @Transactional} tests it exercises real commits — which is what the refresh
 * token rotation logic depends on.
 */
@Component
public class TestDatabaseCleaner {

    private final JdbcTemplate jdbcTemplate;

    public TestDatabaseCleaner(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public void truncateTransactionalTables() {
        jdbcTemplate.execute("""
                TRUNCATE TABLE listing_risk, moderation_appeal, pending_notice, statement_of_reasons, pro_verification_decision, dealer_logo_upload, search_filter_usage, saved_search_sent, saved_search, outbox_email, email_verification_token, admin_user_action, search_interpret_usage, assistant_usage, assistant_usage_code, assistant_token_hour, listing_report, message_report, message, conversation, moderation_action, listing_feature, listing_image_variant,
                               listing_image, listing_price_history, listing, refresh_token,
                               password_reset_token, throttle_counter, pro_profile, app_user
                RESTART IDENTITY CASCADE
                """);
    }
}
