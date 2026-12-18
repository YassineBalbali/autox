package com.autox.moderation.risk;

import com.autox.mail.EmailOutbox;
import com.autox.mail.EmailTemplates;
import com.autox.mail.EmailType;
import com.autox.mail.MailProperties;
import com.autox.moderation.Statements;
import com.autox.scheduling.ScheduledTaskCoordinator;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Decision D3: a held listing waits for a moderator, with no automatic publication. When a hold
 * passes 24 hours, its seller receives a statement of reasons (DSA Art. 17: the restriction has
 * lasted long enough to be a decision in its own right) and the administrators one alert e-mail
 * listing every hold that crossed the line since the last run. The job runs hourly, so the
 * statement goes out between 24 and 25 hours after the hold.
 *
 * <p>Each hold is notified once: {@code hold_notified_at} is set in the same transaction as the
 * statement. A listing held again later has a later {@code held_at}, so it is notified again.
 */
@Component
public class HeldListings {

    static final Duration NOTIFY_AFTER = Duration.ofHours(24);

    private static final Logger log = LoggerFactory.getLogger(HeldListings.class);

    private final NamedParameterJdbcTemplate jdbc;
    private final Statements statements;
    private final EmailOutbox outbox;
    private final ScheduledTaskCoordinator coordinator;
    private final Clock clock;
    private final String queueLink;
    private final TransactionTemplate transaction;

    public HeldListings(NamedParameterJdbcTemplate jdbc, Statements statements, EmailOutbox outbox,
                        ScheduledTaskCoordinator coordinator, Clock clock, MailProperties mail,
                        PlatformTransactionManager transactions) {
        this.transaction = new TransactionTemplate(transactions);
        this.jdbc = jdbc;
        this.statements = statements;
        this.outbox = outbox;
        this.coordinator = coordinator;
        this.clock = clock;
        this.queueLink = mail.siteUrl() + "/admin/moderation?source=retenues";
    }

    public record Notified(int listings, int admins) {
    }

    private record Overdue(UUID id, UUID sellerId, String title) {
    }

    @Scheduled(cron = "${autox.scheduling.held-listings-cron}")
    public void run() {
        // Through the template: a call to this bean's own @Transactional method skips the proxy.
        coordinator.runExclusively("held-listings",
                () -> transaction.executeWithoutResult(status -> notifyOverdue(clock.instant())));
    }

    @Transactional
    public Notified notifyOverdue(Instant now) {
        List<Overdue> overdue = jdbc.query("""
                SELECT id, seller_id, title FROM listing
                 WHERE status = 'PENDING_REVIEW' AND deleted_at IS NULL AND held_at <= :line
                   AND (hold_notified_at IS NULL OR hold_notified_at < held_at)
                 ORDER BY held_at, id
                 FOR UPDATE SKIP LOCKED""",
                new MapSqlParameterSource("line", Timestamp.from(now.minus(NOTIFY_AFTER))),
                (rs, i) -> new Overdue(rs.getObject("id", UUID.class), rs.getObject("seller_id", UUID.class),
                        rs.getString("title")));
        if (overdue.isEmpty()) {
            return new Notified(0, 0);
        }
        List<String> titles = new ArrayList<>();
        for (Overdue listing : overdue) {
            statements.held(listing.sellerId(), listing.id(), listing.title(), now);
            jdbc.update("UPDATE listing SET hold_notified_at = :at WHERE id = :id",
                    new MapSqlParameterSource("at", Timestamp.from(now)).addValue("id", listing.id()));
            titles.add(listing.title());
        }
        List<String> admins = jdbc.queryForList("""
                SELECT email FROM app_user
                 WHERE role = 'ADMIN' AND deleted_at IS NULL AND status NOT IN ('SUSPENDED', 'DELETED')
                 ORDER BY created_at""", new MapSqlParameterSource(), String.class);
        EmailTemplates.Rendered alert = EmailTemplates.heldListingsAlert(overdue.size(), titles, queueLink);
        for (String address : admins) {
            outbox.enqueue(new EmailOutbox.Draft(address, EmailType.HELD_LISTINGS_ALERT, alert));
        }
        log.info("Held listings: {} past 24 hours, statements issued, alert to {} administrator(s)",
                overdue.size(), admins.size());
        return new Notified(overdue.size(), admins.size());
    }
}
