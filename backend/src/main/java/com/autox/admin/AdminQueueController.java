package com.autox.admin;

import com.autox.listing.dto.ModerationNoteRequest;
import com.autox.moderation.AdminAppeal;
import com.autox.moderation.queue.ModerationQueue;
import com.autox.moderation.queue.QueueFilter;
import com.autox.moderation.queue.QueueItem;
import com.autox.moderation.queue.QueueListing;
import com.autox.moderation.queue.QueueMessage;
import com.autox.moderation.queue.QueuePage;
import com.autox.user.CurrentUser;
import com.autox.user.UserRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * « Modération »: one queue for listings awaiting review, reports on listings and messages,
 * detection's flags and appeals. The decisions themselves are the existing endpoints'.
 */
@io.swagger.v3.oas.annotations.tags.Tag(name = "Admin", description = "Moderation. Requires the ADMIN role.")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/admin/queue")
@Validated
@PreAuthorize("hasRole('ADMIN')")
public class AdminQueueController {

    private static final int MAX_PAGE_SIZE = 50;

    private final ModerationQueue queue;

    public AdminQueueController(ModerationQueue queue) {
        this.queue = queue;
    }

    /** The queue: highest priority first, then the oldest. Every filter optional. */
    @GetMapping
    public QueuePage moderationQueue(
            @RequestParam(required = false) QueueItem.Source source,
            @RequestParam(required = false) @Pattern(regexp = "[A-Z_]{1,32}") String reason,
            @RequestParam(required = false) UserRole role,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        return queue.list(new QueueFilter(source, reason, role), page, size);
    }

    /** A listing's detail panel: the listing with detection's reasons, its open reports, its seller's history. */
    @GetMapping("/listings/{id}")
    public QueueListing moderationQueueListing(@PathVariable UUID id) {
        return queue.listing(id);
    }

    /** A reported message's detail panel. 404 when no report on it is open. */
    @GetMapping("/messages/{id}")
    public QueueMessage moderationQueueMessage(@PathVariable UUID id) {
        return queue.message(id);
    }

    /** An open appeal. 404 when decided. */
    @GetMapping("/appeals/{id}")
    public AdminAppeal moderationQueueAppeal(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return queue.appeal(CurrentUser.id(token), id);
    }

    /** An account's detail panel: the step suggested about it, and what it rests on. */
    @GetMapping("/accounts/{id}")
    public com.autox.moderation.queue.QueueAccount moderationQueueAccount(@PathVariable UUID id) {
        return queue.account(id);
    }

    /** What applying or dismissing a step takes: the step, as a guard, and the moderator's words. */
    public record AccountStepRequest(@jakarta.validation.constraints.NotNull com.autox.moderation.queue.AccountStep step,
                                     @jakarta.validation.constraints.Size(max = 1000) String message) {
    }

    /**
     * Applies the step suggested: a warning, a suspension, or reports at the bottom for 90 days. The person
     * receives a statement of reasons with {@code message}, if any, and can contest it. 409 when that step
     * is not suggested now.
     */
    @PostMapping("/accounts/{id}/apply")
    public ResponseEntity<Void> applyAccountStep(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
                                                 @Valid @RequestBody AccountStepRequest request) {
        queue.applyStep(CurrentUser.id(token), id, request.step(), request.message());
        return ResponseEntity.noContent().build();
    }

    /** « Ne rien faire »: the suggestion goes until something new calls for it. {@code message}: an internal note. */
    @PostMapping("/accounts/{id}/dismiss")
    public ResponseEntity<Void> dismissAccountStep(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
                                                   @Valid @RequestBody AccountStepRequest request) {
        queue.dismissStep(CurrentUser.id(token), id, request.step(), request.message());
        return ResponseEntity.noContent().build();
    }

    /**
     * The listing stays: accepted if it awaits review, its open reports dismissed (each reporter told).
     * 409 when there is nothing to decide.
     */
    @PostMapping("/listings/{id}/keep")
    public ResponseEntity<Void> keepListing(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
                                            @Valid @RequestBody(required = false) ModerationNoteRequest request) {
        queue.keep(CurrentUser.id(token), id, request == null ? null : request.note());
        return ResponseEntity.noContent().build();
    }
}
