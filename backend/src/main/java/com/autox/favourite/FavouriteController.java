package com.autox.favourite;

import com.autox.api.error.ApiException;
import com.autox.user.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Favourites on the account (docs/features-plan.md, section 5). Signed out, favourites stay on the
 * device, as before. Unless {@code AUTOX_FAVOURITES_SYNC_ENABLED} is on, the capabilities say so and
 * the account's endpoints are 404; the e-mail's unsubscribe link always works.
 */
@RestController
@Tag(name = "Favourites", description = "Favourites kept on the account, and price-drop alerts.")
public class FavouriteController {

    private final FavouritesProperties properties;
    private final FavouriteStore store;
    private final PriceDrops drops;
    private final Clock clock;

    public FavouriteController(FavouritesProperties properties, FavouriteStore store, PriceDrops drops, Clock clock) {
        this.properties = properties;
        this.store = store;
        this.drops = drops;
        this.clock = clock;
    }

    @Schema(name = "FavouritesCapabilities")
    public record Capabilities(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean available,
                               @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int limit) {
    }

    @Schema(name = "FavouriteMergeRequest", description = "The device's favourites, at sign-in.")
    public record MergeRequest(@NotNull @Size(max = 400) List<FavouriteStore.@Valid @NotNull MergeItem> items) {
    }

    @Schema(name = "FavouriteUnsubscribeRequest")
    public record UnsubscribeRequest(@NotBlank @Size(max = 200) String token) {
    }

    /** Whether favourites follow the account. Public; always 200. */
    @Operation(operationId = "favouritesCapabilities")
    @GetMapping("/api/v1/favourites/capabilities")
    public Capabilities capabilities() {
        return new Capabilities(properties.enabled(), FavouriteStore.LIMIT);
    }

    @Operation(operationId = "listMyFavourites")
    @SecurityRequirement(name = "bearerAuth")
    @GetMapping("/api/v1/me/favourites")
    public List<FavouriteStore.Favourite> list(@AuthenticationPrincipal Jwt token) {
        requireOn();
        return store.of(CurrentUser.id(token));
    }

    /** Follows a listing at its current price; idempotent. 404 if it is not online. */
    @Operation(operationId = "addMyFavourite")
    @SecurityRequirement(name = "bearerAuth")
    @PutMapping("/api/v1/me/favourites/{listingId}")
    public FavouriteStore.Favourite add(@AuthenticationPrincipal Jwt token, @PathVariable UUID listingId) {
        requireOn();
        return store.add(CurrentUser.id(token), listingId);
    }

    @Operation(operationId = "removeMyFavourite")
    @SecurityRequirement(name = "bearerAuth")
    @DeleteMapping("/api/v1/me/favourites/{listingId}")
    public ResponseEntity<Void> remove(@AuthenticationPrincipal Jwt token, @PathVariable UUID listingId) {
        requireOn();
        store.remove(CurrentUser.id(token), listingId);
        return ResponseEntity.noContent().build();
    }

    /**
     * At sign-in: the device's favourites join the account's (a union, the newest 200 kept). Returns
     * the account's favourites after the merge. Idempotent.
     */
    @Operation(operationId = "mergeMyFavourites")
    @SecurityRequirement(name = "bearerAuth")
    @PostMapping("/api/v1/me/favourites/merge")
    public List<FavouriteStore.Favourite> merge(@AuthenticationPrincipal Jwt token,
                                                @Valid @RequestBody MergeRequest request) {
        requireOn();
        return store.merge(CurrentUser.id(token), request.items(), clock.instant());
    }

    /**
     * Turns the price-drop e-mail off, from its link. No credentials: the signed token is the
     * authority. 400 {@code INVALID_UNSUBSCRIBE_TOKEN} if it was not signed here.
     */
    @Operation(operationId = "unsubscribeFromPriceDrops")
    @PostMapping("/api/v1/favourites/unsubscribe")
    public ResponseEntity<Void> unsubscribe(@Valid @RequestBody UnsubscribeRequest request) {
        if (!drops.unsubscribe(request.token())) {
            throw ApiException.invalidUnsubscribeToken();
        }
        return ResponseEntity.noContent().build();
    }

    private void requireOn() {
        if (!properties.enabled()) {
            throw ApiException.notFound("Favourites");
        }
    }
}
