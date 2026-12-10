package com.autox.user;

/**
 * The French establishment number, SIRET: 14 digits, the last one a Luhn check digit over the
 * whole number.
 *
 * <p>One known exception: La Poste's establishments all share the SIREN 356 000 000, and there are
 * more of them than the Luhn digit leaves room for. Theirs is checked instead by the sum of the 14
 * digits being a multiple of 5, as INSEE does; all but the head office, 356 000 000 00048, whose
 * number is an ordinary Luhn one.
 *
 * <p>A well-formed number is not a company that exists: that is what the INSEE register says, and
 * nothing here asks it. So a SIRET that passes earns no badge; it only stops a typo.
 */
public final class Siret {

    /** La Poste's SIREN, the exception to the Luhn rule. */
    static final String LA_POSTE_SIREN = "356000000";

    /** La Poste's head office, which follows the Luhn rule like everyone else. */
    static final String LA_POSTE_HEAD_OFFICE = "35600000000048";

    private Siret() {
    }

    /** What was typed, without the spaces, dots and dashes people group a SIRET with. */
    public static String normalise(String typed) {
        return typed == null ? null : typed.replaceAll("[\\s.\\-]", "");
    }

    /** Whether {@code typed}, once {@link #normalise normalised}, is a well-formed SIRET. */
    public static boolean isValid(String typed) {
        String digits = normalise(typed);
        if (digits == null || !digits.matches("\\d{14}")) {
            return false;
        }
        if (digits.startsWith(LA_POSTE_SIREN) && !digits.equals(LA_POSTE_HEAD_OFFICE)) {
            return digitSum(digits) % 5 == 0;
        }
        return luhn(digits);
    }

    private static boolean luhn(String digits) {
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = digits.charAt(digits.length() - 1 - i) - '0';
            if (i % 2 == 1) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
        }
        return sum % 10 == 0;
    }

    private static int digitSum(String digits) {
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            sum += digits.charAt(i) - '0';
        }
        return sum;
    }
}
