package com.autox.admin;

import com.autox.admin.AdminPros.AdminProRow;
import com.autox.admin.AdminPros.RejectProRequest;
import com.autox.admin.AdminUsers.AdminUserActionResult;
import com.autox.api.PageResponse;
import com.autox.user.CurrentUser;
import com.autox.user.ProVerificationStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.data.domain.PageRequest;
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
 * « Pro vérifié par AutoX »: the queue of professionals to verify, and the decision on each. The
 * rules are in {@link AdminUserService}; guarded by path and by {@code @PreAuthorize}, as the other
 * admin controllers are.
 */
@io.swagger.v3.oas.annotations.tags.Tag(name = "Admin", description = "Moderation. Requires the ADMIN role.")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/admin/pros")
@Validated
@PreAuthorize("hasRole('ADMIN')")
public class AdminProController {

    private static final int MAX_PAGE_SIZE = 100;

    private final AdminUserService service;

    public AdminProController(AdminUserService service) {
        this.service = service;
    }

    /**
     * Professionals by verification status: PENDING (the queue, oldest request first) unless asked
     * otherwise; APPROVED and REJECTED latest decision first.
     */
    @GetMapping
    public PageResponse<AdminProRow> proList(
            @RequestParam(defaultValue = "PENDING") ProVerificationStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        return PageResponse.of(service.pros(status, PageRequest.of(page, size)), Function.identity());
    }

    @PostMapping("/{id}/approve")
    public AdminUserActionResult approvePro(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return service.approvePro(CurrentUser.id(token), id);
    }

    /** {@code reason} is sent to the professional by e-mail, as written. */
    @PostMapping("/{id}/reject")
    public AdminUserActionResult rejectPro(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
                                           @Valid @RequestBody RejectProRequest request) {
        return service.rejectPro(CurrentUser.id(token), id, request.reason());
    }
}
