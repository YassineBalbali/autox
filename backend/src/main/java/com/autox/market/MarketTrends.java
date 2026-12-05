package com.autox.market;

import com.autox.api.error.ApiException;
import com.autox.catalog.FuelType;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Tendances du marché (docs/features-plan.md, section 3): the figures, under the minimum sizes of
 * 3.4, each computed at most once per {@link MarketTrendsProperties#cacheTtl()} and key.
 */
@Service
public class MarketTrends {

    /** Past this many cached answers (a model and a fuel each), the cache starts again. */
    private static final int CACHE_LIMIT = 500;

    private record Cached(Object value, Instant computedAt) {
    }

    private final MarketTrendsRepository repository;
    private final MarketTrendsProperties properties;
    private final Clock clock;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    @Autowired
    public MarketTrends(MarketTrendsRepository repository, MarketTrendsProperties properties) {
        this(repository, properties, Clock.systemUTC());
    }

    MarketTrends(MarketTrendsRepository repository, MarketTrendsProperties properties, Clock clock) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
    }

    public MarketCapabilities capabilities() {
        return new MarketCapabilities(properties.enabled());
    }

    public MarketOverview overview(UUID makeId) {
        requireEnabled();
        if (makeId != null && !repository.makeExists(makeId)) {
            throw ApiException.notFound("Make");
        }
        return cached("overview:" + makeId, () -> {
            List<MarketTrendsRepository.Category> categories = repository.categories(makeId);
            int total = categories.stream().mapToInt(MarketTrendsRepository.Category::count).sum();
            int demo = categories.stream().mapToInt(MarketTrendsRepository.Category::demoCount).sum();
            return new MarketOverview(makeId, total, demo, total >= MarketStatistics.SHARES_MINIMUM,
                    shares(categories, MarketTrendsRepository.Category::fuel),
                    shares(categories, MarketTrendsRepository.Category::bodyType),
                    MarketMinimums.RULE, clock.instant());
        });
    }

    public List<MarketModel> models() {
        requireEnabled();
        return cached("models", () -> repository.modelsWithPages(MarketStatistics.MODEL_MINIMUM,
                MarketStatistics.MODEL_POINTS_MINIMUM, MarketStatistics.POINT_MINIMUM));
    }

    public MarketModelTrend model(UUID modelId, FuelType fuel) {
        requireEnabled();
        MarketTrendsRepository.Named named = repository.model(modelId)
                .orElseThrow(() -> ApiException.notFound("Model"));
        return cached("model:" + modelId + ":" + fuel, () -> trend(named, fuel));
    }

    private MarketModelTrend trend(MarketTrendsRepository.Named named, FuelType fuel) {
        List<MarketTrendsRepository.PricedListing> all = repository.priced(named.modelId());
        List<MarketShare> fuels = shares(all.stream()
                .map(listing -> new MarketTrendsRepository.Category(listing.fuel(), null, 1, 0)).toList(),
                MarketTrendsRepository.Category::fuel);
        List<MarketTrendsRepository.PricedListing> listings = fuel == null ? all
                : all.stream().filter(listing -> listing.fuel().equals(fuel.name())).toList();

        Map<Integer, List<Long>> byYear = new TreeMap<>();
        listings.forEach(listing -> byYear.computeIfAbsent(listing.year(), year -> new ArrayList<>())
                .add(listing.priceAmount()));
        List<MarketModelTrend.YearPoint> years = new ArrayList<>();
        byYear.forEach((year, prices) -> {
            if (prices.size() >= MarketStatistics.POINT_MINIMUM) {
                long[] values = prices.stream().mapToLong(Long::longValue).toArray();
                years.add(new MarketModelTrend.YearPoint(year, values.length,
                        MarketStatistics.toEuro(MarketStatistics.percentile(values, 0.5)),
                        MarketStatistics.toEuro(MarketStatistics.percentile(values, 0.25)),
                        MarketStatistics.toEuro(MarketStatistics.percentile(values, 0.75))));
            }
        });
        boolean enough = listings.size() >= MarketStatistics.MODEL_MINIMUM
                && years.size() >= MarketStatistics.MODEL_POINTS_MINIMUM;
        List<MarketModelTrend.PriceBin> histogram = null;
        if (listings.size() >= MarketStatistics.HISTOGRAM_MINIMUM) {
            histogram = MarketStatistics.histogram(listings.stream()
                            .mapToLong(MarketTrendsRepository.PricedListing::priceAmount).toArray())
                    .stream().map(bin -> new MarketModelTrend.PriceBin(bin.fromAmount(), bin.toAmount(), bin.count()))
                    .toList();
        }
        int demo = (int) listings.stream().filter(MarketTrendsRepository.PricedListing::demo).count();
        return new MarketModelTrend(named.makeId(), named.make(), named.modelId(), named.model(), fuel, "EUR",
                listings.size(), demo, enough, enough ? years : List.of(), histogram, fuels,
                MarketMinimums.RULE, clock.instant());
    }

    /**
     * Counts by one category, most first; categories under {@link MarketStatistics#CATEGORY_MINIMUM}
     * and listings without one go together as {@link MarketShare#OTHER}, last.
     */
    private static List<MarketShare> shares(List<MarketTrendsRepository.Category> categories,
                                            Function<MarketTrendsRepository.Category, String> code) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        int other = 0;
        for (MarketTrendsRepository.Category category : categories) {
            String value = code.apply(category);
            if (value == null || MarketShare.OTHER.equals(value)) {
                other += category.count();
            } else {
                counts.merge(value, category.count(), Integer::sum);
            }
        }
        List<MarketShare> shares = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (entry.getValue() >= MarketStatistics.CATEGORY_MINIMUM) {
                shares.add(new MarketShare(entry.getKey(), entry.getValue()));
            } else {
                other += entry.getValue();
            }
        }
        shares.sort(Comparator.comparingInt(MarketShare::count).reversed().thenComparing(MarketShare::code));
        if (other > 0) {
            shares.add(new MarketShare(MarketShare.OTHER, other));
        }
        return shares;
    }

    private void requireEnabled() {
        if (!properties.enabled()) {
            throw ApiException.notFound("Market trends");
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T cached(String key, Supplier<T> compute) {
        Instant now = clock.instant();
        Cached hit = cache.get(key);
        if (hit != null && now.isBefore(hit.computedAt().plus(ttl()))) {
            return (T) hit.value();
        }
        T value = compute.get();
        if (cache.size() >= CACHE_LIMIT) {
            cache.clear();
        }
        cache.put(key, new Cached(value, now));
        return value;
    }

    private Duration ttl() {
        return properties.cacheTtl();
    }
}
