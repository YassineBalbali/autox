package com.autox.push;

import com.autox.common.UuidV7;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The {@code outbox_push} table: the mail outbox's design for another sender (see
 * {@code EmailOutbox}: a claim is a lease, not a held lock). Rows are written in the transaction of
 * the change they report, and sent by {@link PushPoller}.
 */
@Service
public class PushOutbox {

    static final int MAX_ATTEMPTS = 5;
    static final List<Duration> BACKOFF = List.of(Duration.ofSeconds(30), Duration.ofMinutes(2),
            Duration.ofMinutes(10), Duration.ofHours(1));
    static final Duration CLAIM_LEASE = Duration.ofMinutes(5);

    private static final TypeReference<Map<String, String>> DATA = new TypeReference<>() {
    };

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper json;
    private final PushSignal signal;

    public PushOutbox(NamedParameterJdbcTemplate jdbc, ObjectMapper json, PushSignal signal) {
        this.jdbc = jdbc;
        this.json = json;
        this.signal = signal;
    }

    /** What to send, to every device of one person. */
    public record Draft(UUID userId, PushKind kind, String collapseKey, String title, String body,
                        Map<String, String> data) {
    }

    public record Claimed(UUID id, UUID deviceId, String token, PushKind kind, String collapseKey, String title,
                          String body, Map<String, String> data, int attempts) {
    }

    /**
     * One row per device of the person. {@code MANDATORY}: the rows commit with the change they
     * report, or not at all.
     *
     * @return how many devices it was queued for
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int enqueue(Draft draft) {
        List<UUID> devices = jdbc.queryForList("SELECT id FROM push_device WHERE user_id = :user ORDER BY created_at",
                new MapSqlParameterSource("user", draft.userId()), UUID.class);
        String data;
        try {
            data = json.writeValueAsString(draft.data());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        for (UUID device : devices) {
            jdbc.update("""
                    INSERT INTO outbox_push (id, device_id, user_id, kind, collapse_key, title, body, data)
                         VALUES (:id, :device, :user, :kind, :collapse, :title, :body, CAST(:data AS jsonb))""",
                    new MapSqlParameterSource("id", UuidV7.generate())
                            .addValue("device", device)
                            .addValue("user", draft.userId())
                            .addValue("kind", draft.kind().name())
                            .addValue("collapse", draft.collapseKey())
                            .addValue("title", draft.title())
                            .addValue("body", draft.body())
                            .addValue("data", data));
        }
        if (!devices.isEmpty()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    signal.pushWaiting();
                }
            });
        }
        return devices.size();
    }

    /**
     * Whether this person was already sent a notification with this collapse key since
     * {@code window} ago. The caller has written its change first, which serialises two writers.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean queuedSince(UUID userId, String collapseKey, Duration window) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM outbox_push
                                WHERE user_id = :user AND collapse_key = :collapse
                                  AND created_at > now() - make_interval(secs => :seconds))""",
                new MapSqlParameterSource("user", userId).addValue("collapse", collapseKey)
                        .addValue("seconds", window.toSeconds()), Boolean.class));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<Claimed> claimDue(int limit) {
        jdbc.update("""
                UPDATE outbox_push SET status = 'FAILED', last_error = 'Interrupted during the last attempt'
                 WHERE status = 'PENDING' AND attempts >= :max AND next_attempt_at <= now()""",
                new MapSqlParameterSource("max", MAX_ATTEMPTS));
        return jdbc.query("""
                WITH due AS (
                    SELECT id FROM outbox_push
                     WHERE status = 'PENDING' AND next_attempt_at <= now()
                     ORDER BY next_attempt_at, id
                     LIMIT :limit
                     FOR UPDATE SKIP LOCKED)
                UPDATE outbox_push push
                   SET attempts = push.attempts + 1,
                       next_attempt_at = now() + make_interval(secs => :lease)
                  FROM due, push_device device
                 WHERE push.id = due.id AND device.id = push.device_id
             RETURNING push.id, push.device_id, device.token, push.kind, push.collapse_key, push.title, push.body,
                       push.data::text AS data, push.attempts""",
                new MapSqlParameterSource("limit", limit).addValue("lease", CLAIM_LEASE.toSeconds()),
                (rs, row) -> new Claimed(rs.getObject("id", UUID.class), rs.getObject("device_id", UUID.class),
                        rs.getString("token"), PushKind.valueOf(rs.getString("kind")), rs.getString("collapse_key"),
                        rs.getString("title"), rs.getString("body"), data(rs.getString("data")), rs.getInt("attempts")));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markSent(UUID id) {
        jdbc.update("UPDATE outbox_push SET status = 'SENT', sent_at = now(), last_error = NULL WHERE id = :id",
                new MapSqlParameterSource("id", id));
    }

    /** The token is dead: the device goes, and its pending rows with it (cascade). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void deviceGone(UUID deviceId) {
        jdbc.update("DELETE FROM push_device WHERE id = :id", new MapSqlParameterSource("id", deviceId));
    }

    /** @return whether this was the last attempt */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recordFailure(UUID id, int attempts, String error) {
        String stored = error.length() <= 500 ? error : error.substring(0, 500);
        if (attempts >= MAX_ATTEMPTS) {
            jdbc.update("UPDATE outbox_push SET status = 'FAILED', last_error = :error WHERE id = :id",
                    new MapSqlParameterSource("id", id).addValue("error", stored));
            return true;
        }
        jdbc.update("""
                UPDATE outbox_push SET last_error = :error, next_attempt_at = now() + make_interval(secs => :delay)
                 WHERE id = :id""", new MapSqlParameterSource("id", id).addValue("error", stored)
                .addValue("delay", BACKOFF.get(attempts - 1).toSeconds()));
        return false;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public Optional<Instant> nextDueAt() {
        Timestamp next = jdbc.getJdbcTemplate().queryForObject(
                "SELECT min(next_attempt_at) FROM outbox_push WHERE status = 'PENDING'", Timestamp.class);
        return Optional.ofNullable(next).map(Timestamp::toInstant);
    }

    /** Sent or failed rows, 7 days on (docs/features-plan.md, 4.4). */
    @Transactional
    public int purgeFinishedBefore(Instant before) {
        return jdbc.update("DELETE FROM outbox_push WHERE status <> 'PENDING' AND created_at < :before",
                new MapSqlParameterSource("before", Timestamp.from(before)));
    }

    private Map<String, String> data(String text) {
        try {
            return json.readValue(text, DATA);
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }
}
