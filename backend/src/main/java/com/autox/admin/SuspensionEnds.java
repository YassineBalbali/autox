package com.autox.admin;

import com.autox.scheduling.ScheduledTaskCoordinator;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The end of a 30-day suspension (the repeat-offender ladder's second step, decision D11): the account
 * is back to the status it had, as the statement of reasons told its holder. Each account in its own
 * transaction, so that one failure does not hold back the others.
 */
@Component
public class SuspensionEnds {

    private final NamedParameterJdbcTemplate jdbc;
    private final AdminUserService users;
    private final ScheduledTaskCoordinator coordinator;
    private final Clock clock;

    public SuspensionEnds(NamedParameterJdbcTemplate jdbc, AdminUserService users,
                          ScheduledTaskCoordinator coordinator, Clock clock) {
        this.jdbc = jdbc;
        this.users = users;
        this.coordinator = coordinator;
        this.clock = clock;
    }

    @Scheduled(cron = "${autox.scheduling.suspension-ends-cron}")
    public void run() {
        coordinator.runExclusively("suspension-ends", () -> endDue(clock.instant()));
    }

    /** @return how many suspensions ended */
    public int endDue(Instant now) {
        List<UUID> due = jdbc.query("""
                SELECT u.id FROM app_user u
                 WHERE u.status = 'SUSPENDED' AND u.deleted_at IS NULL
                   AND (SELECT s.ends_at FROM statement_of_reasons s
                         WHERE s.user_id = u.id AND s.restriction = 'ACCOUNT_SUSPENDED' AND s.reversed_at IS NULL
                         ORDER BY s.decided_at DESC, s.id DESC LIMIT 1) <= :now""",
                new MapSqlParameterSource("now", Timestamp.from(now)), (rs, n) -> rs.getObject("id", UUID.class));
        int ended = 0;
        for (UUID id : due) {
            if (users.endSuspension(id, now)) {
                ended++;
            }
        }
        return ended;
    }
}
