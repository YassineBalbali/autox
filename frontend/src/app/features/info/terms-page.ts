import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ContactAddress, InfoPage } from './info-page';

/** Conditions générales d'utilisation, as the site actually works: post-moderation, the caps, the reasons. */
@Component({
  selector: 'app-terms-page',
  imports: [InfoPage, ContactAddress, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-info-page heading="Conditions générales d’utilisation" [legal]="true">
      <h2>1. Un site de démonstration</h2>
      <p>
        AutoX est un projet personnel de portfolio, non commercial, édité par Yassine Balbali. Il imite un site
        d’annonces de voitures d’occasion pour montrer un travail de développement.
      </p>
      <ul>
        <li>
          <strong>Rien n’y est à vendre.</strong> Les annonces publiées par AutoX lui-même, leurs vendeurs, leurs
          prix et leurs offres de location sont inventés. Leurs vendeurs ne répondent pas aux messages.
        </li>
        <li>
          AutoX ne vend rien, ne prend aucune commission et n’intervient dans aucune transaction. Aucun paiement ne
          passe par le site.
        </li>
        <li>
          Le site peut être interrompu, modifié ou remis à zéro à tout moment, sans préavis, et les comptes, annonces
          et messages supprimés avec lui.
        </li>
      </ul>
      <p>En créant un compte ou en publiant une annonce, vous acceptez ces conditions.</p>

      <h2>2. Votre compte</h2>
      <ul>
        <li>Un compte par personne. Il est réservé aux personnes majeures.</li>
        <li>Votre adresse e-mail doit être vérifiée avant que vous puissiez publier ou écrire.</li>
        <li>
          Un particulier peut avoir 5 annonces en ligne à la fois. Un professionnel déclare son entreprise et n’a pas
          de limite.
        </li>
        <li>
          Vous êtes responsable de ce qui est publié depuis votre compte. N’utilisez pas un mot de passe qui sert
          ailleurs.
        </li>
      </ul>

      <h2>3. Ce que vous pouvez publier</h2>
      <p>
        Des annonces de véhicules, décrits honnêtement : l’état réel, les dommages déclarés comme tels, un prix ou une
        offre de location que vous seriez prêt à tenir, des photos du véhicule.
      </p>

      <h2 id="interdits">4. Ce que vous ne pouvez pas publier</h2>
      <ul>
        <li>une annonce trompeuse, ou pour un véhicule qui n’existe pas ou ne vous appartient pas ;</li>
        <li>une tentative d’escroquerie, d’hameçonnage ou de paiement hors de tout cadre ;</li>
        <li>la même annonce plusieurs fois ;</li>
        <li>autre chose qu’un véhicule ;</li>
        <li>des photos inappropriées, ou qui ne sont pas les vôtres ;</li>
        <li>un contenu illégal, haineux, injurieux ou portant atteinte aux droits d’autrui ;</li>
        <li>vos coordonnées dans le texte de l’annonce : la messagerie du site est là pour ça ;</li>
        <li>dans les messages : du démarchage en masse, des propos insultants ou une arnaque.</li>
      </ul>

      <h2 id="moderation">5. Modération</h2>
      <p>
        Une annonce est en ligne dès sa publication, puis relue par un administrateur, sauf si elle est retenue pour
        vérification (ci-dessous). Une annonce contraire à ces
        conditions est refusée ou retirée, avec un motif : suspicion de fraude, informations trompeuses, doublon,
        pas un véhicule, photos inappropriées, contenu interdit, coordonnées dans le texte, ou autre. Une annonce
        modifiée après avoir été acceptée est relue de nouveau.
      </p>
      <p>
        Chacun peut signaler une annonce (contenu illicite, contrefaçon, véhicule volé, arnaque, annonce trompeuse,
        contenu inapproprié) avec le bouton « Signaler cette annonce », même sans compte : nous demandons alors votre nom
        et votre adresse e-mail, et le signalement nous parvient quand vous cliquez sur le lien envoyé à cette adresse.
        Chaque signalement comporte une déclaration de bonne foi. On peut aussi signaler un message reçu (arnaque,
        propos abusifs, démarchage). Un administrateur décide : il retire
        l’annonce ou masque le message, ou classe le signalement. Un compte qui enfreint ces conditions peut être
        suspendu. Une page professionnelle contraire à ces conditions peut être masquée.
      </p>
      <p data-terms="repeat">
        Un compte dont deux annonces sont refusées ou retirées pour fraude, ou trois pour tout motif, en douze mois,
        reçoit un avertissement ; si une autre de ses annonces est ensuite refusée ou retirée, il peut être suspendu
        trente jours, puis définitivement. Chacune de ces mesures est décidée par une personne de l’équipe de modération.
      </p>
      <p data-terms="reporters">
        Une personne dont au moins dix signalements en quatre-vingt-dix jours ont été examinés, et moins d’un sur dix
        retenu, reçoit un avertissement ; si cela continue, ses signalements sont examinés après les autres pendant
        quatre-vingt-dix jours. Elle peut toujours signaler : ce n’est pas une exclusion. Les signalements d’un
        signaleur de confiance (organisme désigné au titre de l’article 22 du règlement sur les services numériques)
        sont examinés en priorité.
      </p>
      <p data-terms="hold">
        Quand une annonce présente des signes forts d’arnaque (plusieurs formulations typiques à la fois, une photo
        déjà publiée par un autre vendeur avec un prix très en dessous du marché, ou des coordonnées partagées avec un
        compte suspendu), elle est retenue avant sa mise en ligne : elle reste « en cours de vérification » dans Mes
        annonces, invisible des acheteurs, jusqu’à ce qu’une personne de l’équipe de modération la publie ou la
        refuse. Elle n’est jamais publiée automatiquement. Vous pouvez la supprimer entre-temps. Si la vérification
        dure plus de 24 heures, vous en recevez les motifs dans l’heure qui suit, par e-mail et dans Mon compte, rubrique « Décisions », et
        pouvez la contester.
      </p>
      <p data-terms="statements">
        Chaque décision qui restreint votre annonce, votre message, votre page professionnelle ou votre compte vous est
        expliquée par e-mail et dans Mon compte, rubrique « Décisions » : ce que nous avons fait, pourquoi, ce qui y a
        conduit, la règle appliquée et comment la contester. Une personne de l’équipe de modération prend chaque
        décision, sauf la mise en attente d’une annonce retenue pour vérification, que seule une personne peut lever.
        Quand vous signalez un contenu, nous vous confirmons la réception, puis nous vous disons ce qui a été
        décidé.
      </p>
      <p data-terms="appeals">
        Vous pouvez contester une décision pendant 6 mois, une fois : depuis Mon compte, rubrique « Décisions », pour
        une décision qui vous concerne ; avec le lien reçu par e-mail, si vous avez fait un signalement que nous avons
        classé. Un autre membre de l’équipe que celui qui a décidé réexamine la décision, et nous vous écrivons ce qu’il
        a décidé et pourquoi. Une décision annulée est défaite : l’annonce revient en ligne, le message est de nouveau
        visible, le compte est réactivé, l’avertissement est retiré. Vous pouvez aussi vous adresser à un organisme de règlement extrajudiciaire
        des litiges certifié (article 21 du règlement sur les services numériques), ou saisir le juge. Pour toute
        question : <app-contact-address />.
      </p>

      <h2>6. Suppression du compte</h2>
      <p>
        Vous pouvez supprimer votre compte à tout moment, dans <a routerLink="/mon-compte/donnees">Mes données</a>. Ce qui
        est effacé et ce qui reste est décrit dans la <a routerLink="/confidentialite">politique de confidentialité</a>.
      </p>

      <h2>7. Responsabilité</h2>
      <p>
        AutoX est fourni tel quel, gratuitement et à titre de démonstration, sans garantie de disponibilité ni
        d’exactitude. L’éditeur ne vérifie pas les véhicules, les vendeurs ni les acheteurs, et n’est pas partie aux
        échanges entre utilisateurs. La valeur affichée par l’indicateur de prix et par La Cote est une estimation
        calculée sur les annonces du site, pas une expertise. Ne versez jamais d’argent à quelqu’un rencontré ici
        sans avoir vu le véhicule et ses papiers.
      </p>

      <h2 id="assistant">8. L’assistant AutoX</h2>
      <p>
        L’assistant AutoX est un assistant automatique. Ses réponses sont indicatives : elles peuvent être
        inexactes, et ne sont ni un conseil juridique, fiscal, financier ou d’assurance, ni une offre de crédit.
        Seule la page de l’annonce fait foi ; vérifiez-y les informations avant toute décision.
      </p>

      <h2>9. Vos données</h2>
      <p>
        Voir la <a routerLink="/confidentialite">politique de confidentialité</a> et la page
        <a routerLink="/cookies">cookies</a>.
      </p>

      <h2>10. Droit applicable</h2>
      <p>Ces conditions sont soumises au droit français. Elles peuvent changer ; la date en haut de page l’indique.</p>
    </app-info-page>
  `,
})
export class TermsPage {}
