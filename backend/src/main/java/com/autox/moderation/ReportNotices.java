package com.autox.moderation;

import com.autox.common.Sha256;
import com.autox.mail.EmailOutbox;
import com.autox.mail.EmailTemplates;
import com.autox.mail.EmailType;
import com.autox.mail.MailProperties;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The reporters' side of notice and action (DSA Art. 16(4), (5)): an acknowledgement as soon as a
 * report is received, and the outcome once a moderator has decided, with how to contest it. And
 * the reports themselves, closed in one place whatever closed them, so no reporter is left
 * without an answer: a dismissal, a takedown from the reports queue or from the review list.
 */
@Component
public class ReportNotices {

    /** What was reported. */
    public enum Subject { LISTING, MESSAGE }

    /** What a report led to. */
    public enum Outcome {
        /** The listing taken down, or the message hidden. */
        ACTION_TAKEN,
        /** Nothing against the terms found: it stays. */
        NO_ACTION
    }

    /** The first open report on something, and its reason code. */
    public record FirstReport(Instant at, String reason) {
    }

    /** A report closed: its id, and its author (an account, or the address of a notice). */
    private record Closed(UUID id, UUID reporterId, String reporterEmail) {
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final EmailOutbox outbox;
    private final String termsLink;
    private final String contestLink;

    public ReportNotices(NamedParameterJdbcTemplate jdbc, EmailOutbox outbox, MailProperties mail) {
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.termsLink = mail.siteUrl() + "/conditions-generales#moderation";
        this.contestLink = mail.siteUrl() + "/signalement/contester?jeton=";
    }

    // ---- acknowledgement ------------------------------------------------------------------

    /** A report was just recorded: tell its author it arrived. {@code reasonLabel} in words. */
    public void received(UUID reporterId, Subject subject, UUID subjectId, String reasonLabel, Instant at) {
        addressOf(reporterId).ifPresent(address -> receivedAt(address, subject, subjectId, reasonLabel, at));
    }

    /** The same, to the address of a notice from someone not signed in. */
    public void receivedAt(String address, Subject subject, UUID subjectId, String reasonLabel, Instant at) {
        String title = titleOf(subject, subjectId);
        outbox.enqueue(new EmailOutbox.Draft(address, EmailType.REPORT_RECEIVED,
                EmailTemplates.reportReceived(what(subject, title), reasonLabel, StatementWording.day(at))));
    }

    // ---- reports on a listing ---------------------------------------------------------------

    public Optional<FirstReport> firstOpenOnListing(UUID listingId) {
        return first("listing_report", "listing_id", listingId);
    }

    /** Closes every open report on the listing and tells each reporter the outcome. */
    public int closeOnListing(UUID listingId, Outcome outcome, UUID moderatorId, Instant now) {
        String title = titleOf(Subject.LISTING, listingId);
        List<Closed> closed = close("listing_report", "listing_id", "reporter_email", listingId,
                outcome == Outcome.ACTION_TAKEN ? "REMOVED" : "DISMISSED", moderatorId, now);
        closed.forEach(report -> tell("listing_report", report, Subject.LISTING, title, outcome, now));
        return closed.size();
    }

    // ---- reports on a message -----------------------------------------------------------------

    public Optional<FirstReport> firstOpenOnMessage(UUID messageId) {
        return first("message_report", "message_id", messageId);
    }

    /** Closes every open report on the message and tells each reporter the outcome. */
    public int closeOnMessage(UUID messageId, Outcome outcome, UUID moderatorId, Instant now) {
        String listingTitle = titleOf(Subject.MESSAGE, messageId);
        List<Closed> closed = close("message_report", "message_id", "NULL", messageId,
                outcome == Outcome.ACTION_TAKEN ? "HIDDEN" : "DISMISSED", moderatorId, now);
        closed.forEach(report -> tell("message_report", report, Subject.MESSAGE, listingTitle, outcome, now));
        return closed.size();
    }

    // ---- helpers ------------------------------------------------------------------------------

