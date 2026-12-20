import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ContactAddress, InfoPage } from './info-page';

/**
 * Politique de confidentialité, written from the code: the tables, the sweepers and their
 * retention constants (AuthMaintenanceSweeper, the throttles, the listing expiry), the providers
 * the server calls. A change to any of those is a change to this page.
 */
@Component({
  selector: 'app-privacy-page',
  imports: [InfoPage, ContactAddress, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-info-page
      heading="Politique de confidentialité"
      lede="Ce qu’AutoX enregistre sur vous, pourquoi, combien de temps, et qui le traite."
      [legal]="true"
    >
      <h2>Qui est responsable</h2>
      <p>
        Le responsable du traitement est Yassine Balbali, éditeur d’AutoX, un projet personnel de portfolio
        sans activité commerciale (<a routerLink="/mentions-legales">mentions légales</a>). Pour toute question
        ou demande : <app-contact-address />.
      </p>
      <p>
        AutoX est un site de démonstration. N’y saisissez pas de données personnelles réelles dont vous
        n’avez pas besoin, ni un mot de passe utilisé ailleurs.
      </p>

      <h2>Ce que nous enregistrons</h2>
      <div class="info__table">
        <table>
          <thead>
            <tr><th scope="col">Données</th><th scope="col">Pourquoi</th><th scope="col">Combien de temps</th></tr>
          </thead>
          <tbody>
            <tr>
              <td>
                <strong>Votre compte</strong> : adresse e-mail, mot de passe (chiffré, jamais en clair), nom
                affiché, et si vous les renseignez prénom, nom et téléphone ; pays, langue, type de compte, dates
                d’inscription, de vérification de l’adresse et de dernière connexion.
              </td>
              <td>Vous identifier et faire fonctionner votre compte.</td>
              <td>Jusqu’à ce que vous supprimiez le compte.</td>
            </tr>
            <tr>
              <td>
                <strong>Votre entreprise</strong> (comptes professionnels) : raison sociale, forme juridique,
                SIRET, TVA, site web, description, adresse, téléphone, et où en est sa vérification (« Pro vérifié
                par AutoX ») avec le motif d’un refus.
              </td>
              <td>Présenter le professionnel sur ses annonces ; vérifier l’entreprise dans le répertoire public.</td>
              <td>Tant que le compte existe.</td>
            </tr>
            <tr data-retention="pro-verification">
              <td>
                <strong>Les décisions de vérification</strong> (comptes professionnels) : chaque décision « Pro vérifié »,
                avec l’adresse e-mail de l’administrateur, la date, le motif d’un refus, et le SIRET et la raison sociale
                vérifiés à ce moment-là.
              </td>
              <td>
                Pouvoir justifier un badge affiché ou refusé, et en retrouver l’auteur ; garder la trace des
                professionnels qui ont vendu sur AutoX (règlement sur les services numériques, article 30).
              </td>
              <td>Tant que le compte existe, puis 6 mois après sa suppression ; effacées ensuite.</td>
            </tr>
            <tr>
              <td>
                <strong>Vos annonces</strong> : le véhicule, son prix, sa description, le code postal et la ville
                où il se trouve, l’historique de ses prix, son nombre de vues.
              </td>
              <td>Les publier, les rechercher, les modérer.</td>
              <td>
                En ligne 60 jours, puis expirée. Une annonce que vous supprimez disparaît du site aussitôt, et elle est
                effacée 30 jours plus tard. Une annonce expirée ou vendue reste enregistrée, pour que vous la
                retrouviez dans vos annonces, jusqu’à ce que vous la supprimiez.
              </td>
            </tr>
            <tr>
              <td>
                <strong>Vos photos</strong>. Les métadonnées des fichiers (dont la position GPS de l’appareil)
                sont retirées à l’envoi.
              </td>
              <td>Illustrer vos annonces.</td>
              <td>
                Avec l’annonce : effacées avec elle, 30 jours après sa suppression. Un envoi jamais confirmé est effacé
                dans l’heure.
              </td>
            </tr>
            <tr>
              <td>
                <strong>Vos messages</strong> : le texte, l’expéditeur, la date, et quand chacun les a lus. Si un
                message est signalé : le motif, la note éventuelle et la décision.
              </td>
              <td>Permettre aux acheteurs et vendeurs de se parler ; traiter les signalements.</td>
              <td>
                Une conversation est effacée, avec ses messages, un an après son dernier message ; plus tard seulement
                si un de ses messages fait l’objet d’un signalement en cours.
              </td>
            </tr>
            <tr>
              <td>
                <strong>Vos signalements d’annonces</strong> : l’annonce, le motif, la précision éventuelle, et la
                décision du modérateur.
              </td>
              <td>Retirer les annonces frauduleuses ou trompeuses.</td>
              <td>Effacés avec l’annonce, ou avec votre compte.</td>
            </tr>
            <tr>
              <td>
                <strong>Vos recherches enregistrées</strong> : les critères, leur nom, et les annonces déjà
                envoyées par alerte.
              </td>
              <td>Vous envoyer chaque matin les nouvelles annonces qui y répondent.</td>
              <td>Jusqu’à ce que vous les supprimiez.</td>
            </tr>
            <tr>
              <td>
                <strong>Vos sessions</strong> : un libellé de l’appareil, le navigateur, l’adresse IP, les dates de
                connexion et d’utilisation.
              </td>
              <td>Vous garder connecté, et vous montrer les appareils connectés pour en déconnecter un.</td>
              <td>Une session vaut 90 jours ; elle est effacée 30 jours après son expiration.</td>
            </tr>
            <tr>
              <td>
                <strong>Les liens envoyés par e-mail</strong> : vérification d’adresse et réinitialisation du mot de
                passe (avec l’adresse IP de la demande). Seule une empreinte du lien est conservée.
              </td>
              <td>Vérifier votre adresse, vous laisser changer de mot de passe.</td>
              <td>Valables 24 heures (vérification) et 30 minutes (réinitialisation) ; effacés 30 jours après.</td>
            </tr>
            <tr>
              <td>
                <strong>Les e-mails envoyés</strong> : destinataire, objet, contenu, état de l’envoi.
              </td>
              <td>Les envoyer, réessayer en cas d’échec.</td>
              <td>90 jours après l’envoi.</td>
            </tr>
            <tr>
              <td>
                <strong>Les compteurs anti-abus</strong> : l’adresse IP ou le compte, et un nombre de tentatives
                (connexion, inscription, mot de passe oublié, messages, consultation, recherche intelligente,
                assistant).
              </td>
              <td>Limiter les abus et les attaques.</td>
              <td>Effacés 24 heures après la dernière tentative.</td>
            </tr>
            <tr data-retention="admin-log">
              <td>
                <strong>Le journal d’administration</strong> : suspensions, réactivations, changements de rôle et
                désignations de signaleurs de confiance des comptes, avec l’adresse e-mail du compte et de l’administrateur, et le motif.
              </td>
              <td>Pouvoir justifier une décision et en retrouver l’auteur.</td>
              <td>
                Un an après chaque action, puis effacé. Quand un compte est supprimé, ce journal ne garde plus son
                adresse, ni le motif écrit à son sujet.
              </td>
            </tr>
            <tr data-retention="notices">
              <td>
                <strong>Un signalement fait sans compte</strong> : votre nom, votre adresse e-mail, l’annonce, le motif,
                la précision éventuelle et votre déclaration de bonne foi.
              </td>
              <td>
                Traiter le signalement et vous dire ce qui a été décidé (règlement sur les services numériques,
                article 16).
              </td>
              <td>
                Tant que l’adresse n’est pas confirmée : 24 heures, puis effacé. Confirmé : un an après la décision,
                puis effacé.
              </td>
            </tr>
            <tr data-retention="appeals">
              <td>
                <strong>Vos contestations</strong> : votre texte, la décision contestée, la réponse et ses motifs, qui
                a décidé.
              </td>
              <td>Réexaminer la décision (règlement sur les services numériques, article 20).</td>
              <td>Un an après la réponse, puis effacées ; avec votre compte s’il est supprimé avant.</td>
            </tr>
            <tr data-retention="statements">
              <td>
                <strong>Les décisions de modération qui vous concernent</strong> (annonce refusée ou retirée, message
                masqué, page professionnelle masquée, avertissement, compte suspendu, signalements examinés après les
                autres) : ce qui a été fait, le motif, ce que le
                modérateur vous a écrit, ce qui y a conduit (un signalement et sa date, ou un examen), la règle
                appliquée.
              </td>
              <td>
                Vous expliquer chaque décision et vous permettre de la contester (règlement sur les services
                numériques, article 17).
              </td>
              <td>Un an après la décision, puis effacées ; avec votre compte s’il est supprimé avant.</td>
            </tr>
            <tr data-retention="account-suggestions">
              <td>
                <strong>Une mesure suggérée et écartée</strong> : quand la file de modération suggère un avertissement
                ou une suspension (<a routerLink="/conditions-generales" fragment="moderation">conditions, article 5</a>)
                et qu’un modérateur décide de ne rien faire, la date, qui l’a décidé et sa note éventuelle.
              </td>
              <td>Ne pas vous suggérer de nouveau la même mesure tant que rien de nouveau ne s’est produit.</td>
              <td>Un an, puis effacée ; avec votre compte s’il est supprimé avant.</td>
            </tr>
            <tr data-retention="detection">
              <td>
                <strong>La détection des annonces suspectes</strong> : pour chaque annonce publiée, un score et ce
                qui l’a fait monter (<a routerLink="/confidentialite" fragment="detection">ci-dessous</a>).
              </td>
              <td>Montrer en premier aux modérateurs les annonces qui ressemblent à une arnaque.</td>
              <td>
                Remplacé à chaque modification de l’annonce ; effacé avec elle. Pour la page
                <a routerLink="/transparence">Transparence</a>, seule la trace qu’une annonce a été signalée ou retenue
                par la détection, et quand, est gardée deux ans, sans rien qui vous désigne.
              </td>
            </tr>
            <tr data-retention="photo-hashes">
              <td>
                <strong>L’empreinte de vos photos</strong> : un nombre calculé à partir de chaque photo publiée, qui
                permet de reconnaître la même image ailleurs, sans pouvoir la reconstituer.
              </td>
              <td>Repérer une photo reprise de l’annonce d’un autre vendeur.</td>
              <td>Effacée avec la photo ; 90 jours après la suppression ou l’expiration de l’annonce.</td>
            </tr>
            <tr data-retention="contact-digests">
              <td>
                <strong>L’empreinte de votre téléphone et de votre adresse e-mail</strong> : une valeur chiffrée avec
                une clé secrète, qui permet de reconnaître les mêmes coordonnées sans les conserver en clair.
              </td>
              <td>Repérer un compte suspendu qui revient sous un autre nom.</td>
              <td>
                Remplacée quand vous modifiez vos coordonnées ; effacée avec votre compte. Si le compte était
                suspendu, conservée 12 mois après sa suppression.
              </td>
            </tr>
            <tr data-retention="push-devices">
              <td>
                <strong>Notifications de l’application</strong> : un identifiant technique de votre téléphone fourni
                par Google (Firebase Cloud Messaging), la version de l’application et la date de dernière utilisation ;
                vos choix de notifications.
              </td>
              <td>
                Vous prévenir d’un nouveau message sur votre téléphone, si vous l’avez accepté. Les notifications ne
                contiennent ni le texte des messages ni le nom de l’expéditeur.
              </td>
              <td>
                Tant que vous êtes connecté dans l’application ; supprimé à la déconnexion, après 60 jours sans
                ouverture de l’application, ou avec votre compte. Les notifications envoyées sont effacées après
                7 jours.
              </td>
            </tr>
            <tr data-retention="favourites">
              <td>
                <strong>Favoris enregistrés sur votre compte</strong> (si vous êtes connecté) : les annonces, la date
                et le prix au moment où vous les avez gardées, et la dernière baisse de prix signalée.
              </td>
              <td>
                Retrouver vos favoris sur tous vos appareils, et vous prévenir d’une baisse de prix d’au moins 2 % et
                100 € : par notification dans l’application (désactivable), et par e-mail une fois par jour au plus si
                vous l’avez demandé. Le vendeur ne voit pas qui a gardé son annonce.
              </td>
              <td>
                Jusqu’à ce que vous retiriez le favori, que l’annonce soit effacée, ou avec votre compte. Déconnecté,
                vos favoris restent dans ce navigateur seulement.
              </td>
            </tr>
            <tr data-retention="for-you">
              <td>
                <strong>Suggestions « Pour vous »</strong> : les identifiants de vos favoris et des annonces vues
                récemment, envoyés par votre appareil pour cette seule demande ; et, pour tous, un compteur des clics
                sur ces suggestions et sur les annonces similaires, par jour.
              </td>
              <td>
                Vous proposer des annonces proches de celles qui vous intéressent, et savoir si ces suggestions servent.
                Les annonces vues récemment restent dans ce navigateur ; « Effacer l’historique » les oublie.
              </td>
              <td>
                Pour la demande, rien n’est gardé : le serveur répond et oublie. Le compteur, qui ne dit rien de
                personne, 13 mois.
              </td>
            </tr>
            <tr>
              <td>
                <strong>Les décisions de modération</strong> sur les annonces : la décision, son motif, la date.
              </td>
              <td>Pouvoir justifier une décision.</td>
              <td>
                Sans limite de durée : elles ne gardent ni nom ni adresse, et la note du modérateur est effacée avec
                l’annonce.
              </td>
            </tr>
            <tr>
              <td>
                <strong>Les journaux techniques</strong> du serveur, qui peuvent contenir une adresse IP.
              </td>
              <td>Diagnostiquer les pannes et les abus.</td>
              <td>Selon la durée de conservation de l’hébergeur (Render).</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p>
        AutoX compte aussi, sans rien qui vous identifie, les filtres de recherche utilisés par heure (effacés
        après 200 jours), le nombre de recherches intelligentes par jour, et l’usage de l’assistant
        (<a routerLink="/confidentialite" fragment="assistant">ci-dessous</a>).
      </p>

      <h2 id="assistant">L’assistant AutoX</h2>
      <p>
        L’assistant AutoX, quand il est activé, est un assistant automatique fondé sur l’intelligence
        artificielle. Il répond à partir des annonces, des outils du site et des pages d’aide.
      </p>
      <ul data-assistant>
        <li>
          <strong>Ce qui est envoyé à Groq</strong> : votre message et vos quatre messages précédents dans la
          conversation ; pour chaque annonce affichée, sa marque et son modèle tels qu’ils figurent au catalogue,
          son année, son kilométrage, son prix ou son loyer, son énergie, sa boîte de vitesses et si elle est
          endommagée ; les critères de votre dernière recherche et la voiture que vous avez décrite ; et les
          consignes de l’assistant. Jamais votre nom, votre adresse e-mail, votre compte ou votre adresse IP, ni
          un texte écrit par un vendeur (titre, description, version, ville, nom).
        </li>
        <li>
          <strong>Vos coordonnées sont retirées avant l’envoi</strong> : une adresse e-mail ou un numéro de
          téléphone écrit dans un message est remplacé avant que le message parte chez Groq.
        </li>
        <li>
          <strong>Aucune conversation n’est conservée</strong>, ni par AutoX ni dans votre navigateur : elle
          reste affichée tant que l’onglet est ouvert, et disparaît quand vous le fermez ou rechargez la page.
        </li>
        <li>
          <strong>Ce qu’AutoX compte</strong> : par jour, le nombre d’échanges, de refus et de jetons utilisés ;
          par heure, les jetons, pour la limite quotidienne (effacés après 48 heures) ; et le compteur anti-abus
          décrit plus haut. Aucun ne contient vos messages.
        </li>
        <li>
          <strong>Chez Groq</strong> : les messages sont traités aux États-Unis. La conservation zéro des données
          (« Zero Data Retention ») est activée sur le compte d’AutoX : Groq ne garde pas les messages après avoir
          répondu.
        </li>
      </ul>

      <h2 id="detection">Détection des annonces suspectes</h2>
      <p>
        Quand une annonce est publiée, renouvelée ou modifiée, AutoX la compare à des signes connus d’arnaque et
        calcule un score. Une annonce dont le score est élevé est montrée en premier aux modérateurs, avec ce qui a
        été relevé. Ce qui est regardé :
      </p>
      <ul data-detection>
        <li><strong>Le prix</strong>, comparé à celui des annonces semblables (même modèle, années et kilométrage proches) ;</li>
        <li><strong>Le texte</strong> : des formules typiques des arnaques (paiement par mandat ou coupon, véhicule à l’étranger livré par transporteur, départ précipité) ;</li>
        <li><strong>Des coordonnées écrites dans l’annonce</strong> : numéro de téléphone, adresse e-mail, lien, WhatsApp, ou la demande d’être contacté uniquement hors du site ;</li>
        <li><strong>Les photos</strong> : une photo déjà publiée par un autre vendeur, reconnue par son empreinte ;</li>
        <li><strong>Les coordonnées du compte</strong> : un téléphone ou une adresse e-mail déjà utilisés par un autre compte, notamment un compte suspendu, reconnus par leur empreinte chiffrée ;</li>
        <li><strong>Le rythme de publication</strong> : un compte tout récent qui publie plusieurs annonces en une journée ;</li>
        <li><strong>Des valeurs impossibles</strong> : kilométrage, année, état ou puissance qui ne peuvent pas être vrais ensemble ;</li>
        <li><strong>L’historique du vendeur sur AutoX</strong> : une annonce déjà retirée pour fraude, ou des signalements confirmés.</li>
      </ul>
      <p data-detection-human>
        <strong>Une personne décide toujours.</strong> Le score ne retire et ne refuse aucune annonce : il change
        l’ordre dans lequel les modérateurs examinent les annonces. Dans les cas les plus nets, une annonce est
        retenue avant sa mise en ligne, « en cours de vérification », jusqu’à ce qu’une personne la publie ou la
        refuse ; elle n’est jamais publiée ni refusée automatiquement. Au-delà de 24 heures de vérification, vous en
        recevez les motifs dans l’heure qui suit et pouvez la contester. Si une annonce est refusée ou retirée, vous en recevez les motifs et
        pouvez contester la décision. Aucune donnée ne quitte AutoX pour ce calcul. Base : l’intérêt légitime de protéger
        les acheteurs et les vendeurs contre la fraude.
      </p>

      <h2>Ce qui est public</h2>
      <p>
        Vos annonces, avec la ville et le code postal du véhicule, votre nom affiché et, pour un professionnel, les
        informations de l’entreprise et sa page dans l’<a routerLink="/professionnels">annuaire des professionnels</a> :
        présentation, horaires, site web, logo, la ville de ses annonces, si l’entreprise a été vérifiée, et le
        téléphone et l’adresse de l’établissement s’il choisit de les afficher (l’adresse ne l’est pas par défaut :
        celle d’un entrepreneur individuel peut être son domicile ; sans elle, l’itinéraire mène à son nom et sa ville).
        Votre adresse e-mail et votre téléphone personnel ne sont jamais affichés.
        Les administrateurs du site voient les comptes, les annonces et les messages signalés.
      </p>

      <h2>Sur quelle base</h2>
      <ul>
        <li>Le compte, les annonces, les messages et les alertes : le service que vous demandez en vous inscrivant.</li>
        <li>
          Les sessions, les compteurs anti-abus, les journaux et la modération : l’intérêt légitime de protéger le
          site et ses utilisateurs.
        </li>
      </ul>
      <p>AutoX ne fait ni publicité, ni profilage, ni revente de données.</p>

      <h2>Qui traite vos données</h2>
      <div class="info__table">
        <table>
          <thead>
            <tr><th scope="col">Prestataire</th><th scope="col">Rôle</th><th scope="col">Où</th></tr>
          </thead>
          <tbody>
            <tr>
              <td>Render, Inc.</td>
              <td>Fait tourner le serveur d’AutoX ; conserve ses journaux techniques.</td>
              <td>Serveurs à Francfort (Allemagne) ; société américaine.</td>
            </tr>
            <tr>
              <td>Neon, LLC (Databricks)</td>
              <td>Héberge la base de données : tout ce qui est décrit plus haut.</td>
              <td>Serveurs à Francfort (Allemagne) ; société américaine.</td>
            </tr>
            <tr>
              <td>Supabase Pte. Ltd.</td>
              <td>Stocke les photos.</td>
              <td>Stockage en Irlande ; société singapourienne.</td>
            </tr>
            <tr>
              <td>Vercel Inc.</td>
              <td>Sert les pages du site ; voit l’adresse IP et le navigateur de chaque visiteur.</td>
              <td>Réseau mondial ; société américaine.</td>
            </tr>
            <tr>
              <td>Brevo (Sendinblue SAS)</td>
              <td>
                Envoie les e-mails : vérification, mot de passe, nouveaux messages, alertes, décisions de modération,
                accusés de réception et suites de vos signalements. Brevo remplace les liens
                des e-mails par des liens de suivi, et enregistre donc les clics.
              </td>
              <td>France.</td>
            </tr>
            <tr>
              <td>Groq LLC</td>
              <td>
                Interprète le texte tapé dans la recherche intelligente (« SUV diesel de moins de 20 000 € ») et les
                messages écrits à l’<a routerLink="/confidentialite" fragment="assistant">assistant</a>, quand ils
                sont activés. Ce texte est envoyé à Groq ; AutoX ne le conserve pas. N’y écrivez rien de personnel.
              </td>
              <td>États-Unis.</td>
            </tr>
            <tr data-processor="firebase">
              <td>Google Ireland Limited (Firebase Cloud Messaging)</td>
              <td>
                Remet les notifications de l’application Android, si vous les avez acceptées : reçoit l’identifiant
                technique du téléphone et le contenu de la notification (« Nouveau message — À propos de : » et le
                titre public de l’annonce), jamais le texte du message ni un nom. Rien d’autre de Firebase n’est
                utilisé : ni statistiques ni rapports d’erreurs.
              </td>
              <td>Union européenne et États-Unis (Data Privacy Framework).</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p>
        Plusieurs de ces sociétés sont établies hors de l’Union européenne. Les garanties qu’elles appliquent aux
        transferts de données sont décrites dans leurs propres conditions.
      </p>

      <h2>Vos droits</h2>
      <p>
        Vous pouvez demander l’accès à vos données, leur rectification, leur effacement, leur portabilité, la
        limitation de leur traitement, ou vous y opposer. Écrivez à <app-contact-address /> ; la réponse vient
        dans un délai d’un mois.
      </p>
      <p>L’essentiel se fait directement sur le site :</p>
      <ul>
        <li>
          télécharger une copie de vos données (compte, annonces, conversations, recherches, sessions), dans
          <a routerLink="/mon-compte/donnees">Mes données</a> ;
        </li>
        <li>supprimer votre compte, au même endroit, avec votre mot de passe ;</li>
        <li>modifier votre profil et les informations de votre entreprise, dans <a routerLink="/mon-compte">Mon compte</a> ;</li>
        <li>déconnecter un appareil, dans <a routerLink="/mon-compte/sessions">Appareils connectés</a> ;</li>
        <li>supprimer une annonce, dans <a routerLink="/mes-annonces">Mes annonces</a> ;</li>
        <li>
          supprimer une recherche enregistrée ou en suspendre les alertes, dans
          <a routerLink="/mes-recherches">Mes recherches</a>, ou par le lien de désabonnement de chaque alerte.
        </li>
      </ul>

      <h3>Quand vous supprimez votre compte</h3>
      <ul data-deletion>
        <li>
          Sont effacés : votre profil (adresse e-mail, nom, téléphone, entreprise), vos annonces et leurs photos, vos
          recherches enregistrées, vos sessions, vos signalements d’annonces.
        </li>
        <li>
          Vos conversations restent pour les personnes avec qui vous avez échangé : vos messages y apparaissent sous
          « Compte supprimé », sans leur texte. Un message qui fait l’objet d’un signalement en cours garde son texte
          jusqu’à la décision du modérateur, puis il est effacé.
        </li>
        <li>
          Les décisions de modération et le journal d’administration sont conservés, sans votre adresse ni votre nom ni
          les notes écrites à votre sujet ; le journal d’administration, un an après chaque action.
        </li>
        <li data-kept="pro-verification">
          Compte professionnel : les décisions de vérification « Pro vérifié » (raison sociale et SIRET vérifiés,
          dates, motif d’un refus) sont conservées 6 mois après la suppression, puis effacées automatiquement. La loi
          nous demande de pouvoir identifier un professionnel qui a vendu sur AutoX (règlement sur les services
          numériques, article 30).
        </li>
        <li>Un dernier e-mail confirme la suppression ; il est effacé 90 jours après l’envoi, comme les autres.</li>
      </ul>

      <h2>Réclamation</h2>
      <p>
        Si vous estimez que vos droits ne sont pas respectés, vous pouvez saisir la Commission nationale de
        l’informatique et des libertés (CNIL) :
        <a href="https://www.cnil.fr/fr/plaintes" rel="noopener">cnil.fr/fr/plaintes</a>, ou 3 place de Fontenoy,
        TSA 80715, 75334 Paris Cedex 07.
      </p>

      <h2>Votre navigateur</h2>
      <p>
        Ce que le site garde dans votre navigateur, et pourquoi : voir la page <a routerLink="/cookies">cookies</a>.
      </p>
    </app-info-page>
  `,
})
export class PrivacyPage {}
