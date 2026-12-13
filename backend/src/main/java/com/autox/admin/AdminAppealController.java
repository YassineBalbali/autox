package com.autox.admin;

import com.autox.api.PageResponse;
import com.autox.moderation.AdminAppeal;
import com.autox.moderation.AppealDecisionRequest;
import com.autox.moderation.Appeals;
import com.autox.user.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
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

/** Appeals against moderation decisions (DSA Art. 20), for the administrators. */
@io.swagger.v3.oas.annotations.tags.Tag(name = "Admin", description = "Moderation. Requires the ADMIN role.")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/admin/appeals")
@Validated
@PreAuthorize("hasRole('ADMIN')")
public class AdminAppealController {

    private static final int MAX_PAGE_SIZE = 50;

    private final Appeals appeals;

    public AdminAppealController(Appeals appeals) {
        this.appeals = appeals;
    }

    /** Open appeals, oldest first. */
    @GetMapping
    public PageResponse<AdminAppeal> openAppeals(@AuthenticationPrincipal Jwt token,
                                                 @RequestParam(defaultValue = "0") @Min(0) int page,
                                                 @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        var items = appeals.open(CurrentUser.id(token), size, (long) page * size);
        return PageResponse.of(new PageImpl<>(items, PageRequest.of(page, size), appeals.countOpen()), item -> item);
    }

    /**
     * Decides an appeal: the decision stands, or it is undone. 409 when it is decided already, or
     * when the caller took the contested decision and another administrator can decide instead.
     */
    @PostMapping("/{id}/decision")
    public ResponseEntity<Void> decideAppeal(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
                                             @Valid @RequestBody AppealDecisionRequest request) {
        appeals.decide(CurrentUser.id(token), id, request.decision(), request.reasons());
        return ResponseEntity.noContent().build();
    }
}
