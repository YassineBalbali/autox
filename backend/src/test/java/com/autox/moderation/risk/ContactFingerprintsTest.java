package com.autox.moderation.risk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.autox.config.DetectionProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What S6 counts as the same mailbox or the same line, and what it stores. */
class ContactFingerprintsTest {

    private static final String KEY = "unit-test-contact-key-at-least-32-bytes-long";

    @Test
    @DisplayName("an address: case, +tag, and for Gmail the dots and googlemail.com")
    void email() {
        assertThat(ContactFingerprints.normaliseEmail(" Jean.Dupont+autos@GMAIL.com "))
                .isEqualTo("jeandupont@gmail.com");
        assertThat(ContactFingerprints.normaliseEmail("jean.dupont@googlemail.com")).isEqualTo("jeandupont@gmail.com");
        // Elsewhere the dots are part of the mailbox; the +tag is dropped everywhere.
        assertThat(ContactFingerprints.normaliseEmail("jean.dupont+x@orange.fr")).isEqualTo("jean.dupont@orange.fr");
        assertThat(ContactFingerprints.normaliseEmail("jeandupont@orange.fr")).isNotEqualTo("jean.dupont@orange.fr");
        assertThat(ContactFingerprints.normaliseEmail("not-an-address")).isNull();
        assertThat(ContactFingerprints.normaliseEmail("  ")).isNull();
    }

    @Test
    @DisplayName("a phone: E.164, whatever spaces or dashes a form kept")
    void phone() {
        assertThat(ContactFingerprints.normalisePhone("+33 6 12-34-56-78")).isEqualTo("+33612345678");
        assertThat(ContactFingerprints.normalisePhone("06 12 34 56 78")).isNull();
        assertThat(ContactFingerprints.normalisePhone(null)).isNull();
    }

    @Test
    @DisplayName("the digest is keyed: the same detail under another key is another digest")
    void keyed() {
        ContactFingerprints one = new ContactFingerprints(null, new DetectionProperties(KEY));
        ContactFingerprints other = new ContactFingerprints(null, new DetectionProperties(KEY + "-other"));
        ContactFingerprints.Detail detail = new ContactFingerprints.Detail("EMAIL", "jeandupont@gmail.com");
        assertThat(one.digest(detail)).hasSize(32).isEqualTo(one.digest(detail)).isNotEqualTo(other.digest(detail));
        assertThat(one.digest(new ContactFingerprints.Detail("PHONE", "jeandupont@gmail.com")))
                .isNotEqualTo(one.digest(detail));
    }

    @Test
    @DisplayName("a short key is refused at start-up")
    void shortKey() {
        assertThatThrownBy(() -> new ContactFingerprints(null, new DetectionProperties("too-short")))
                .isInstanceOf(IllegalStateException.class);
    }
}
