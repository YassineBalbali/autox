package com.autox.listing.report;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * A notice from someone not signed in (DSA Art. 16): as a report, with a name and an address,
 * which a link sent there confirms before the notice reaches the moderators.
 */
public record NoticeRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotBlank @Size(max = 100) String name,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotBlank @Email @Size(max = 255) String email,
        @NotNull ListingReportReason reason,
        @Size(max = 1000) String note,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotNull @AssertTrue Boolean goodFaith) {
}
