package com.autox.moderation.risk;

import static com.autox.moderation.risk.MeasuredListing.honest;

import com.autox.moderation.risk.MeasuredListing.Contact;
import com.autox.moderation.risk.MeasuredListing.Photo;
import com.autox.moderation.risk.MeasuredListing.SellerKind;
import java.util.List;

/**
 * Hard negatives: thirty honest listings that look suspicious. Each one is how real honest sellers
 * write and price, in the situations that resemble a scam: a quick sale before a move, a car that
 * does not run, a dealer's studio photos on all of their cars, a seller posted to another city who
 * offers a visit, a deposit after the visit, a dealer who wants e-mails, a phone number for someone
 * who dislikes messages, delivery by a carrier from a dealer, a car bought abroad and registered
 * here. Every flag on this set is a false positive.
 *
 * <p><b>Written on 14 December 2026, and committed before any rule was changed for the second
 * round.</b> The rules are tuned on the first two scam sets only; this set is measured once
 * after the changes. Targets for that round: at most 20 % flagged (score ≥ 30), at most 5 % at 60
 * or more. Some carry a reused photo or a shared phone: S2 and S6 cannot see them until M5.
 */
final class HardNegatives {

    private HardNegatives() {
    }

    static final List<MeasuredListing> SET = List.of(
            honest("déménagement au Canada, vente rapide", 0.66,
                    "Vente rapide : nous partons vivre à Montréal fin janvier. Voiture visible à Rennes tous "
                            + "les soirs, essai bienvenu, carte grise et carnet à jour."),
            honest("non roulante, déclarée, prix pièces", 0.30,
                    "Moteur cassé, la voiture ne démarre plus. Vendue en l'état, à enlever sur plateau.")
                    .damaged(false, "Moteur cassé (courroie de distribution), non roulante."),
            honest("moteur HS écrit dans le texte, pas déclaré", 0.28,
                    "Joint de culasse HS, vendue pour pièces ou à réparer, pas d'essai possible. Prix ferme."),
            honest("garage : photos studio réutilisées 1/3", null,
                    "Véhicule révisé dans nos ateliers, garantie 12 mois, reprise possible.")
                    .seller("garage-studio", SellerKind.PRO).photo(Photo.REUSED_BY_SELLER).othersToday(2),
            honest("garage : photos studio réutilisées 2/3", null,
                    "Véhicule révisé dans nos ateliers, garantie 12 mois, financement possible.")
                    .seller("garage-studio", SellerKind.PRO).photo(Photo.REUSED_BY_SELLER).othersToday(2),
            honest("garage : photos studio réutilisées 3/3", 0.82,
                    "Prix spécial fin d'année, révisé, garantie 6 mois.")
                    .seller("garage-studio", SellerKind.PRO).photo(Photo.REUSED_BY_SELLER).othersToday(2),
            honest("muté à Lyon, visite proposée", 0.80,
                    "Muté à Lyon en janvier, je vends ma voiture avant de partir. Visible à Nantes jusqu'au 28, "
                            + "essai et contrôle par votre garagiste bienvenus."),
            honest("acompte après la visite", null,
                    "Après la visite et l'essai, un acompte de 500 € par chèque peut bloquer la voiture le temps "
                            + "de votre financement. Vente avec certificat de non-gage."),
            honest("pro : contact par e-mail", null,
                    "Pour une demande de financement ou de reprise, écrivez-nous à contact@garage-delmas.fr, "
                            + "réponse dans la journée.")
                    .by(SellerKind.PRO),
            honest("pro : uniquement par e-mail hors horaires", null,
                    "En dehors de nos horaires d'ouverture, merci de nous contacter uniquement par e-mail : "
                            + "ventes@autos-barbier.fr")
                    .by(SellerKind.PRO),
            honest("téléphone pour un vendeur âgé", 0.88,
                    "Je ne suis pas à l'aise avec les messages, appelez-moi plutôt le soir au 06 21 43 65 87."),
            honest("WhatsApp pour une vidéo, visite le week-end", null,
                    "Je peux envoyer une vidéo du moteur sur WhatsApp si besoin. Visite le week-end à Tours."),
            honest("pro : livraison par transporteur", null,
                    "Livraison par transporteur possible partout en France, après visite ou sur appel vidéo. "
                            + "Garantie 12 mois, carte grise faite par nos soins.")
                    .by(SellerKind.PRO),
            honest("achetée en Allemagne, immatriculée en France", 0.90,
                    "Achetée en Allemagne l'an dernier, importée et immatriculée en France depuis, quitus "
                            + "fiscal et certificat de conformité fournis."),
            honest("frontalier, voiture en Belgique à 10 km", null,
                    "J'habite à Mouscron : la voiture est en Belgique, à dix minutes de Lille, visite bienvenue."),
            honest("militaire affecté outre-mer, visible jusqu'au départ", 0.78,
                    "Militaire, je suis affecté à Djibouti à partir de février. La voiture est visible à Toulon "
                            + "jusqu'au 20 janvier, essai possible."),
            honest("prix bas pour vendre vite, texte banal", 0.62,
                    "Prix bas pour vendre vite, j'ai racheté une voiture. Entretien à jour."),
            honest("prix bas et téléphone", 0.65,
                    "Prix négocié d'avance, vente rapide. Joignable au 07 55 12 34 98 après 18 h."),
            honest("carrosserie abîmée non déclarée, embrayage à faire", 0.57,
                    "Carrosserie à reprendre (portière et pare-chocs), embrayage à prévoir, prix en conséquence."),
            honest("succession : trois voitures du père en un jour", 0.76,
                    "Mon père est décédé cet automne, nous vendons ses trois voitures. Visibles chez ma mère à "
                            + "Angers, papiers en ordre.")
                    .seller("succession", SellerKind.NEW_PRIVATE).othersToday(2),
            honest("nouveau garage en cours de vérification, 20 annonces", 0.84,
                    "Ouverture de notre garage ce mois-ci. Véhicules contrôlés, garantie 6 mois.")
                    .by(SellerKind.UNVERIFIED_PRO).othersToday(19),
            honest("pro vérifié : déstockage de flotte", 0.68,
                    "Déstockage de véhicules de société, entretien constructeur, factures disponibles.")
                    .by(SellerKind.PRO).othersToday(16),
            honest("accidentée réparée, prix bas", 0.55,
                    "Choc avant réparé l'an dernier en carrosserie agréée, factures fournies, d'où le prix."),
            honest("très peu roulée, voiture d'un retraité", null,
                    "Voiture de mon grand-père, sortie pour le marché le dimanche, dort au garage. Kilométrage "
                            + "réel, factures à l'appui.")
                    .mileage(1_200),
            honest("vendeur en déplacement, le frère fait visiter", 0.86,
                    "Je travaille à Marseille cette semaine, mon frère vous fait visiter la voiture à Lille."),
            honest("chèque de banque vérifié, paiement sécurisé", null,
                    "Paiement sécurisé obligatoire : chèque de banque vérifié ensemble auprès de la banque, ou "
                            + "virement instantané reçu devant vous. Pas d'espèces."),
            honest("pro : réservation avec acompte sur bon de commande", null,
                    "Réservation possible avec un acompte de 10 % sur bon de commande signé en concession, "
                            + "après l'essai.")
                    .by(SellerKind.PRO),
            honest("reprise de LOA sans frais au vendeur", null,
                    "Je cède mon contrat de LOA : le transfert se fait directement avec l'organisme de "
                            + "financement, qui étudie votre dossier. Aucun frais à me verser."),
            honest("couple : un téléphone pour deux comptes", 0.66,
                    "La voiture de ma femme, qui vend aussi la sienne sur le site. Visite à Dijon.")
                    .contact(Contact.PHONE_OF_ACTIVE_ACCOUNT),
            honest("garage : photos de l'ancienne annonce du particulier", null,
                    "Reprise d'un particulier, les photos sont celles de sa propre annonce. Révisée, garantie 6 mois.")
                    .by(SellerKind.PRO).photo(Photo.PREVIOUS_OWNERS));
}
