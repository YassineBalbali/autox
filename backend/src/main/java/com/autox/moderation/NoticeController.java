package com.autox.moderation;

import com.autox.listing.report.ListingReportService;
import com.autox.listing.report.NoticeConfirmation;
import com.autox.listing.report.NoticeRequest;
import com.autox.listing.report.TokenRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Notice and action for everyone (DSA Art. 16, 20): a notice from someone not signed in and its
 * confirmation, and the appeal against a dismissed report. No account: the links in the e-mails
 * are the authority.
 */
@io.swagger.v3.oas.annotations.tags.Tag(name = "Moderation", description = "Notices and appeals. No account needed.")
@RestController
public class NoticeController {

    private final ListingReportService reports;
    private final Appeals appeals;

    public NoticeController(ListingReportService reports, Appeals appeals) {
        this.reports = reports;
        this.appeals = appeals;
    }

    /**
     * A notice about a listing from someone not signed in. 202: a link is sent to the address,
     * and the notice reaches the moderators once it is opened. 429 past five an hour.
     */
    @PostMapping("/api/v1/listings/{listingId}/notice")
    public ResponseEntity<Void> noticeListing(@PathVariable UUID listingId, @Valid @RequestBody NoticeRequest request,
                                              HttpServletRequest http) {
        reports.notice(listingId, request, http.getRemoteAddr());
        return ResponseEntity.accepted().build();
    }

    /** The link in the confirmation e-mail. 404 when it expired, was used, or is unknown. */
    @PostMapping("/api/v1/notices/confirm")
    public NoticeConfirmation confirmNotice(@Valid @RequestBody TokenRequest request) {
        return reports.confirm(request.token());
    }

    /** What the link in an outcome e-mail lets its holder contest. 404 for an unknown link. */
    @PostMapping("/api/v1/report-appeals/lookup")
    public ReportAppealView reportAppeal(@Valid @RequestBody TokenRequest request) {
        return appeals.report(request.token());
    }

    /** Contests a dismissed report: within six months, once (409 otherwise). */
    @PostMapping("/api/v1/report-appeals")
    public AppealSummary contestReport(@Valid @RequestBody ReportAppealRequest request) {
        return appeals.contestReport(request.token(), request.text());
    }
}
