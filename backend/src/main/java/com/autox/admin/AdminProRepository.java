package com.autox.admin;

import com.autox.admin.AdminPros.AdminProRow;
import com.autox.user.ProVerificationStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The professionals by verification status, for the queue. Closed accounts are left out: there is
 * nothing left to verify.
 */
@Repository
class AdminProRepository {

    private static final String FROM = """
              FROM pro_profile p
              JOIN app_user u ON u.id = p.user_id
             WHERE u.role = 'PROFESSIONNEL' AND u.deleted_at IS NULL AND u.status <> 'DELETED'
               AND p.verification_status = :status""";

    private final NamedParameterJdbcTemplate jdbc;
    private final AdminUserRepository users;

    AdminProRepository(NamedParameterJdbcTemplate jdbc, AdminUserRepository users) {
        this.jdbc = jdbc;
        this.users = users;
    }

    /** The queue oldest first, so nobody waits behind newcomers; decided accounts, latest decision first. */
    Page<AdminProRow> list(ProVerificationStatus status, PageRequest page) {
        MapSqlParameterSource parameters = new MapSqlParameterSource("status", status.name())
                .addValue("limit", page.getPageSize())
                .addValue("offset", page.getOffset());
        Long total = jdbc.queryForObject("SELECT count(*) " + FROM, parameters, Long.class);
        String order = status == ProVerificationStatus.PENDING
                ? "p.verification_requested_at, p.user_id"
                : "p.verification_decided_at DESC, p.user_id";
        List<AdminProRow> rows = jdbc.query("""
                SELECT p.user_id, u.display_name, u.email, u.country_code, p.company_name, p.registration_number,
                       p.verification_status, p.verification_requested_at, p.verification_decided_at,
                       p.verification_reason,
                       COALESCE(pg.city, loc.city) AS city, COALESCE(pg.postal_code, loc.postal_code) AS postal_code,
                       %s AS demo
                  FROM pro_profile p
                  JOIN app_user u ON u.id = p.user_id
                  LEFT JOIN geo_place pg ON pg.id = p.geo_place_id
                  LEFT JOIN LATERAL (
                       SELECT COALESCE(gp.city, l.city) AS city, COALESCE(gp.postal_code, l.postal_code) AS postal_code
                         FROM listing l
                         LEFT JOIN geo_place gp ON gp.id = l.geo_place_id
                        WHERE l.seller_id = u.id AND l.deleted_at IS NULL
                        GROUP BY 1, 2
                        ORDER BY count(*) DESC, 1, 2
                        LIMIT 1) loc ON true
                 WHERE u.role = 'PROFESSIONNEL' AND u.deleted_at IS NULL AND u.status <> 'DELETED'
                   AND p.verification_status = :status
                 ORDER BY %s
                 LIMIT :limit OFFSET :offset""".formatted(users.demoExpression(), order),
                parameters, AdminProRepository::row);
        return new PageImpl<>(rows, page, total == null ? 0 : total);
    }

    private static AdminProRow row(ResultSet rs, int n) throws SQLException {
        return new AdminProRow(
                rs.getObject("user_id", UUID.class),
                rs.getString("display_name"),
                rs.getString("email"),
                rs.getString("company_name"),
                rs.getString("registration_number"),
                rs.getString("country_code"),
                rs.getString("city"),
                rs.getString("postal_code"),
                ProVerificationStatus.valueOf(rs.getString("verification_status")),
                instant(rs.getTimestamp("verification_requested_at")),
                instant(rs.getTimestamp("verification_decided_at")),
                rs.getString("verification_reason"),
                rs.getBoolean("demo"));
    }

    private static java.time.Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
