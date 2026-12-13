package com.autox.moderation.risk;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * S3: the phrases of the known vehicle-scam scripts, in French, one rule per pattern of the script
 * (docs/trust-safety-plan.md §1.1). Each rule is one sentence for the moderator; the phrase found
 * is shown with it.
 *
 * <p>Matched on the text in lower case with its accents removed, so « expédiée » and « expediee »
 * are the same. Each pattern is narrow on purpose: « livraison possible » is a dealer's service,
 * « livraison par la société de transport » is the script. {@code ScamPhrasesTest} holds both the
 * phrases each rule must catch and the honest ones it must not.
 */
public final class ScamPhrases {

    /** One pattern of the script. */
    public enum Rule {

        /** Money sent before the buyer has seen the car, by a means that cannot be reversed. */
        OFF_PLATFORM_PAYMENT("paiement hors de tout cadre", """
                mandat[- ]cash|western[- ]?union|money[- ]?gram|\\bpcs\\b|transcash|neosurf\
                |coupons?\\s+(?:pcs|transcash|neosurf|de\\s+recharge)|carte\\s+(?:pcs|prepayee)\
                |(?:virement|paiement|acompte|versement)s?\\s+(?:\\S+\\s+){0,2}avant\\s+(?:la\\s+|toute\\s+)?visite\
                |paiement\\s+par\\s+transcash"""),

        /** The seller is abroad and the car will be shipped. */
        SHIPPED_FROM_ABROAD("le vendeur est à l’étranger et fait livrer", """
                je\\s+(?:suis|me\\s+trouve|vis|travaille)\\s+(?:actuellement\\s+)?(?:a\\s+l'etranger|a\\s+l’etranger|en\\s+mission\\s+a\\s+l)\
                |expedie?e?\\s+par\\s+(?:un\\s+)?transporteur\
                |livraison\\s+par\\s+(?:la\\s+|une\\s+)?(?:societe\\s+de\\s+)?transport\
                |livre\\s+a\\s+votre\\s+domicile\\s+par\\s+(?:un\\s+)?transporteur"""),

        /** The car is in another country. */
        VEHICLE_ABROAD("le véhicule est dans un autre pays", """
                (?:vehicule|voiture)\\s+(?:\\S+\\s+){0,2}?(?:se\\s+trouve|est)\\s+(?:actuellement\\s+|deja\\s+)?\
                (?:en|au|aux)\\s+(?:espagne|italie|allemagne|belgique|portugal|irlande|ecosse|angleterre\
                |royaume[- ]uni|pays[- ]bas|suisse|pologne|roumanie|grece|luxembourg)"""),

        /** A reason to hurry: leaving the country, a transfer. */
        URGENCY("une urgence pour presser l’acheteur", """
                depart\\s+(?:precipite\\s+)?(?:a\\s+l'etranger|a\\s+l’etranger|pour\\s+l'etranger)\
                |\\bmutation\\b|expatriation|demenagement\\s+a\\s+l'etranger|vente\\s+urgente\\s+cause\\s+depart""");

        private final String sentence;
        private final Pattern pattern;

        Rule(String sentence, String regex) {
            this.sentence = sentence;
            this.pattern = Pattern.compile(regex.replaceAll("\\s*\\n\\s*", ""));
        }

        /** What the rule means, for the moderator: « paiement hors de tout cadre ». */
        public String sentence() {
            return sentence;
        }
    }

    /** A rule found, and the words that matched it as the normalised text has them. */
    public record Found(Rule rule, String phrase) {
    }

    private ScamPhrases() {
    }

    /** Every rule the text matches, once each, in the rules' order. */
    public static List<Found> find(String text) {
        List<Found> found = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return found;
        }
        String normalised = normalise(text);
        for (Rule rule : Rule.values()) {
            Matcher matcher = rule.pattern.matcher(normalised);
            if (matcher.find()) {
                found.add(new Found(rule, matcher.group().trim()));
            }
        }
        return found;
    }

    /** Lower case, accents removed, typographic apostrophes as straight ones, spaces collapsed. */
    static String normalise(String text) {
        String stripped = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return stripped.toLowerCase(Locale.ROOT).replace('’', '\'').replaceAll("\\s+", " ");
    }
}
