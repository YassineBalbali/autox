package com.autox.moderation.risk;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** S2's fingerprint: the same picture stays within the threshold however it was copied; others do not. */
class PerceptualHashTest {

    @ParameterizedTest(name = "crop {0} %, scale {1}")
    // Up to 2 % cropped each side. At 3 to 4 % a few pictures reach 7 bits: the limit of a 64-bit
    // difference hash at the plan's threshold, recorded in docs/trust-safety-plan.md (§1.7).
    @CsvSource({"0, 1.0", "0, 0.5", "0, 0.25", "1, 0.6", "2, 0.4", "2, 0.8"})
    void aCopyIsTheSamePicture(int cropPercent, double scale) {
        for (long seed = 1; seed <= 16; seed++) {
            BufferedImage photo = SyntheticPhotos.photo(seed);
            long original = PerceptualHash.of(photo);
            long copied = PerceptualHash.of(SyntheticPhotos.copy(photo, cropPercent, scale));
            assertThat(PerceptualHash.distance(original, copied))
                    .as("seed %d", seed).isLessThanOrEqualTo(PerceptualHash.SAME_AT_MOST);
        }
    }

    @Test
    void differentPicturesAreFarApart() {
        List<Long> hashes = new ArrayList<>();
        for (long seed = 100; seed < 140; seed++) {
            hashes.add(PerceptualHash.of(SyntheticPhotos.photo(seed)));
        }
        int closest = 64;
        for (int i = 0; i < hashes.size(); i++) {
            for (int j = i + 1; j < hashes.size(); j++) {
                closest = Math.min(closest, PerceptualHash.distance(hashes.get(i), hashes.get(j)));
            }
        }
        assertThat(closest).isGreaterThan(PerceptualHash.SAME_AT_MOST);
    }

    @Test
    void distanceCountsBits() {
        assertThat(PerceptualHash.distance(0L, -1L)).isEqualTo(64);
        assertThat(PerceptualHash.distance(0b1011L, 0b0001L)).isEqualTo(2);
    }
}
