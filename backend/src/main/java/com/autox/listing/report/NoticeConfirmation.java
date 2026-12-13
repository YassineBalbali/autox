package com.autox.listing.report;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** A notice confirmed: it has reached the moderators. */
public record NoticeConfirmation(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID listingId,
        String listingTitle) {
}
