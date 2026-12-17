package com.autox.mail;

import com.autox.scheduling.ScheduledTaskCoordinator;
import io.swagger.v3.oas.annotations.media.Schema;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Decision D8: Brevo's free tier sends {@code dailyLimit} e-mails a day (300). The count is of e-mails
 * sent in the last 24 hours, whatever time the provider's day starts: a rolling window is never
 * behind the provider's own count. At 80 % the administrators get one alert, and no other for the
 * next 24 hours. Nothing is held back: the alert is for a person to act (move to a paid plan, or space
 * the digests).
 */
@Component
public class EmailBudget {

    /** The share of the allowance at which the administrators are told. */
    static final int ALERT_PERCENT = 80;
    static final Duration WINDOW = Duration.ofHours(24);

    private static final Logger log = LoggerFactory.getLogger(EmailBudget.class);

    private final NamedParameterJdbcTemplate jdbc;
    private final EmailOutbox outbox;
    private final ScheduledTaskCoordinator coordinator;
    private final Clock clock;
    private final TransactionTemplate transaction;
    private final int dailyLimit;
    private final String dashboardLink;

    public EmailBudget(NamedParameterJdbcTemplate jdbc, EmailOutbox outbox, ScheduledTaskCoordinator coordinator,
                       Clock clock, PlatformTransactionManager transactions, MailProperties mail,
                       @Value("${autox.mail.daily-limit:300}") int dailyLimit) {
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.coordinator = coordinator;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactions);
        this.dailyLimit = dailyLimit;
        this.dashboardLink = mail.siteUrl() + "/admin";
    }

    /** The last 24 hours' count, against the allowance. */
    @Schema(name = "EmailBudget", description = "E-mails sent in the last 24 hours against the provider’s daily allowance.")
    public record Usage(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long sentLast24Hours,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int dailyLimit,
            @Schema(description = "The count at which the administrators are alerted",
                    requiredMode = Schema.RequiredMode.REQUIRED) int alertAt) {
    }

    @Transactional(readOnly = true)
    public Usage usage() {
        return usage(clock.instant());
    }

    private Usage usage(Instant now) {
        Long sent = jdbc.queryForObject("SELECT count(*) FROM outbox_email WHERE status = 'SENT' AND sent_at > :since",
                new MapSqlParameterSource("since", Timestamp.from(now.minus(WINDOW))), Long.class);
        return new Usage(sent == null ? 0 : sent, dailyLimit, dailyLimit * ALERT_PERCENT / 100);
    }

    @Scheduled(cron = "${autox.scheduling.email-budget-cron}")
    public void run() {
        coordinator.runExclusively("email-budget",
                () -> transaction.executeWithoutResult(status -> check(clock.instant())));
    }

    /**
     * Alerts the administrators when the count has reached 80 % and no alert went in the last 24 hours.
     *
     * @return how many administrators were alerted
     */
    @Transactional
    public int check(Instant now) {
        Usage usage = usage(now);
        if (usage.sentLast24Hours() < usage.alertAt()) {
            return 0;
        }
        Boolean alerted = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM outbox_email WHERE email_type = 'EMAIL_BUDGET_ALERT' AND created_at > :since)""",
                new MapSqlParameterSource("since", Timestamp.from(now.minus(WINDOW))), Boolean.class);
        if (Boolean.TRUE.equals(alerted)) {
            return 0;
        }
        List<String> admins = jdbc.queryForList("""
                SELECT email FROM app_user
                 WHERE role = 'ADMIN' AND deleted_at IS NULL AND status NOT IN ('SUSPENDED', 'DELETED')
                 ORDER BY created_at""", new MapSqlParameterSource(), String.class);
        EmailTemplates.Rendered alert = EmailTemplates.emailBudgetAlert(usage.sentLast24Hours(), dailyLimit, dashboardLink);
        for (String address : admins) {
            outbox.enqueue(new EmailOutbox.Draft(address, EmailType.EMAIL_BUDGET_ALERT, alert));
        }
        log.warn("E-mail budget: {} sent in 24 hours of {} a day; {} administrator(s) alerted",
                usage.sentLast24Hours(), dailyLimit, admins.size());
        return admins.size();
    }
}
