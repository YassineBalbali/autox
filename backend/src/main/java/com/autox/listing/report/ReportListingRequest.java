package com.autox.listing.report;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * A report from someone signed in (DSA Art. 16).
 *
 * @param note      the explanation: optional, except with {@code ILLEGAL_CONTENT} (why it is illegal) and
 *                  {@code OTHER} (what is wrong)
 * @param goodFaith « Je déclare de bonne foi que les informations sont exactes », which must be ticked
 */
public record ReportListingRequest(
        @NotNull ListingReportReason reason,
        @Size(max = 1000) String note,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotNull @AssertTrue Boolean goodFaith) {
}
