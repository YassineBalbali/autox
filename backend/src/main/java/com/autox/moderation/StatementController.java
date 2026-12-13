package com.autox.moderation;

import com.autox.user.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The moderation decisions about the signed-in person, as they were sent to them. */
@io.swagger.v3.oas.annotations.tags.Tag(name = "Profile", description = "The signed-in account. Requires authentication.")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/me/decisions")
public class StatementController {

    private final Statements statements;
    private final Appeals appeals;

    public StatementController(Statements statements, Appeals appeals) {
        this.statements = statements;
        this.appeals = appeals;
    }

    /**
     * Contests one of the caller's decisions (DSA Art. 20): within six months, once, and not one
     * already undone (409). Another moderator decides; the answer comes by e-mail.
     */
    @PostMapping("/{id}/appeal")
    public AppealSummary contestDecision(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
                                         @Valid @RequestBody AppealRequest request) {
        return appeals.contestDecision(CurrentUser.id(token), id, request.text());
    }

    /** Every statement of reasons addressed to the caller, newest first. */
    @GetMapping
    public List<StatementOfReasons> myDecisions(@AuthenticationPrincipal Jwt token) {
        return statements.of(CurrentUser.id(token));
    }

    /** One of them; 404 if it is not the caller's. */
    @GetMapping("/{id}")
    public StatementOfReasons myDecision(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return statements.get(CurrentUser.id(token), id);
    }
}
