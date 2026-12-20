package com.autox.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The « Pour vous » arithmetic, without a database. */
class ScoringTest {

    private static Scoring.Features car(String make, String model, String body, String fuel, long euros, int year) {
        return new Scoring.Features(UUID.randomUUID(), make, make + "/" + model, make + " " + model, body, fuel,
                "MANUAL", euros * 100, year, (2026 - year) * 13_000, 100);
    }

    @Test
    @DisplayName("the weights add up to one, and a listing is wholly like itself")
    void weights() {
        double sum = Scoring.SAME_MODEL + Scoring.SAME_MAKE + Scoring.SAME_BODY + Scoring.SAME_FUEL
                + Scoring.SAME_GEARBOX + Scoring.PRICE + Scoring.YEAR + Scoring.MILEAGE + Scoring.POWER;
        assertThat(sum).isCloseTo(1.0, within(1e-9));
        Scoring.Features clio = car("renault", "clio", "HATCHBACK", "PETROL", 12_000, 2022);
        assertThat(Scoring.similarity(clio, clio)).isCloseTo(1.0, within(1e-9));
    }

    @Test
    @DisplayName("price: 1 at the same price, 0 from 40 % apart, alike dearer and cheaper")
    void price() {
        assertThat(Scoring.priceTerm(10_000, 10_000)).isEqualTo(1.0);
        assertThat(Scoring.priceTerm(10_000, 14_000)).isCloseTo(0.0, within(1e-9));
        assertThat(Scoring.priceTerm(14_000, 10_000)).isCloseTo(0.0, within(1e-9));
        assertThat(Scoring.priceTerm(10_000, 12_000)).isCloseTo(Scoring.priceTerm(12_000, 10_000), within(1e-9));
        assertThat(Scoring.priceTerm(0, 10_000)).isZero();
    }

    @Test
    @DisplayName("power: half when unknown")
    void power() {
        assertThat(Scoring.powerTerm(null, 100)).isEqualTo(0.5);
        assertThat(Scoring.powerTerm(100, null)).isEqualTo(0.5);
        assertThat(Scoring.powerTerm(100, 100)).isEqualTo(1.0);
        assertThat(Scoring.powerTerm(100, 130)).isCloseTo(0.0, within(1e-9));
    }

    @Test
    @DisplayName("seeds: favourites at 1, views fading by rank, a listing both counted once as a favourite")
    void seeds() {
        Scoring.Features a = car("renault", "clio", "HATCHBACK", "PETROL", 12_000, 2022);
        Scoring.Features b = car("peugeot", "208", "HATCHBACK", "PETROL", 13_000, 2022);
        Scoring.Features c = car("vw", "polo", "HATCHBACK", "PETROL", 12_500, 2021);
        List<Scoring.Seed> seeds = Scoring.seeds(List.of(a), List.of(a, b, c));
        assertThat(seeds).extracting(Scoring.Seed::role)
                .containsExactly(Scoring.Role.FAVOURITE, Scoring.Role.VIEWED, Scoring.Role.VIEWED);
        assertThat(seeds.get(0).weight()).isEqualTo(1.0);
        assertThat(seeds.get(1).weight()).isCloseTo(0.5 * 0.85, within(1e-9));
        assertThat(seeds.get(2).weight()).isCloseTo(0.5 * 0.85 * 0.85, within(1e-9));
    }

    @Test
    @DisplayName("the threshold reads the seed's similarity, so a person who only looked still gets cards")
    void viewedOnly() {
        Scoring.Features seen = car("renault", "clio", "HATCHBACK", "PETROL", 12_000, 2022);
        Scoring.Features close = car("peugeot", "208", "HATCHBACK", "PETROL", 12_500, 2021);
        Scoring.Scored scored = Scoring.score(close, Scoring.seeds(List.of(), List.of(seen)));
        assertThat(scored).isNotNull();
        assertThat(scored.score()).isLessThan(Scoring.THRESHOLD);
    }

    @Test
    @DisplayName("a car unlike every seed is left out; a favourite wins over a view at the same likeness")
    void because() {
        Scoring.Features liked = car("renault", "clio", "HATCHBACK", "PETROL", 12_000, 2022);
        Scoring.Features seen = car("renault", "clio", "HATCHBACK", "PETROL", 12_000, 2022);
        Scoring.Features van = car("citroen", "jumpy", "VAN", "DIESEL", 30_000, 2015);
        List<Scoring.Seed> seeds = Scoring.seeds(List.of(liked), List.of(seen));
        assertThat(Scoring.score(van, seeds)).isNull();
        Scoring.Features close = car("renault", "clio", "HATCHBACK", "PETROL", 12_200, 2022);
        assertThat(Scoring.score(close, seeds).because().role()).isEqualTo(Scoring.Role.FAVOURITE);
    }

    @Test
    @DisplayName("select: at most two per model and twelve in all, best first, none under three")
    void select() {
        Scoring.Features liked = car("renault", "clio", "HATCHBACK", "PETROL", 12_000, 2022);
        List<Scoring.Seed> seeds = Scoring.seeds(List.of(liked), List.of());
        List<Scoring.Features> candidates = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            candidates.add(car("renault", "clio", "HATCHBACK", "PETROL", 12_000 + i * 100, 2022));
        }
        String[] models = {"208", "polo", "yaris", "corsa", "ibiza", "fabia", "i20", "rio", "sandero", "c3"};
        for (String model : models) {
            candidates.add(car("other-" + model, model, "HATCHBACK", "PETROL", 12_300, 2022));
        }
        List<Scoring.Scored> chosen = Scoring.select(candidates, seeds);
        assertThat(chosen).hasSize(Scoring.MAX_SHOWN);
        assertThat(chosen.stream().filter(s -> s.candidate().modelKey().equals("renault/clio"))).hasSize(2);
        assertThat(chosen).isSortedAccordingTo((x, y) -> Double.compare(y.score(), x.score()));
        assertThat(Scoring.select(candidates, seeds)).extracting(s -> s.candidate().id())
                .containsExactlyElementsOf(chosen.stream().map(s -> s.candidate().id()).toList());

        assertThat(Scoring.select(candidates.subList(0, 4), seeds)).as("two per model leaves two: none").isEmpty();
    }
}
