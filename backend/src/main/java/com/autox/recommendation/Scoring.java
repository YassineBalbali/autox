package com.autox.recommendation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The « Pour vous » score (docs/features-plan.md, 6.2): pure arithmetic over listing features, so
 * it is tested without a database. Every term is between 0 and 1 and the weights add up to 1.
 */
final class Scoring {

    static final double SAME_MODEL = 0.25;
    static final double SAME_MAKE = 0.10;
    static final double SAME_BODY = 0.15;
    static final double SAME_FUEL = 0.10;
    static final double SAME_GEARBOX = 0.05;
    static final double PRICE = 0.15;
    static final double YEAR = 0.10;
    static final double MILEAGE = 0.05;
    static final double POWER = 0.05;

    /** A favourite's weight; a viewed listing's is {@link #VIEWED_WEIGHT} × {@link #VIEWED_FADE}^rank. */
    static final double FAVOURITE_WEIGHT = 1.0;
    static final double VIEWED_WEIGHT = 0.5;
    static final double VIEWED_FADE = 0.85;

    /** Each other seed this similar adds this much, up to {@link #AGREEMENT_CAP}. */
    static final double AGREEMENT_SIMILARITY = 0.6;
    static final double AGREEMENT_BONUS = 0.05;
    static final double AGREEMENT_CAP = 0.15;

    /** Under this, a candidate is not recommended. */
    static final double THRESHOLD = 0.45;
    static final int PER_MODEL = 2;
    static final int MAX_SHOWN = 12;
    static final int MIN_SHOWN = 3;

    private Scoring() {
    }

    /** What the score reads of a listing. {@code modelKey} is the catalogue model, or the free text lower-cased. */
    record Features(UUID id, String makeKey, String modelKey, String label, String body, String fuel, String gearbox,
                    long price, int year, int mileage, Integer power) {
    }

    enum Role { FAVOURITE, VIEWED }

    record Seed(Features listing, Role role, double weight) {
    }

    record Scored(Features candidate, double score, Seed because) {
    }

    /** The seeds' weights: favourites first, at 1; views fading with their rank; a listing both counts once, as a favourite. */
    static List<Seed> seeds(List<Features> favourites, List<Features> viewed) {
        List<Seed> seeds = new ArrayList<>();
        java.util.Set<UUID> seen = new java.util.HashSet<>();
        for (Features favourite : favourites) {
            if (seen.add(favourite.id())) {
                seeds.add(new Seed(favourite, Role.FAVOURITE, FAVOURITE_WEIGHT));
            }
        }
        int rank = 0;
        for (Features view : viewed) {
            if (seen.add(view.id())) {
                seeds.add(new Seed(view, Role.VIEWED, VIEWED_WEIGHT * Math.pow(VIEWED_FADE, rank)));
            }
            rank++;
        }
        return seeds;
    }

    /** How alike two listings are, from 0 to 1. */
    static double similarity(Features seed, Features candidate) {
        double score = 0;
        score += SAME_MODEL * same(seed.modelKey(), candidate.modelKey());
        score += SAME_MAKE * same(seed.makeKey(), candidate.makeKey());
        score += SAME_BODY * same(seed.body(), candidate.body());
        score += SAME_FUEL * same(seed.fuel(), candidate.fuel());
        score += SAME_GEARBOX * same(seed.gearbox(), candidate.gearbox());
        score += PRICE * priceTerm(seed.price(), candidate.price());
        score += YEAR * (1 - Math.min(1, Math.abs(seed.year() - candidate.year()) / 4.0));
        score += MILEAGE * (1 - Math.min(1, Math.abs(seed.mileage() - candidate.mileage()) / 60_000.0));
        score += POWER * powerTerm(seed.power(), candidate.power());
        return score;
    }

    /** 1 at the same price, 0 at 40 % apart, on a log scale so dearer and cheaper weigh alike. */
    static double priceTerm(long seed, long candidate) {
        if (seed <= 0 || candidate <= 0) {
            return 0;
        }
        return 1 - Math.min(1, Math.abs(Math.log((double) candidate / seed)) / Math.log(1.4));
    }

    static double powerTerm(Integer seed, Integer candidate) {
        if (seed == null || candidate == null || seed <= 0) {
            return 0.5;
        }
        return 1 - Math.min(1, Math.abs(seed - candidate) / (0.3 * seed));
    }

    /**
     * The best seed's weighted similarity, plus {@link #AGREEMENT_BONUS} for each other seed the
     * candidate is close to. Null when that seed's own similarity, with the bonus, is under
     * {@link #THRESHOLD}: the weight orders the cards, it does not keep a person who only looked
     * from getting any.
     */
    static Scored score(Features candidate, List<Seed> seeds) {
        Seed best = null;
        double bestScore = -1;
        int agreeing = 0;
        for (Seed seed : seeds) {
            double similarity = similarity(seed.listing(), candidate);
            if (similarity > AGREEMENT_SIMILARITY) {
                agreeing++;
            }
            double weighted = seed.weight() * similarity;
            if (weighted > bestScore) {
                bestScore = weighted;
                best = seed;
            }
        }
        if (best == null) {
            return null;
        }
        double bestSimilarity = similarity(best.listing(), candidate);
        int others = Math.max(0, agreeing - (bestSimilarity > AGREEMENT_SIMILARITY ? 1 : 0));
        double bonus = Math.min(AGREEMENT_CAP, AGREEMENT_BONUS * others);
        return bestSimilarity + bonus < THRESHOLD ? null : new Scored(candidate, bestScore + bonus, best);
    }

    /** The best, at most {@link #PER_MODEL} per model and {@link #MAX_SHOWN} in all; none when fewer than {@link #MIN_SHOWN}. */
    static List<Scored> select(List<Features> candidates, List<Seed> seeds) {
        List<Scored> scored = candidates.stream()
                .map(candidate -> score(candidate, seeds))
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingDouble(Scored::score).reversed()
                        .thenComparing(chosen -> chosen.candidate().id()))
                .toList();
        Map<String, Integer> perModel = new HashMap<>();
        List<Scored> chosen = new ArrayList<>();
        for (Scored candidate : scored) {
            String model = candidate.candidate().modelKey();
            if (perModel.merge(model, 1, Integer::sum) > PER_MODEL) {
                continue;
            }
            chosen.add(candidate);
            if (chosen.size() == MAX_SHOWN) {
                break;
            }
        }
        return chosen.size() < MIN_SHOWN ? List.of() : chosen;
    }

    private static int same(String a, String b) {
        return a != null && a.equals(b) ? 1 : 0;
    }
}