    /**
     * The outcome, to the report's author. A dismissal carries a link to contest it for six months:
     * a token whose hash is kept with the report, so the author need not be signed in to use it.
     */
    private void tell(String table, Closed report, Subject subject, String title, Outcome outcome, Instant now) {
        String decided = switch (subject) {
            case LISTING -> outcome == Outcome.ACTION_TAKEN
                    ? "Après examen, nous avons retiré cette annonce du site."
                    : "Après examen, nous n’avons pas constaté d’infraction à nos conditions d’utilisation : "
                            + "l’annonce reste en ligne.";
            case MESSAGE -> outcome == Outcome.ACTION_TAKEN
                    ? "Après examen, nous avons masqué ce message : son texte n’est plus visible."
                    : "Après examen, nous n’avons pas constaté d’infraction à nos conditions d’utilisation : "
                            + "le message reste visible.";
        };
        Optional<String> address = report.reporterId() != null ? addressOf(report.reporterId())
                : Optional.ofNullable(report.reporterEmail());
        if (address.isEmpty()) {
            return;
        }
        EmailTemplates.Rendered body;
        if (outcome == Outcome.NO_ACTION) {
            String token = LinkTokens.newToken();
            jdbc.update("UPDATE " + table + " SET appeal_token_hash = :hash WHERE id = :id",
                    new MapSqlParameterSource("hash", Sha256.hex(token)).addValue("id", report.id()));
            body = EmailTemplates.reportOutcome(what(subject, title), decided,
                    contest(Statements.contestableUntil(now)), contestLink + token, "Contester cette décision");
        } else {
            body = EmailTemplates.reportOutcome(what(subject, title), decided, null, termsLink,
                    "Nos conditions d’utilisation");
        }
        outbox.enqueue(new EmailOutbox.Draft(address.get(), EmailType.REPORT_OUTCOME, body));
    }

    /** How a reporter contests a dismissal: the link in the e-mail, until {@code until}. */
    static String contest(Instant until) {
        return "Si vous n’êtes pas d’accord, vous pouvez contester cette décision jusqu’au "
                + StatementWording.day(until) + ", avec le bouton ci-dessous : une autre personne de l’équipe de "
                + "modération l’examinera. Vous pouvez aussi vous adresser à un organisme de règlement "
                + "extrajudiciaire des litiges certifié (article 21 du règlement sur les services numériques), "
                + "ou saisir le juge.";
    }

    static String what(Subject subject, String title) {
        return switch (subject) {
            case LISTING -> title == null ? "une annonce" : "l’annonce « " + title + " »";
            case MESSAGE -> title == null ? "un message que vous avez reçu"
                    : "un message reçu dans la conversation à propos de « " + title + " »";
        };
    }

    private Optional<FirstReport> first(String table, String column, UUID subjectId) {
        return jdbc.query("SELECT created_at, reason FROM " + table + " WHERE " + column + " = :id"
                                + " AND resolution IS NULL ORDER BY created_at, id LIMIT 1",
                        new MapSqlParameterSource("id", subjectId),
                        (rs, n) -> new FirstReport(rs.getTimestamp("created_at").toInstant(), rs.getString("reason")))
                .stream().findFirst();
    }

    private List<Closed> close(String table, String column, String emailColumn, UUID subjectId, String resolution,
                               UUID moderatorId, Instant now) {
        return jdbc.query("UPDATE " + table + " SET resolution = :resolution, resolved_at = :now, resolved_by = :moderator"
                        + " WHERE " + column + " = :id AND resolution IS NULL"
                        + " RETURNING id, reporter_id, " + emailColumn + " AS reporter_email",
                new MapSqlParameterSource("id", subjectId).addValue("resolution", resolution)
                        .addValue("moderator", moderatorId).addValue("now", Timestamp.from(now)),
                (rs, n) -> new Closed(rs.getObject("id", UUID.class), rs.getObject("reporter_id", UUID.class),
                        rs.getString("reporter_email")));
    }

    /** The listing's title: the reported one, or the one the message's conversation is about. */
    public String titleOf(Subject subject, UUID subjectId) {
        String sql = subject == Subject.LISTING
                ? "SELECT title FROM listing WHERE id = :id"
                : "SELECT l.title FROM message m JOIN conversation c ON c.id = m.conversation_id"
                        + " LEFT JOIN listing l ON l.id = c.listing_id WHERE m.id = :id";
        // A listing erased since (its seller's account deleted) leaves the title null.
        List<String> titles = jdbc.query(sql, new MapSqlParameterSource("id", subjectId), (rs, n) -> rs.getString(1));
        return titles.isEmpty() ? null : titles.get(0);
    }

    private Optional<String> addressOf(UUID userId) {
        return jdbc.query("SELECT email FROM app_user WHERE id = :id AND deleted_at IS NULL",
                new MapSqlParameterSource("id", userId), (rs, n) -> rs.getString("email")).stream().findFirst();
    }
}
