package com.autox.moderation.risk;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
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

    /** The countries a scam script places the seller, the car or the bank account in, normalised. */
    private static final String COUNTRIES = "(?:espagne|italie|allemagne|belgique|portugal|irlande|ecosse|angleterre"
            + "|royaume[- ]uni|pays[- ]bas|suisse|pologne|roumanie|grece|luxembourg|autriche|danemark|suede"
            + "|norvege|finlande|croatie|bulgarie|hongrie|republique\\s+tcheque|slovaquie|lituanie|lettonie"
            + "|estonie|maroc|algerie|tunisie|senegal|mali|niger|cote\\s+d'ivoire|cameroun|gabon|congo|benin"
            + "|togo|nigeria|ghana|canada|etats[- ]unis|usa|dubai|emirats|qatar|turquie|chine|japon)\\b";

    /**
     * S4, the stronger form: the seller wants to be reached only off the site, « uniquement par
     * mail », « WhatsApp seulement », « je ne réponds pas aux messages ».
     */
    private static final Pattern OFF_SITE_ONLY = Pattern.compile(
            "(?:uniquement|seulement|exclusivement)\\s+(?:par|sur|via|au)\\s+(?:e-?mail|mail|courriel|whats\\s?app"
                    + "|sms|telephone|tel)\\b"
                    + "|(?:par\\s+|sur\\s+|via\\s+)?(?:e-?mail|mail|courriel|whats\\s?app|sms|telephone)"
                    + "\\s+(?:uniquement|seulement|exclusivement)"
                    + "|ne\\s+(?:\\S+\\s+)?repon(?:ds|d)\\s+(?:pas|plus|jamais)\\s+aux\\s+messages");

    /** One pattern of the script. */
    public enum Rule {

        /** Money sent before the buyer has seen the car, by a means that cannot be reversed. */
        OFF_PLATFORM_PAYMENT("paiement hors de tout cadre", """
                mandat[- ]cash|western[- ]?union|money[- ]?gram|\\bpcs\\b|transcash|neosurf\
                |coupons?\\s+(?:pcs|transcash|neosurf|de\\s+recharge)|carte\\s+(?:pcs|prepayee)\
                |(?:virement|paiement|acompte|versement)s?\\s+(?:\\S+\\s+){0,2}avant\\s+(?:la\\s+|toute\\s+)?visite\
                |paiement\\s+par\\s+transcash\
                |paypal\\s+(?:\\S+\\s+){0,3}?(?:entre\\s+)?(?:proches|amis)"""),

        /** The seller is abroad, lives or serves there, and the car will be shipped. */
        SHIPPED_FROM_ABROAD("le vendeur se dit à l’étranger, ou fait livrer par transporteur", """
                je\\s+(?:suis|me\\s+trouve|vis|travaille)\\s+(?:actuellement\\s+)?(?:a\\s+l'etranger|en\\s+mission\\s+a\\s+l)\
                |(?:installee?|reside|residant|\\bvis|\\bvit|mutee?|en\\s+mission)\\s+(?:\\S+\\s+){0,3}?\
                (?:a\\s+l'etranger|(?:en|au|aux)\\s+{COUNTRY})\
                |(?:en|au|aux)\\s+{COUNTRY}\\s+ou\\s+je\\s+(?:reside|vis|suis\\s+installe)\
                |je\\s+suis\\s+(?:actuellement\\s+|en\\s+ce\\s+moment\\s+)?(?:en|au|aux)\\s+{COUNTRY}\
                |expedie?e?\\s+par\\s+(?:un\\s+)?transporteur\
                |livraison\\s+par\\s+(?:la\\s+|une\\s+)?(?:societe\\s+de\\s+)?transport\
                |livre\\s+a\\s+votre\\s+domicile\\s+par\\s+(?:un\\s+)?transporteur"""),

        /** The car is in another country. */
        VEHICLE_ABROAD("le véhicule est dans un autre pays", """
                (?:vehicule|voiture)\\s+(?:\\S+\\s+){0,2}?(?:se\\s+trouve|est)\\s+(?:actuellement\\s+|deja\\s+)?\
                (?:en|au|aux)\\s+{COUNTRY}"""),

        /** A reason to hurry: leaving the country, a transfer. */
        URGENCY("une urgence pour presser l’acheteur", """
                depart\\s+(?:precipite\\s+)?(?:a\\s+l'etranger|pour\\s+l'etranger)\
                |\\bmutation\\b|expatriation|demenagement\\s+a\\s+l'etranger|vente\\s+urgente\\s+cause\\s+depart"""),

        /** Money asked to reserve the car: a booking fee, a deposit to « bloquer » it. */
        BOOKING_FEE("de l’argent demandé pour réserver", """
                frais\\s+de\\s+reservation\
                |(?:acompte|avance|versement|depot)\\s+(?:\\S+\\s+){0,6}?pour\\s+(?:la\\s+|le\\s+)?(?:reserver|bloquer)\
                |pour\\s+(?:la\\s+|le\\s+)?(?:reserver|bloquer)\\b(?:\\s*\\S+){0,5}?\\s+(?:un\\s+|une\\s+|des\\s+)?\
                (?:acompte|avance|versement|frais)"""),

        /** An escrow, a « paiement sécurisé », a « satisfait ou remboursé » run outside the site. */
        FAKE_ESCROW("un séquestre ou un « paiement sécurisé » hors du site", """
                sequestre|satisfait\\s+ou\\s+rembourse|tout\\s+se\\s+fait\\s+en\\s+ligne\
                |paiement\\s+securise\\s+(?:sur|via|par)\\s+(?!(?:la\\s+|notre\\s+)?(?:banque|cheque))"""),

        /** The carrier collects the money. */
        PAY_THE_CARRIER("le transporteur encaisse le paiement", """
                (?:reglez|payez|versez|reglement|paiement|payer|regler)\\s+(?:\\S+\\s+){0,2}?\
                (?:au|le|du|a\\s+la)\\s+(?:livreur|transporteur|chauffeur|societe\\s+de\\s+livraison)"""),

        /** Payment to an account in another country. */
        FOREIGN_ACCOUNT("un paiement sur un compte à l’étranger", """
                compte\\s+(?:bancaire\\s+)?(?:\\S+\\s+)?(?:a\\s+l'etranger|(?:en|au|aux)\\s+{COUNTRY})\
                |iban\\s+(?:\\S+\\s+){0,2}?(?:etranger|{COUNTRY})"""),

        /** No visit, the full price before the car is delivered. */
        NO_VISIT_PAY_FIRST("pas de visite, tout payé avant la livraison", """
                pas\\s+(?:\\S+\\s+){0,2}?(?:de\\s+visites?\\b|disponible\\s+pour\\s+(?:les\\s+)?visites?)\
                |aucun\\s+deplacement\
                |apres\\s+(?:le\\s+)?(?:paiement|reglement|virement)\\s+(?:complet|total|integral|de\\s+la\\s+totalite)""");

        private final String sentence;
        private final Pattern pattern;

        Rule(String sentence, String regex) {
            this.sentence = sentence;
            this.pattern = Pattern.compile(regex.replaceAll("\\s*\\n\\s*", "").replace("{COUNTRY}", COUNTRIES));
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

    /** Every rule the text matches, once each, in the rules' order, each with the seller's own words. */
    public static List<Found> find(String text) {
        List<Found> found = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return found;
        }
        Normalised normalised = normalised(text);
        for (Rule rule : Rule.values()) {
            asWritten(text, normalised, rule.pattern).ifPresent(phrase -> found.add(new Found(rule, phrase)));
        }
        return found;
    }

    /**
     * S4's stronger form: the words by which the seller asks to be reached only off the site, as
     * written. Empty when the text has none.
     */
    public static Optional<String> offSiteOnly(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        return asWritten(text, normalised(text), OFF_SITE_ONLY);
    }

    /** The first match, matched without accents and shown as written: « à l’étranger », not « a l'etranger ». */
    private static Optional<String> asWritten(String text, Normalised normalised, Pattern pattern) {
        Matcher matcher = pattern.matcher(normalised.text());
        if (!matcher.find()) {
            return Optional.empty();
        }
        String phrase = text.substring(normalised.origin()[matcher.start()],
                normalised.origin()[matcher.end() - 1] + 1);
        return Optional.of(phrase.trim().replaceAll("\\s+", " "));
    }

    /** Lower case, accents removed, typographic apostrophes as straight ones, spaces collapsed. */
    static String normalise(String text) {
        return normalised(text).text();
    }

    /** The normalised text, and for each of its characters the index of the one it came from. */
    private record Normalised(String text, int[] origin) {
    }

    private static Normalised normalised(String text) {
        StringBuilder out = new StringBuilder(text.length());
        int[] origin = new int[text.length() * 2 + 1];
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                if (out.length() == 0 || out.charAt(out.length() - 1) != ' ') {
                    origin[out.length()] = i;
                    out.append(' ');
                }
                continue;
            }
            String piece = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                    .toLowerCase(Locale.ROOT).replace('’', '\'');
            for (int k = 0; k < piece.length(); k++) {
                if (out.length() == origin.length) {
                    origin = java.util.Arrays.copyOf(origin, origin.length * 2);
                }
                origin[out.length()] = i;
                out.append(piece.charAt(k));
            }
        }
        return new Normalised(out.toString(), origin);
    }
}
