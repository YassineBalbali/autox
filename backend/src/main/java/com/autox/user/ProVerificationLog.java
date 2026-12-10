package com.autox.user;

import com.autox.common.UuidV7;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * {@code pro_verification_decision}: every « Pro vérifié » decision, who made it, when, why, and on
 * which SIRET and company name. Append-only (a trigger says so). Kept while the account exists, so
 * that a badge on show can always be traced to the decision behind it, and six months after it is
 * deleted (DSA Art. 30); {@link com.autox.privacy.DataRetentionSweeper} deletes it then.
 */
@Repository
public class ProVerificationLog {

    /** One line of the log, newest first when read. {@code adminEmail} is null for a return to the queue. */
    public record Entry(ProVerificationStatus decision, String adminEmail, String reason, String companyName,
                        String registrationNumber, Instant at) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    ProVerificationLog(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** An administrator's decision, on the profile as it stands. */
    public void decided(ProProfile profile, AppUser admin, ProVerificationStatus decision, String reason, Instant at) {
        insert(profile, admin.getId(), admin.getEmail(), decision, reason, at);
    }

    /** The professional changed what was decided on: back in the queue, nobody's decision. */
    public void returnedToQueue(ProProfile profile, Instant at) {
        insert(profile, null, null, ProVerificationStatus.PENDING, null, at);
    }

    public List<Entry> history(UUID proUserId, int limit) {
        return jdbc.query("""
                SELECT decision, admin_email, reason, company_name, registration_number, created_at
                  FROM pro_verification_decision WHERE pro_user_id = :id
                 ORDER BY created_at DESC, id DESC LIMIT :limit""",
                new MapSqlParameterSource("id", proUserId).addValue("limit", limit),
                (rs, n) -> new Entry(ProVerificationStatus.valueOf(rs.getString("decision")),
                        rs.getString("admin_email"), rs.getString("reason"), rs.getString("company_name"),
                        rs.getString("registration_number"), rs.getTimestamp("created_at").toInstant()));
    }

    private void insert(ProProfile profile, UUID adminId, String adminEmail, ProVerificationStatus decision,
                        String reason, Instant at) {
        jdbc.update("""
                INSERT INTO pro_verification_decision
                       (id, pro_user_id, admin_id, admin_email, decision, reason, company_name, registration_number, created_at)
                VALUES (:id, :pro, :admin, :adminEmail, :decision, :reason, :company, :number, :at)""",
                new MapSqlParameterSource("id", UuidV7.generate())
                        .addValue("pro", profile.getUserId())
                        .addValue("admin", adminId)
                        .addValue("adminEmail", adminEmail)
                        .addValue("decision", decision.name())
                        .addValue("reason", reason)
                        .addValue("company", profile.getCompanyName())
                        .addValue("number", profile.getRegistrationNumber())
                        .addValue("at", Timestamp.from(at)));
    }
}
