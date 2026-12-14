package com.autox.moderation.risk;

import com.fasterxml.jackson.databind.JsonNode;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Locale;

/**
 * The moderator's sentence for each stored reason: what was found and what it was compared with
 * (docs/trust-safety-plan.md §1.2, « transparent to the admin »). Written when read, from the
 * code and its parameters, so a better sentence applies to every listing already scored.
 */
final class RiskWording {

    private RiskWording() {
    }

    static String sentence(String code, JsonNode params) {
        RiskSignal signal;
        try {
            signal = RiskSignal.valueOf(code);
        } catch (IllegalArgumentException unknown) {
            return code;
        }
        return switch (signal) {
            case PRICE_BELOW_MARKET -> "Prix à %d %% de la médiane de %d annonces comparables (%s)".formatted(
                    Math.round(params.path("ratio").asDouble() * 100),
                    params.path("comparables").asInt(),
                    money(params.path("median").asLong(), params.path("currency").asText("EUR")));
            case SCAM_WORDING -> "Formulation d’arnaque, %s : « %s »".formatted(
                    rule(params.path("rule").asText()), params.path("phrase").asText());
            case CONTACT_IN_TEXT -> contact(params);
            case BURST_PUBLISHING -> params.path("pro").asBoolean()
                    ? "Professionnel pas encore vérifié : %d annonces publiées en 24 h".formatted(
                            params.path("published").asInt())
                    : "Compte créé il y a %s : %d annonces publiées en 24 h".formatted(
                            days(params.path("accountAgeDays").asLong()), params.path("published").asInt());
            case IMPOSSIBLE_VALUES -> "Valeurs improbables : " + findings(params.path("findings"));
            case SELLER_HISTORY -> history(params);
        };
    }

    private static String rule(String name) {
        try {
            return ScamPhrases.Rule.valueOf(name).sentence();
        } catch (IllegalArgumentException unknown) {
            return name;
        }
    }

    private static String contact(JsonNode params) {
        List<String> parts = new ArrayList<>();
        if (!params.path("kinds").isEmpty()) {
            parts.add("Coordonnées dans le texte : " + kinds(params.path("kinds")));
        }
        if (params.hasNonNull("onlyOffSite")) {
            parts.add((parts.isEmpty() ? "Demande" : "demande") + " à être contacté hors du site : « %s »"
                    .formatted(params.path("onlyOffSite").asText()));
        }
        return String.join(" ; ", parts);
    }

    private static String kinds(JsonNode kinds) {
        List<String> words = new ArrayList<>();
        kinds.forEach(kind -> words.add(switch (kind.asText()) {
            case "PHONE" -> "un numéro de téléphone";
            case "EMAIL" -> "une adresse e-mail";
            case "LINK" -> "un lien";
            case "WHATSAPP" -> "« WhatsApp »";
            default -> kind.asText();
        }));
        return String.join(", ", words);
    }

    private static String findings(JsonNode findings) {
        List<String> words = new ArrayList<>();
        findings.forEach(finding -> words.add(switch (finding.path("check").asText()) {
            case "NEW_WITH_MILEAGE" -> "annoncée neuve avec %s km".formatted(integer(finding.path("mileageKm").asLong()));
            case "MILEAGE_TOO_HIGH" -> "%s km par an".formatted(integer(finding.path("kmPerYear").asLong()));
            case "MILEAGE_TOO_LOW" -> "%s km par an sur %d ans".formatted(
                    integer(finding.path("kmPerYear").asLong()), finding.path("years").asInt());
            case "BEFORE_MODEL" -> "immatriculée en %d, avant le premier millésime de la %s (%d)".formatted(
                    finding.path("year").asInt(), finding.path("model").asText(), finding.path("modelYearFrom").asInt());
            case "POWER_OFF_VERSION" -> "%d ch pour une version de %d ch".formatted(
                    finding.path("powerHp").asInt(), finding.path("versionPowerHp").asInt());
            default -> finding.path("check").asText();
        }));
        return String.join(" ; ", words);
    }

    private static String history(JsonNode params) {
        int fraud = params.path("fraudDecisions").asInt();
        int upheld = params.path("upheldReports").asInt();
        List<String> parts = new ArrayList<>();
        if (fraud > 0) {
            parts.add(fraud == 1
                    ? "une annonce déjà refusée ou retirée pour suspicion de fraude"
                    : fraud + " annonces déjà refusées ou retirées pour suspicion de fraude");
        }
        if (upheld > 0) {
            parts.add(upheld == 1 ? "1 signalement fondé en 90 jours" : upheld + " signalements fondés en 90 jours");
        }
        return "Le vendeur a " + String.join(", et ", parts);
    }

    private static String days(long days) {
        return days < 1 ? "moins d’un jour" : days == 1 ? "1 jour" : days + " jours";
    }

    private static String integer(long value) {
        return NumberFormat.getIntegerInstance(Locale.FRANCE).format(value);
    }

    static String money(long minorUnits, String currencyCode) {
        Currency currency = Currency.getInstance(currencyCode);
        NumberFormat format = NumberFormat.getCurrencyInstance(Locale.FRANCE);
        format.setCurrency(currency);
        int digits = Math.max(currency.getDefaultFractionDigits(), 0);
        format.setMaximumFractionDigits(0);
        return format.format(Math.round(minorUnits / Math.pow(10, digits)));
    }
}
