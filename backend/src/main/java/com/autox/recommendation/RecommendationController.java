package com.autox.recommendation;

import com.autox.api.error.ApiException;
import com.autox.search.ListingSearchService;
import com.autox.search.dto.PublicListingSummary;
import com.autox.user.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * « Pour vous » (docs/features-plan.md, section 6). Public: the device sends the ids of its
 * favourites and recently viewed listings, and the server answers and forgets. A POST, so the ids
 * are never in a URL or an access log. Unless {@code AUTOX_RECOMMENDATIONS_ENABLED} is on, the
 * capabilities say so and the rest is 404.
 */
@RestController
@Tag(name = "Recommendations", description = "« Pour vous »: listings close to the device's favourites and recent views. "
        + "Stateless; off, the capabilities say unavailable and the rest is 404.")
public class RecommendationController {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    private final RecommendationProperties properties;
    private final Recommender recommender;
    private final ListingSearchService search;
    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    public RecommendationController(RecommendationProperties properties, Recommender recommender,
                                    ListingSearchService search, NamedParameterJdbcTemplate jdbc, Clock clock) {
        this.properties = properties;
        this.recommender = recommender;
        this.search = search;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Schema(name = "RecommendationCapabilities")
    public record Capabilities(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean available) {
    }

    @Schema(name = "RecommendationRequest", description = "The device's favourites (most recent first, at most 50 read) "
            + "and recently viewed listings (most recent first, at most 20 read).")
    public record Request(@Size(max = 200) List<UUID> favourites, @Size(max = 50) List<UUID> viewed) {
    }

    @Schema(name = "Recommendation", description = "A result card, and why: the favourite or viewed listing it is close to.")
    public record Recommendation(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) PublicListingSummary listing,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID becauseListingId,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "Comme la Peugeot 208 que vous avez aimée") String reason) {
    }

    @Schema(name = "RecommendationResponse", description = "Three to twelve cards, best first, or none.")
    public record Response(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<Recommendation> listings) {
    }

    @Schema(name = "RecommendationSurface", enumAsRef = true)
    public enum Surface { FOR_YOU, SIMILAR }

    @Schema(name = "RecommendationClick", description = "Which kind of card was opened. Nothing else is sent or kept.")
    public record Click(@NotNull Surface surface) {
    }

    /** Whether the clients may show « Pour vous ». Public; always 200. */
    @Operation(operationId = "recommendationCapabilities")
    @GetMapping("/api/v1/listings/recommendations/capabilities")
    public Capabilities capabilities() {
        return new Capabilities(properties.enabled());
    }

    /** Listings close to the given ones: three to twelve, or none. Public; nothing is stored. */
    @Operation(operationId = "recommendations")
    @PostMapping("/api/v1/listings/recommendations")
    public Response recommend(@AuthenticationPrincipal Jwt token, @Valid @RequestBody Request request) {
        requireOn();
        UUID requester = token == null ? null : CurrentUser.id(token);
        List<Recommender.Pick> picks = recommender.recommend(request.favourites(), request.viewed(), requester);
        Map<UUID, PublicListingSummary> cards = search.liveSummaries(picks.stream().map(Recommender.Pick::listingId).toList())
                .stream().collect(Collectors.toMap(PublicListingSummary::id, Function.identity()));
        List<Recommendation> listings = picks.stream()
                .filter(pick -> cards.containsKey(pick.listingId()))
                .map(pick -> new Recommendation(cards.get(pick.listingId()), pick.becauseId(), reason(pick)))
                .toList();
        return new Response(listings.size() < Scoring.MIN_SHOWN ? List.of() : listings);
    }

    /**
     * Counts one click on a « Pour vous » or « Annonces similaires » card, for today in Paris (D13).
     * Only the day and the kind of card are kept.
     */
    @Operation(operationId = "countRecommendationClick")
    @PostMapping("/api/v1/listings/recommendations/clicks")
    public ResponseEntity<Void> click(@Valid @RequestBody Click click) {
        requireOn();
        jdbc.update("""
                INSERT INTO recommendation_click_day (day, surface, clicks) VALUES (:day, :surface, 1)
                ON CONFLICT (day, surface) DO UPDATE SET clicks = recommendation_click_day.clicks + 1""",
                new MapSqlParameterSource("day", LocalDate.now(clock.withZone(PARIS)))
                        .addValue("surface", click.surface().name()));
        return ResponseEntity.noContent().build();
    }

    /** « Comme la Peugeot 208 que vous avez aimée », « Proche de la Peugeot 208 que vous avez consultée ». */
    static String reason(Recommender.Pick pick) {
        return pick.becauseFavourite()
                ? "Comme la " + pick.becauseLabel() + " que vous avez aimée"
                : "Proche de la " + pick.becauseLabel() + " que vous avez consultée";
    }

    private void requireOn() {
        if (!properties.enabled()) {
            throw ApiException.notFound("Recommendations");
        }
    }
}
