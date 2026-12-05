package com.autox.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.autox.api.error.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MarketTrendsTest {

    private final MarketTrendsRepository repository = mock(MarketTrendsRepository.class);
    private Instant now = Instant.parse("2026-12-05T10:00:00Z");
    private final Clock clock = new Clock() {
        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    };

    @Test
    @DisplayName("an answer is reused for the cache's lifetime, then computed again")
    void cached() {
        when(repository.modelsWithPages(anyInt(), anyInt(), anyInt())).thenReturn(List.of());
        MarketTrends trends = new MarketTrends(repository, new MarketTrendsProperties(true, Duration.ofMinutes(15)), clock);

        trends.models();
        now = now.plus(Duration.ofMinutes(14));
        trends.models();
        verify(repository, times(1)).modelsWithPages(anyInt(), anyInt(), anyInt());

        now = now.plus(Duration.ofMinutes(1));
        trends.models();
        verify(repository, times(2)).modelsWithPages(anyInt(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("off, the capabilities say so and no figure is computed")
    void off() {
        MarketTrends trends = new MarketTrends(repository, new MarketTrendsProperties(false, null), clock);

        assertThat(trends.capabilities().available()).isFalse();
        assertThatThrownBy(trends::models).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> trends.overview(null)).isInstanceOf(ApiException.class);
        verify(repository, never()).modelsWithPages(anyInt(), anyInt(), anyInt());
    }
}
