package com.autox.market;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MarketStatisticsTest {

    @Test
    @DisplayName("percentiles interpolate between the nearest values, as PostgreSQL's percentile_cont does")
    void percentileCont() {
        long[] values = {400, 100, 300, 200};
        assertThat(MarketStatistics.percentile(values, 0.5)).isEqualTo(250.0);
        assertThat(MarketStatistics.percentile(values, 0.25)).isEqualTo(175.0);
        assertThat(MarketStatistics.percentile(values, 0.75)).isEqualTo(325.0);
        assertThat(MarketStatistics.percentile(new long[] {7}, 0.5)).isEqualTo(7.0);
    }

    @Test
    @DisplayName("an amount is rounded to the whole euro")
    void toEuro() {
        assertThat(MarketStatistics.toEuro(1_234_549.0)).isEqualTo(1_234_500L);
        assertThat(MarketStatistics.toEuro(1_234_550.0)).isEqualTo(1_234_600L);
    }

    @Test
    @DisplayName("eight bins on 500 € edges, open at both ends, every price in exactly one")
    void histogram() {
        // 8 000 € to 17 500 € in steps of 500 €, and one far off at 40 000 €.
        long[] prices = LongStream.concat(LongStream.rangeClosed(16, 35).map(step -> step * 50_000L),
                LongStream.of(4_000_000L)).toArray();
        List<MarketStatistics.Bin> bins = MarketStatistics.histogram(prices);

        assertThat(bins).hasSizeBetween(2, MarketStatistics.BINS);
        assertThat(bins.getFirst().fromAmount()).isNull();
        assertThat(bins.getLast().toAmount()).isNull();
        assertThat(bins.stream().mapToInt(MarketStatistics.Bin::count).sum()).isEqualTo(prices.length);
        for (int i = 0; i < bins.size() - 1; i++) {
            assertThat(bins.get(i).toAmount()).isEqualTo(bins.get(i + 1).fromAmount());
            assertThat(bins.get(i).toAmount() % MarketStatistics.EDGE_STEP).isZero();
        }
        // The car at 40 000 € is in the last, open bin rather than stretching the others.
        assertThat(bins.getLast().fromAmount()).isLessThanOrEqualTo(1_750_000L);
        assertThat(bins.getFirst().toAmount()).isLessThanOrEqualTo(1_000_000L);
    }

    @Test
    @DisplayName("prices all the same give one bin")
    void oneBin() {
        List<MarketStatistics.Bin> bins = MarketStatistics.histogram(LongStream.generate(() -> 1_000_000L).limit(20).toArray());
        assertThat(bins).containsExactly(new MarketStatistics.Bin(null, null, 20));
    }
}
