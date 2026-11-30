package com.autox.assistant;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Whether Assistant AutoX can take a turn now. Answered whether the assistant is on or off: off, it
 * is {@code available: false} with reason {@code DISABLED}, and a client offers nothing. A 200
 * rather than a 404, so a visit to a site with the assistant off logs no failed request; the turn
 * endpoint stays 404 when off.
 *
 * @param available false when today's budget is spent: the entry point is shown disabled, with a
 *                  link to the ordinary search (docs/assistant-plan.md, D2); false too when off
 * @param reason    why not, when not available
 */
@Schema(name = "AssistantCapabilities")
public record AssistantCapabilities(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean available,
        Unavailable reason,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int maxMessageLength,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int maxTurns) {

    @Schema(name = "AssistantUnavailableReason", enumAsRef = true)
    public enum Unavailable {
        /** Today's token budget is spent, or the provider refused for quota. */
        BUSY,
        /** Switched off, or no planner configured: there is no assistant on this server. */
        DISABLED
    }
}
