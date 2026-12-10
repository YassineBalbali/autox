package com.autox.user.dto;

import com.autox.user.AppUser;
import com.autox.user.ProProfile;
import com.autox.user.UserRole;
import com.autox.user.UserStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * The full own-profile view. The password hash and the internal version counter are
 * not represented here at all, so they cannot leak by accident.
 */
public record UserProfileResponse(
        UUID id,
        String email,
        UserRole role,
        UserStatus status,
        String displayName,
        String firstName,
        String lastName,
        String phone,
        boolean phoneVerified,
        String countryCode,
        String locale,
        String preferredCurrencyCode,
        boolean emailVerified,
        boolean emailVerificationPending,
        Instant createdAt,
        Instant lastLoginAt,
        ProProfileView professional) {

    /** @param url what a stored object's key reads as, for the logo */
    public static UserProfileResponse from(AppUser user, ProProfile professional,
                                           java.util.function.Function<String, String> url) {
        return new UserProfileResponse(
                user.getId(),
                user.getEmail(),
                user.getRole(),
                user.getStatus(),
                user.getDisplayName(),
                user.getFirstName(),
                user.getLastName(),
                user.getPhoneE164(),
                user.getPhoneVerifiedAt() != null,
                user.getCountry().getCode(),
                user.getLocale(),
                user.getPreferredCurrency() == null ? null : user.getPreferredCurrency().getCode(),
                user.isEmailVerified(),
                user.isEmailVerificationPending(),
                user.getCreatedAt(),
                user.getLastLoginAt(),
                professional == null ? null : ProProfileView.from(professional, url));
    }

    /** Present only for PROFESSIONNEL accounts. */
    public record ProProfileView(
            String companyName,
            String legalForm,
            String registrationNumber,
            String vatNumber,
            String websiteUrl,
            String description,
            String addressLine1,
            String addressLine2,
            String contactPhone,
            /** The public page: /professionnels/{slug}. */
            String slug,
            String openingHours,
            boolean showPhone,
            /** Null without a logo. */
            String logoUrl,
            /** Set while an administrator has hidden the page, with why. */
            Instant hiddenAt,
            String hiddenReason,
            /** Whether the address lines appear on the public page. */
            boolean showAddress,
            /** « Pro vérifié par AutoX »: shown only when APPROVED. */
            com.autox.user.ProVerificationStatus verificationStatus,
            /** When the status was decided; null while PENDING. */
            Instant verificationDecidedAt,
            /** Why it was rejected, as the professional was told; null unless REJECTED. */
            String verificationReason) {

        static ProProfileView from(ProProfile profile, java.util.function.Function<String, String> url) {
            return new ProProfileView(
                    profile.getCompanyName(),
                    profile.getLegalForm(),
                    profile.getRegistrationNumber(),
                    profile.getVatNumber(),
                    profile.getWebsiteUrl(),
                    profile.getDescription(),
                    profile.getAddressLine1(),
                    profile.getAddressLine2(),
                    profile.getContactPhoneE164(),
                    profile.getSlug(),
                    profile.getOpeningHours(),
                    profile.isShowPhone(),
                    profile.getLogoStorageKey() == null ? null : url.apply(profile.getLogoStorageKey()),
                    profile.getHiddenAt(),
                    profile.getHiddenReason(),
                    profile.isShowAddress(),
                    profile.getVerificationStatus(),
                    profile.getVerificationDecidedAt(),
                    profile.getVerificationReason());
        }
    }
}
