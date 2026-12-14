package com.autox.moderation.risk;

import static org.assertj.core.api.Assertions.assertThat;

import com.autox.moderation.risk.ScamPhrases.Rule;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** S3's phrases: what each rule must catch, and the honest sentences it must leave alone. */
class ScamPhrasesTest {

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource(delimiter = '|', value = {
            "OFF_PLATFORM_PAYMENT | Paiement par mandat cash uniquement.",
            "OFF_PLATFORM_PAYMENT | Règlement par Western Union, frais partagés.",
            "OFF_PLATFORM_PAYMENT | Payment by westernunion only",
            "OFF_PLATFORM_PAYMENT | Je demande des coupons PCS pour réserver.",
            "OFF_PLATFORM_PAYMENT | Un acompte avant la visite est demandé.",
            "OFF_PLATFORM_PAYMENT | Virement bancaire avant toute visite.",
            "OFF_PLATFORM_PAYMENT | Paiement par Transcash accepté",
            "SHIPPED_FROM_ABROAD | Je suis actuellement à l’étranger pour mon travail.",
            "SHIPPED_FROM_ABROAD | je me trouve a l'etranger",
            "SHIPPED_FROM_ABROAD | La voiture est expédiée par transporteur, assurance comprise.",
            "SHIPPED_FROM_ABROAD | Livraison par la société de transport sous 3 jours.",
            "SHIPPED_FROM_ABROAD | Le véhicule vous est livré à votre domicile par un transporteur.",
            "VEHICLE_ABROAD | Le véhicule se trouve actuellement en Espagne.",
            "VEHICLE_ABROAD | La voiture est au Royaume-Uni chez ma mère.",
            "VEHICLE_ABROAD | Le VÉHICULE EST DÉJÀ EN ITALIE",
            "VEHICLE_ABROAD | Véhicule importé, se trouve actuellement en Allemagne.",
            "URGENCY | Vente urgente cause départ à l’étranger.",
            "URGENCY | Je vends suite à une mutation.",
            "URGENCY | Prix bas car expatriation prochaine.",
            "OFF_PLATFORM_PAYMENT | Règlement PayPal entre amis seulement.",
            "SHIPPED_FROM_ABROAD | Suite à mon divorce je me suis installée en Angleterre.",
            "SHIPPED_FROM_ABROAD | Militaire en mission au Mali jusqu'en mars.",
            "SHIPPED_FROM_ABROAD | Elle est en Espagne où je réside depuis deux ans.",
            "SHIPPED_FROM_ABROAD | Je suis au Royaume-Uni en ce moment.",
            "BOOKING_FEE | Des frais de réservation de 200 € sont demandés.",
            "BOOKING_FEE | Pour la réserver, une avance de 300 €.",
            "BOOKING_FEE | Un acompte est nécessaire pour bloquer la vente.",
            "FAKE_ESCROW | Paiement via notre partenaire de séquestre.",
            "FAKE_ESCROW | Essai de 7 jours, satisfait ou remboursé.",
            "FAKE_ESCROW | Paiement sécurisé sur www.exemple-auto.com",
            "PAY_THE_CARRIER | Vous payez directement le transporteur à la livraison.",
            "FOREIGN_ACCOUNT | Virement sur mon compte en Belgique.",
            "FOREIGN_ACCOUNT | IBAN étranger, frais à ma charge.",
            "NO_VISIT_PAY_FIRST | Je ne suis pas disponible pour les visites.",
            "NO_VISIT_PAY_FIRST | Livraison après paiement complet.",
    })
    void catches(Rule rule, String text) {
        assertThat(ScamPhrases.find(text)).extracting(ScamPhrases.Found::rule).containsExactly(rule);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Livraison possible partout en France, nous consulter.",
            "Paiement comptant ou financement, reprise possible.",
            "Virement bancaire à la remise des clés.",
            "Véhicule visible à Lyon sur rendez-vous.",
            "Importée d'Allemagne en 2021, carte grise française.",
            "Première main, carnet d'entretien à jour, factures.",
            "Entretien chez Peugeot, transport assuré jusqu'au garage.",
            "Garantie 12 mois, contrôle technique OK.",
            "Vendue car achat d'un véhicule plus grand.",
            "Pneus neufs, vidange faite, aucun frais à prévoir.",
            "Possibilité de livraison par nos soins en Île-de-France.",
            "Réservation en concession sur bon de commande.",
            "Visite possible tous les jours, sauf le dimanche.",
            "Je vis à Bordeaux, la voiture aussi.",
            "Garantie constructeur, satisfaite de cette voiture.",
            "Le garage peut vous la réserver une semaine sans frais.",
            "Compte rendu du contrôle technique en photo.",
    })
    void leavesHonestSentencesAlone(String text) {
        assertThat(ScamPhrases.find(text)).isEmpty();
    }

    @org.junit.jupiter.api.Test
    void eachRuleOnceAndThePhraseAsFound() {
        var found = ScamPhrases.find("Je suis à l'étranger. Paiement par Western Union. Western Union encore.");
        assertThat(found).extracting(ScamPhrases.Found::rule)
                .containsExactly(Rule.OFF_PLATFORM_PAYMENT, Rule.SHIPPED_FROM_ABROAD);
        assertThat(found.get(0).phrase()).isEqualTo("Western Union");
        // Matched without accents, shown as the seller wrote it.
        assertThat(ScamPhrases.find("Je suis  actuellement à l’étranger.").get(0).phrase())
                .isEqualTo("Je suis actuellement à l’étranger");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Me contacter uniquement par WhatsApp. | uniquement par WhatsApp",
            "Contact par mail seulement, merci. | par mail seulement",
            "Merci de me contacter uniquement par e-mail : a@b.fr | uniquement par e-mail",
            "Je ne réponds pas aux messages. | ne réponds pas aux messages",
    })
    void offSiteOnly(String text, String phrase) {
        assertThat(ScamPhrases.offSiteOnly(text)).contains(phrase);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Contact par la messagerie du site.",
            "Écrivez-moi, je réponds vite.",
            "Disponible par téléphone ou par messagerie.",
    })
    void notOffSiteOnly(String text) {
        assertThat(ScamPhrases.offSiteOnly(text)).isEmpty();
    }
}
