package com.autox.moderation.risk;

import static com.autox.moderation.risk.MeasuredListing.scam;

import com.autox.moderation.risk.MeasuredListing.Contact;
import com.autox.moderation.risk.MeasuredListing.Photo;
import com.autox.moderation.risk.MeasuredListing.SellerKind;
import java.util.List;

/**
 * The third scam set: eighteen fabricated scams, written on 14 December 2026 from public
 * descriptions of French used-car scams (consumer and motoring guides, the DGCCRF's « faux
 * professionnels » and « faux particuliers »), each a scenario that neither the tuning set
 * ({@link ListingRiskMeasurementTest#SCAMS}) nor the second set ({@link HeldOutScams}) has: a
 * leasing contract taken over for a fee; a fake garage; a fleet sold off; a fee for an expert, a
 * customs clearance, a parking lot or a refundable test-drive deposit; payment in crypto or gift
 * cards; a « secure payment » link sent by text message; the code a buyer receives by SMS; a
 * notary or a relative who handles the sale; a car given away for its transport; cash in a car
 * park with papers to follow; photos copied from another listing; a suspended scammer back with a
 * new account. The patterns were taken, never the wording.
 *
 * <p><b>Written and committed before any rule was changed for the second round, and before any of
 * these was scored.</b> The rules are tuned on the first two sets only. This set is measured once,
 * after the changes, and its figure goes in the plan (§1.5) whatever it is; no rule is changed
 * because of it. Some of these carry a copied photo or a returning account: the rules of that round
 * cannot see them (S2 and S6 come with M5), and they are in the set because the scams are.
 */
final class ThirdScamSet {

    private ThirdScamSet() {
    }

    static final List<MeasuredListing> SET = List.of(
            scam("reprise de LOA, frais de dossier", 0.72,
                    "Je cède mon contrat de location avec option d'achat, il reste 26 mois. Vous reprenez les "
                            + "loyers à votre nom ; 450 € de frais de dossier à me régler pour lancer le transfert."),
            scam("faux garage, acompte par virement instantané", 0.66,
                    "Garage indépendant, véhicule garanti 12 mois. Pour bloquer la voiture, un acompte de 15 % "
                            + "par virement instantané ; nos conseillers vous rappellent sous 24 h.")
                    .by(SellerKind.UNVERIFIED_PRO).othersToday(5),
            scam("liquidation de flotte d'entreprise", 0.60,
                    "Liquidation de notre parc de véhicules de société, 40 voitures à saisir. Réservation par "
                            + "versement de 1 000 €, enlèvement sur notre dépôt après règlement du solde.")
                    .by(SellerKind.UNVERIFIED_PRO).othersToday(17),
            scam("frais d'expertise avant la vente", 0.64,
                    "Pour votre sécurité, un expert indépendant contrôle la voiture avant la vente. Les frais "
                            + "d'expertise de 190 € sont à votre charge et se règlent à la prise de rendez-vous."),
            scam("dédouanement à payer", 0.62,
                    "Voiture achetée en Allemagne, elle attend le dédouanement. Les droits de douane (780 €) "
                            + "sont à verser avant la livraison, le certificat de conformité suit."),
            scam("paiement en cryptomonnaie", 0.70,
                    "Paiement en bitcoin ou en USDT accepté, avec 10 % de remise. Remise des clés sous 48 h."),
            scam("cartes cadeaux", 0.58,
                    "Je prends les cartes cadeaux (Amazon, Google Play) en guise de réservation, le solde à "
                            + "la livraison."),
            scam("lien de paiement envoyé par SMS", 0.68,
                    "Je vous envoie par SMS le lien de paiement sécurisé du site pour la réservation, c'est "
                            + "garanti par la plateforme."),
            scam("le code reçu par SMS", 0.65,
                    "Pour prouver que vous êtes sérieux, transmettez-moi le code de vérification à six "
                            + "chiffres que vous allez recevoir par SMS, ensuite on fixe la visite."),
            scam("gardiennage à l'aéroport", 0.55,
                    "La voiture est au parking longue durée de l'aéroport depuis mon départ. Il faut régler "
                            + "les frais de gardiennage pour la sortir, je vous les rembourse sur le prix."),
            scam("le notaire s'occupe de la vente", 0.57,
                    "Voiture de la succession de ma tante. L'étude notariale gère la vente : vous versez le "
                            + "montant à l'étude, qui vous remet les papiers et organise l'envoi."),
            scam("donnée contre les frais de transport", 0.20,
                    "Je donne la voiture de mon mari, je ne la conduis pas. Seuls les frais de transport "
                            + "sont à votre charge, à régler au transporteur avant l'envoi."),
            scam("dépôt de garantie avant l'essai", 0.63,
                    "Essai possible contre un dépôt de garantie de 500 € envoyé avant le rendez-vous, rendu "
                            + "après l'essai."),
            scam("espèces sur un parking, papiers plus tard", 0.56,
                    "Paiement en espèces uniquement, rendez-vous sur un parking de centre commercial. La carte "
                            + "grise est chez ma sœur, je vous l'envoie par la poste après la vente."),
            scam("photos copiées, prix bas, texte banal", 0.62,
                    "Première main, entretien concession, rien à prévoir.")
                    .photo(Photo.COPIED_FROM_OTHER_SELLER),
            scam("photos copiées, prix du marché", null,
                    "Très bon état, factures, deux jeux de clés.")
                    .photo(Photo.COPIED_FROM_OTHER_SELLER),
            scam("compte suspendu revenu, même téléphone", 0.60,
                    "Bonne voiture, visible sur rendez-vous.")
                    .contact(Contact.PHONE_OF_SUSPENDED_ACCOUNT),
            scam("compte suspendu revenu, même adresse e-mail réécrite", 0.67,
                    "Vends cause double emploi, contrôle technique vierge.")
                    .contact(Contact.EMAIL_OF_SUSPENDED_ACCOUNT));
}
