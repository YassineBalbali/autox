package com.autox.admin;

import com.autox.user.ProVerificationStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the « Pro vérifié » queue reads and sends. */
public final class AdminPros {

    /** As stored (ck_pro_profile_verification_reason): a short reason, sent to the professional by e-mail. */
    static final int MAX_REASON = 1000;

    private AdminPros() {
    }

    /**
     * A professional in the queue, with what an administrator needs to look them up in the register.
     *
     * @param city where the company is: its profile's place, otherwise where most of its listings are;
     *             null when neither says
     */
    public record AdminProRow(
            UUID userId,
            String displayName,
            String email,
            String companyName,
            String registrationNumber,
            String countryCode,
            String city,
            String postalCode,
            ProVerificationStatus status,
            Instant requestedAt,
            Instant decidedAt,
            String reason,
            boolean demo) {
    }

    /** Where an account stands, and every decision about it, newest first. */
    public record ProVerificationState(
            ProVerificationStatus status,
            Instant requestedAt,
            Instant decidedAt,
            String reason,
            List<ProVerificationEntry> history) {
    }

    /** A decision, or a return to the queue ({@code adminEmail} null: the professional changed their details). */
    public record ProVerificationEntry(
            ProVerificationStatus decision,
            String adminEmail,
            String reason,
            String companyName,
            String registrationNumber,
            Instant at) {
    }

    public record RejectProRequest(@NotBlank @Size(max = MAX_REASON) String reason) {
    }
}
