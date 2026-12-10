package com.autox.user;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SiretTest {

    @Test
    @DisplayName("accepts 14 digits with a valid Luhn check digit, spaces and dots aside")
    void wellFormed() {
        assertThat(Siret.isValid("73282932000074")).isTrue();
        assertThat(Siret.isValid("732 829 320 00074")).isTrue();
        assertThat(Siret.isValid("732.829.320.00074")).isTrue();
        assertThat(Siret.normalise(" 732 829 320 00074 ")).isEqualTo("73282932000074");
    }

    @Test
    @DisplayName("refuses a wrong check digit, a wrong length and anything but digits")
    void malformed() {
        assertThat(Siret.isValid("73282932000075")).isFalse();
        assertThat(Siret.isValid("7328293200007")).isFalse();
        assertThat(Siret.isValid("732829320000740")).isFalse();
        assertThat(Siret.isValid("7328293200007A")).isFalse();
        assertThat(Siret.isValid("")).isFalse();
        assertThat(Siret.isValid(null)).isFalse();
    }

    @Test
    @DisplayName("La Poste (SIREN 356 000 000): the digits add up to a multiple of 5, Luhn or not")
    void laPoste() {
        // Fails Luhn, and is a valid La Poste establishment: 3+5+6+4+9+8+3+7 = 45.
        assertThat(Siret.isValid("35600000049837")).isTrue();
        assertThat(Siret.isValid("35600000049838")).isFalse();
        // The head office, the one La Poste number checked by Luhn: its digits add up to 26.
        assertThat(Siret.isValid("35600000000048")).isTrue();
    }
}
