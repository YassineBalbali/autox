package com.autox.moderation;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** A moderator's answer to an appeal: the decision, and the reasons the appellant receives. */
public record AppealDecisionRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotNull AppealDecision decision,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotBlank @Size(max = 2000) String reasons) {
}
