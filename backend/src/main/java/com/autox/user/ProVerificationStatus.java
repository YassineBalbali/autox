package com.autox.user;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Where a professional stands with « Pro vérifié par AutoX ». Mirrors
 * {@code ck_pro_profile_verification_status}.
 */
@Schema(enumAsRef = true)
public enum ProVerificationStatus {
    /** In the administrators' queue: at registration, and after a change of SIRET or company name. */
    PENDING,
    /** An administrator found the company in the public register: the badge shows. */
    APPROVED,
    /** An administrator could not match it; the professional was told why. */
    REJECTED
}
