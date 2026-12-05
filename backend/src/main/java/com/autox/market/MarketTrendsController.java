package com.autox.market;

import com.autox.catalog.FuelType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tendances du marché (docs/features-plan.md, M1). Public, read-only, rate-limited per address
 * like the rest of the public read API. Unless {@code AUTOX_MARKET_TRENDS_ENABLED} is on, the
 * capabilities say so and every figure is 404.
 */
@RestController
@RequestMapping("/api/v1/market")
@Tag(name = "Market trends", description = "Tendances du marché: aggregates of live listings' asking prices. "
        + "No authentication. Off, the capabilities say unavailable and the figures are 404.")
public class MarketTrendsController {

    /** Browsers and proxies may reuse a figure as long as the server does. */
    private static final CacheControl SHARED = CacheControl.maxAge(Duration.ofMinutes(15)).cachePublic();

    private final MarketTrends trends;

    public MarketTrendsController(MarketTrends trends) {
        this.trends = trends;
    }

    /** Whether the page can be offered. Always 200. */
    @Operation(operationId = "marketCapabilities")
    @GetMapping("/capabilities")
    public MarketCapabilities capabilities() {
        return trends.capabilities();
    }

    /** Live sale listings by fuel and body type, for every make or one. 404 for an unknown make. */
    @Operation(operationId = "marketOverview")
    @GetMapping("/overview")
    public ResponseEntity<MarketOverview> overview(@RequestParam(required = false) UUID makeId) {
        return ResponseEntity.ok().cacheControl(SHARED).body(trends.overview(makeId));
    }

    /** The models with enough listings for their own trends, by make then model. */
    @Operation(operationId = "marketModels")
    @GetMapping("/models")
    public ResponseEntity<List<MarketModel>> models() {
        return ResponseEntity.ok().cacheControl(SHARED).body(trends.models());
    }

    /**
     * One model's median asking price by year of first registration, and the spread of its prices,
     * optionally for one fuel. 404 for an unknown model; a model without enough listings answers
     * with {@code enough} false.
     */
    @Operation(operationId = "marketModel")
    @GetMapping("/models/{modelId}")
    public ResponseEntity<MarketModelTrend> model(@PathVariable UUID modelId,
                                                  @RequestParam(required = false) FuelType fuel) {
        return ResponseEntity.ok().cacheControl(SHARED).body(trends.model(modelId, fuel));
    }
}
