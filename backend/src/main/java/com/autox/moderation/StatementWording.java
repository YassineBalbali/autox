package com.autox.moderation;

import com.autox.listing.ModerationReason;
import com.autox.messaging.MessageReportReason;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * The words of a statement of reasons, in French: the e-mail and the account's page say the same.
 *
 * <p>The reasons' labels are the web's (shared/listing/moderation.fr.ts, labels.fr.json): a test
 * holds them equal, so the seller reads the same reason on the site and in the e-mail.
 */
public final class StatementWording {

    static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH).withZone(PARIS);

    static final String TERMS = "Conditions d’utilisation";

    /** The same words as the web's MODERATION_REASON_LABELS. */
    static final Map<ModerationReason, String> LISTING_REASONS = new EnumMap<>(Map.of(
            ModerationReason.SUSPECTED_FRAUD, "Suspicion de fraude",
            ModerationReason.MISLEADING_INFORMATION, "Informations inexactes ou trompeuses",
            ModerationReason.DUPLICATE, "Annonce en double",
            ModerationReason.NOT_A_VEHICLE, "Ne concerne pas un véhicule à vendre",
            ModerationReason.INAPPROPRIATE_PHOTOS, "Photos inadaptées",
            ModerationReason.PROHIBITED_CONTENT, "Contenu contraire aux conditions d’utilisation",
            ModerationReason.CONTACT_DETAILS_IN_TEXT, "Coordonnées dans le titre ou la description",
            ModerationReason.OTHER, "Autre motif"));

    /** The same words as labels.fr.json's MessageReportReason. */
    static final Map<MessageReportReason, String> MESSAGE_REASONS = new EnumMap<>(Map.of(
            MessageReportReason.SCAM, "Arnaque ou demande de paiement suspecte",
            MessageReportReason.ABUSIVE, "Propos injurieux ou menaçants",
            MessageReportReason.SPAM, "Publicité ou message envoyé en masse",
            MessageReportReason.OTHER, "Autre raison"));

    /** Article 4 of the terms, the sentence each reason rests on. */
    private static final Map<ModerationReason, String> ARTICLE_4 = new EnumMap<>(Map.of(
            ModerationReason.SUSPECTED_FRAUD, "une tentative d’escroquerie, d’hameçonnage ou de paiement hors de tout cadre",
            ModerationReason.MISLEADING_INFORMATION, "une annonce trompeuse, ou pour un véhicule qui n’existe pas ou ne vous appartient pas",
            ModerationReason.DUPLICATE, "la même annonce plusieurs fois",
            ModerationReason.NOT_A_VEHICLE, "autre chose qu’un véhicule",
            ModerationReason.INAPPROPRIATE_PHOTOS, "des photos inappropriées, ou qui ne sont pas les vôtres",
            ModerationReason.PROHIBITED_CONTENT, "un contenu illégal, haineux, injurieux ou portant atteinte aux droits d’autrui",
            ModerationReason.CONTACT_DETAILS_IN_TEXT, "vos coordonnées dans le texte de l’annonce : la messagerie du site est là pour ça"));

    private StatementWording() {
    }

    /** A message report's reason, in the reporter's words. */
    public static String messageReason(MessageReportReason reason) {
        return MESSAGE_REASONS.get(reason);
    }

    static String day(Instant at) {
        return DAY.format(at);
    }

    static String summary(Restriction restriction, String subjectLabel) {
        return switch (restriction) {
            case LISTING_REJECTED -> "Votre annonce « " + subjectLabel + " » a été refusée : elle n’est pas en ligne. "
                    + "Vos autres annonces ne sont pas concernées.";
            case LISTING_REMOVED -> "Votre annonce « " + subjectLabel + " » a été retirée du site : elle n’est plus "
                    + "visible. Vos autres annonces ne sont pas concernées.";
            case LISTING_HELD -> "Votre annonce « " + subjectLabel + " » est en cours de vérification : elle n’est pas "
                    + "encore en ligne. Une personne de l’équipe de modération l’examine, et vous recevrez sa décision. "
                    + "Vos autres annonces ne sont pas concernées.";
            case MESSAGE_HIDDEN -> "Votre message " + subjectLabel + " a été masqué : ni vous ni votre correspondant "
                    + "n’en voyez plus le texte. La conversation reste ouverte.";
            case ACCOUNT_SUSPENDED -> "Votre compte AutoX est suspendu, sans date de fin : vous ne pouvez plus vous "
                    + "connecter, et vos annonces ne sont plus visibles. Elles reviennent si la suspension est levée.";
            case DEALER_PAGE_HIDDEN -> "Votre page professionnelle est masquée : elle n’apparaît plus dans l’annuaire "
                    + "et n’est plus accessible au public. Votre compte et vos annonces ne sont pas concernés.";
        };
    }

    static String trigger(DecisionSource source, Instant noticeReceivedAt, boolean automatedDetection) {
        String what = switch (source) {
            case USER_NOTICE -> "Un signalement d’un utilisateur, reçu le " + day(noticeReceivedAt) + ".";
            case TRUSTED_FLAGGER -> "Un signalement d’un signaleur de confiance (article 22 du règlement sur les "
                    + "services numériques).";
            case AUTOMATED_DETECTION -> "Notre détection automatique a signalé ce contenu à l’équipe de modération.";
            case OWN_INITIATIVE -> "Un examen par notre équipe de modération, de sa propre initiative.";
            case AUTHORITY_ORDER -> "Une injonction d’une autorité.";
        };
        String detection = automatedDetection && source != DecisionSource.AUTOMATED_DETECTION
                ? " Notre détection automatique l’avait aussi signalé." : "";
        return what + detection + " La décision a été prise par une personne de l’équipe de modération, "
                + "pas par un traitement automatisé.";
    }

    static String listingRule(ModerationReason reason) {
        String sentence = ARTICLE_4.get(reason);
        if (sentence == null) {
            return TERMS + ", articles 3 (Ce que vous pouvez publier) et 4 (Ce que vous ne pouvez pas publier).";
        }
        return TERMS + ", article 4 (Ce que vous ne pouvez pas publier) : « " + sentence + " ».";
    }

    static String messageRule() {
        return TERMS + ", article 4 (Ce que vous ne pouvez pas publier) : « dans les messages : du démarchage en "
                + "masse, des propos insultants ou une arnaque ».";
    }

    /** What the seller of a held listing is told triggered the hold: detection, and no decision yet. */
    static String heldTrigger() {
        return "Notre détection automatique a retenu l’annonce avant sa publication, le temps qu’une personne de "
                + "l’équipe de modération la vérifie. Aucune décision n’a encore été prise sur le fond.";
    }

    static String heldRule() {
        return TERMS + ", article 5 (Modération) : « Une annonce peut être retenue avant sa publication quand notre "
                + "détection automatique relève plusieurs indices de fraude ; elle est publiée ou refusée par une "
                + "personne de l’équipe de modération. »";
    }

    static String accountRule() {
        return TERMS + ", article 5 (Modération) : « Un compte qui enfreint ces conditions peut être suspendu. »";
    }

    static String dealerPageRule() {
        return TERMS + ", article 5 (Modération) : « Une page professionnelle contraire à ces conditions peut être "
                + "masquée. »";
    }

    /** How to contest, in the e-mail: the account's page says the same and offers the form. */
    static String contest(Instant until) {
        return "Vous pouvez contester cette décision jusqu’au " + day(until) + ", depuis la page de la décision. "
                + "Vous pouvez aussi vous adresser à un organisme de règlement extrajudiciaire des litiges certifié "
                + "(article 21 du règlement sur les services numériques), ou saisir le juge.";
    }
}
