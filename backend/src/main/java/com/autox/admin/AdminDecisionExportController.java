package com.autox.admin;

import com.autox.api.error.ApiException;
import com.autox.moderation.Statements;
import com.autox.moderation.TransparencyFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The statements of reasons of a period, in the EU DSA Transparency Database's format: kept
 * exportable for the day AutoX must submit them (decision D10). Nothing is sent anywhere.
 */
@io.swagger.v3.oas.annotations.tags.Tag(name = "Admin", description = "Moderation. Requires the ADMIN role.")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/admin/decisions")
@PreAuthorize("hasRole('ADMIN')")
public class AdminDecisionExportController {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final int MAX_DAYS = 366;

    private final Statements statements;

    public AdminDecisionExportController(Statements statements) {
        this.statements = statements;
    }

    /** Decisions from {@code from} to {@code to} inclusive, Paris days; a year at most. */
    @GetMapping("/transparency-export")
    public List<Map<String, Object>> transparencyExport(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        if (to.isBefore(from) || from.plusDays(MAX_DAYS).isBefore(to)) {
            throw ApiException.validationFailed("from must be on or before to, at most a year apart.");
        }
        return statements.decidedBetween(from.atStartOfDay(PARIS).toInstant(),
                        to.plusDays(1).atStartOfDay(PARIS).toInstant())
                .stream().filter(statement -> TransparencyFormat.exported(statement.restriction()))
                .map(TransparencyFormat::of).toList();
    }
}
