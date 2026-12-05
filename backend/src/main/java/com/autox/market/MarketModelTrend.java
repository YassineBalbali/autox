package com.autox.market;

import com.autox.catalog.FuelType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One model's asking prices: the median by year of first registration, and their spread.
 *
 * <p>The listings are the price indicator's population, without its narrowing to one engine and
 * one mileage band: live, for sale, used, not damaged, priced in euros. These are asking prices,
 * not what cars sold for, and the pages say so.
 *
 * @param fuel         the fuel asked for, or null for all
 * @param listingCount the listings behind these figures
 * @param demoCount    how many of them are the demo seed's
 * @param enough       whether the model has a page: {@code minimums.model} listings and
 *                     {@code minimums.modelPoints} years. Otherwise the points are empty
 * @param years        the years with at least {@code minimums.point} listings, oldest first; a year
 *                     with fewer is absent, and drawn as a gap
 * @param histogram    null under {@code minimums.histogram} listings
 * @param fuels        the model's listings by fuel, for choosing one, whatever {@code fuel} is
 */
@Schema(name = "MarketModelTrend")
public record MarketModelTrend(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID makeId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String make,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID modelId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String model,
        FuelType fuel,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String currencyCode,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int listingCount,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int demoCount,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean enough,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<YearPoint> years,
        List<PriceBin> histogram,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<MarketShare> fuels,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) MarketMinimums minimums,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant generatedAt) {

    /**
     * One year of first registration.
     *
     * @param medianAmount the median asking price, in cents, rounded to the euro
     * @param lowAmount    the 25th percentile
     * @param highAmount   the 75th percentile
     */
    @Schema(name = "MarketYearPoint")
    public record YearPoint(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int year,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int count,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long medianAmount,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long lowAmount,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long highAmount) {
    }

    /**
     * One bar of the spread: prices from {@code fromAmount} up to, not including, {@code toAmount}.
     * The first bin has no lower end and the last no upper end.
     */
    @Schema(name = "MarketPriceBin")
    public record PriceBin(
            Long fromAmount,
            Long toAmount,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int count) {
    }
}
