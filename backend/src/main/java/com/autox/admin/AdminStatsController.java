package com.autox.admin;

import com.autox.mail.EmailBudget;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The admin dashboard. Administrators only, by the rule on {@code /api/v1/admin/**} in
 * {@code SecurityConfig} and by the {@code @PreAuthorize} here, as on the other admin controllers:
 * 401 without a session, 403 with any other role.
 */
@RestController
@RequestMapping("/api/v1/admin/stats")
@Tag(name = "Admin", description = "Moderation. Requires the ADMIN role.")
@PreAuthorize("hasRole('ADMIN')")
public class AdminStatsController {

    /**
     * Not kept anywhere, a browser included: a kept copy would be shown to someone whose rights ended
     * after it was fetched, without the server being asked. The service holds the figures for a
     * minute, and that is the cache that spares the database.
     */
    private static final CacheControl CACHE = CacheControl.noStore();

    private final AdminStatsService stats;
    private final EmailBudget emailBudget;

    public AdminStatsController(AdminStatsService stats, EmailBudget emailBudget) {
        this.stats = stats;
        this.emailBudget = emailBudget;
    }

    /**
     * Figures for the dashboard over {@code period}, each compared with the period before it and split
     * into real activity and demo seed. At most about a minute old: see {@code generatedAt}.
     */
    @GetMapping
    public ResponseEntity<AdminStats> stats(@RequestParam(defaultValue = "WEEK") DashboardPeriod period) {
        return ResponseEntity.ok().cacheControl(CACHE).body(stats.stats(period));
    }

    /**
     * Decision D8: the e-mails sent in the last 24 hours against the provider's daily allowance, and
     * the count at which the administrators are alerted. Not cached: it is one count.
     */
    @GetMapping("/email-budget")
    public ResponseEntity<EmailBudget.Usage> emailBudget() {
        return ResponseEntity.ok().cacheControl(CACHE).body(emailBudget.usage());
    }
}
