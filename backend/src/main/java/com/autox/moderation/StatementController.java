package com.autox.moderation;

import com.autox.user.CurrentUser;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The moderation decisions about the signed-in person, as they were sent to them. */
@io.swagger.v3.oas.annotations.tags.Tag(name = "Profile", description = "The signed-in account. Requires authentication.")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/me/decisions")
public class StatementController {

    private final Statements statements;

    public StatementController(Statements statements) {
        this.statements = statements;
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
