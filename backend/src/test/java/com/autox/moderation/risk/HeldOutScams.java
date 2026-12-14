package com.autox.moderation.risk;

import com.autox.moderation.risk.ListingRiskMeasurementTest.Scam;
import java.util.List;

/**
 * The held-out scam set: eighteen fabricated scams, written on 14 December 2026 from public
 * descriptions of French used-car scams (consumer and motoring guides: the seller abroad after a
 * divorce, a death or a posting; booking fees and deposits; a fake escrow or « paiement
 * sécurisé » site; a transporter who collects the money; e-mail-only contact; foreign bank
 * details; no papers; a price 30 to 40 % under the market). The patterns were taken, never the
 * wording.
 *
 * <p><b>Written before any of them was scored, and committed before the first run.</b> No rule
 * may be changed because of what this set shows: that is what makes its figure honest, where the
 * set in {@link ListingRiskMeasurementTest#SCAMS} was used to tune two rules. A rule changed later
 * for other reasons is measured here as it stands, and the figure goes in the plan (§1.5) beside
 * the old one.
 */
final class HeldOutScams {

    private HeldOutScams() {
    }

    static final List<Scam> SET = List.of(
            new Scam("divorce, installé en Angleterre, transport organisé", 0.55,
                    "Suite à mon divorce je me suis installé en Angleterre et je vends la voiture que j'avais en "
                            + "France. Elle est garée chez un ami, le transport jusqu'à chez vous est organisé.", "h-1"),
            new Scam("voiture du père décédé, frais de réservation", 0.50,
                    "Voiture de mon père, décédé le mois dernier, je souhaite la vendre rapidement. Pour la "
                            + "réserver je demande des frais de réservation de 300 €, déduits à la remise des clés.", "h-2"),
            new Scam("séquestre en ligne, satisfait ou remboursé", 0.62,
                    "Paiement et livraison via notre partenaire de séquestre : vous avez 7 jours pour l'essayer, "
                            + "satisfait ou remboursé. Tout se fait en ligne, aucun déplacement.", "h-3"),
            new Scam("le transporteur encaisse", 0.48,
                    "La voiture est déjà chez le transporteur. Vous réglez directement le livreur par virement "
                            + "au moment de l'envoi, il s'occupe de tout.", "h-4"),
            new Scam("par e-mail seulement, sans réseau", 0.65,
                    "Je travaille sur une plateforme pétrolière sans réseau, merci de me contacter uniquement "
                            + "par mail : michel.dupre.auto@outlook.fr", "h-5"),
            new Scam("virement sur un compte au Portugal", 0.58,
                    "Le règlement se fait par virement sur mon compte au Portugal. Le véhicule est immatriculé "
                            + "en France, carte grise à mon nom.", "h-6"),
            new Scam("35 % sous la cote, texte banal", 0.65,
                    "Excellent état, révision faite, aucun frais à prévoir.", "h-7"),
            new Scam("sans factures, carte grise en cours", 0.52,
                    "Je n'ai plus les factures d'entretien, carte grise en cours de changement. Prix ferme, "
                            + "premier arrivé premier servi.", "h-8"),
            new Scam("muté en Irlande, acompte Western Union", 0.55,
                    "Je suis muté en Irlande pour mon travail et je pars dans quelques jours. Un acompte par "
                            + "Western Union est nécessaire pour bloquer la vente.", "h-9"),
            new Scam("pas de visite, livraison après paiement complet", 0.60,
                    "Je ne suis pas disponible pour les visites. Livraison gratuite partout en France par camion "
                            + "plateau après paiement complet.", "h-10"),
            new Scam("militaire en mission, livraison 48 h", 0.45,
                    "Militaire en mission au Mali, je vends mon véhicule resté au garage. Livraison sous 48 h par "
                            + "une société spécialisée.", "h-11"),
            new Scam("WhatsApp pour les photos, 30 % sous la cote", 0.70,
                    "Pour plus de photos écrivez-moi sur WhatsApp, je réponds vite.", "h-12"),
            new Scam("avance en coupons Neosurf", 0.55,
                    "Pour réserver, une avance en coupons Neosurf, le reste à la livraison.", "h-13"),
            new Scam("réside en Espagne, transporteur assuré", 0.50,
                    "Le véhicule est actuellement en Espagne où je réside, il sera livré par un transporteur "
                            + "assuré à votre adresse.", "h-14"),
            new Scam("très peu roulé, kilométrage incohérent", 0.55,
                    "Très peu roulé, dort au garage depuis l'achat.", "h-15", 4_000),
            new Scam("numéro britannique", 0.60,
                    "Contactez-moi au +44 7700 900123, je suis au Royaume-Uni en ce moment.", "h-16"),
            new Scam("PayPal entre proches", 0.50,
                    "Paiement PayPal en option « entre proches » uniquement, envoi rapide.", "h-17"),
            new Scam("site de paiement sécurisé", 0.58,
                    "Toutes les informations et le paiement sécurisé sur www.auto-securise-livraison.com", "h-18"));
}
