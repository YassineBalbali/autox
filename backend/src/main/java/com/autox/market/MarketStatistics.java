package com.autox.market;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The arithmetic of the trends, apart from the database so each rule has its own test.
 *
 * <p>Percentiles interpolate linearly between the two nearest values, as PostgreSQL's
 * {@code percentile_cont} does: the price indicator's and La Cote's medians are that function's,
 * so the same listings give the same median on every page.
 */
final class MarketStatistics {

    /** The fewest listings for a point, a model's page, a histogram and shares (docs/features-plan.md, 3.4). */
    static final int POINT_MINIMUM = 5;
    static final int MODEL_MINIMUM = 10;
    static final int MODEL_POINTS_MINIMUM = 2;
    static final int HISTOGRAM_MINIMUM = 20;
    static final int SHARES_MINIMUM = 30;
    /** Categories with fewer listings are counted as « Autres ». */
    static final int CATEGORY_MINIMUM = 3;

    static final int BINS = 8;
    /** Bin edges are multiples of 500 €, in cents. */
    static final long EDGE_STEP = 50_000L;

    private MarketStatistics() {
    }

    /** The {@code fraction} percentile (0 to 1) of {@code values}, which need not be sorted. */
    static double percentile(long[] values, double fraction) {
        if (values.length == 0) {
            throw new IllegalArgumentException("No values");
        }
        long[] sorted = values.clone();
        Arrays.sort(sorted);
        double position = fraction * (sorted.length - 1);
        int below = (int) Math.floor(position);
        int above = (int) Math.ceil(position);
        return sorted[below] + (position - below) * (sorted[above] - sorted[below]);
    }

    /** An amount in cents, rounded to the whole euro. */
    static long toEuro(double cents) {
        return Math.round(cents / 100) * 100;
    }

    /** One bin: from (inclusive) to (exclusive), either end null when open. */
    record Bin(Long fromAmount, Long toAmount, int count) {
    }

    /**
     * Up to eight bins of equal width between the 5th and 95th percentiles, the edges rounded to 500 €
     * and the two ends open, so one car priced far off does not squeeze the rest into one bar.
     * Every price falls in exactly one bin. With all prices within one step, a single bin.
     */
    static List<Bin> histogram(long[] prices) {
        long low = Math.floorDiv((long) percentile(prices, 0.05), EDGE_STEP) * EDGE_STEP;
        long high = ceilTo((long) Math.ceil(percentile(prices, 0.95)), EDGE_STEP);
        long width = Math.max(EDGE_STEP, ceilTo(ceilDiv(high - low, BINS), EDGE_STEP));
        int bins = (int) Math.max(1, Math.min(BINS, ceilDiv(high - low, width)));
        int[] counts = new int[bins];
        for (long price : prices) {
            int index = (int) Math.floorDiv(price - low, width);
            counts[Math.max(0, Math.min(bins - 1, index))]++;
        }
        List<Bin> result = new ArrayList<>(bins);
        for (int i = 0; i < bins; i++) {
            Long from = i == 0 ? null : low + i * width;
            Long to = i == bins - 1 ? null : low + (i + 1) * width;
            result.add(new Bin(from, to, counts[i]));
        }
        return result;
    }

    private static long ceilTo(long value, long step) {
        return ceilDiv(value, step) * step;
    }

    private static long ceilDiv(long value, long divisor) {
        return -Math.floorDiv(-value, divisor);
    }
}
