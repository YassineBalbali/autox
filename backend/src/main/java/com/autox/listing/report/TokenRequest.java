package com.autox.listing.report;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The token from a link in an e-mail. In the body, not the URL, so it stays out of the access logs. */
public record TokenRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotBlank @Size(max = 100) String token) {
}
