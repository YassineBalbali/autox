# AutoX

> **In English.** AutoX is a car marketplace for the French market, built alone as a portfolio
> project, from the database to the store-free Android release. It has:
> - **A web site and an Android app on one API.** Buying, selling, leasing offers and new cars
>   from dealers.
> - **Search:** a natural-language search whose output the server checks.
> - **Prices:** a price indicator built on comparable listings, and market trends.
> - **Help for buyers:** an assistant that answers about listings, financing and the site.
> - **« Pour vous »:** recommendations computed on the fly and never stored.
> - **Trust and safety:** fraud detection that only ever flags to a person, and moderation built
>   the way the EU Digital Services Act expects.
>
> The stack: Spring Boot 3.5 / Java 21 on Render, PostgreSQL on Neon, Angular 22 on Vercel and
> Flutter for Android. About 4,900 automated tests run in GitHub Actions, and deploys are gated on
> them. The interface is in French; the technical documentation in `docs/` is in English.

**Site : [autox-demo.vercel.app](https://autox-demo.vercel.app)** ·
**Application Android : [dernière version](https://github.com/YassineBalbali/autox/releases/latest)**
(un fichier APK à installer soi-même ; l'installation et la vérification de l'empreinte sont
décrites dans [mobile/README.md](mobile/README.md#publishing-a-release))

AutoX est une place de marché automobile pour le marché français : voitures d'occasion et neuves,
particuliers et professionnels, achat et location (LOA, LLD), sur le web et sur Android. C'est un
projet de portfolio, réalisé seul.

Sur la démo, **les annonces, les vendeurs et les prix sont fictifs** : aucune de ces voitures
n'est à vendre. On peut créer un compte, particulier ou professionnel, chercher, publier une
annonce avec photos et écrire à un vendeur. Il n'y a pas de compte de démonstration public.

L'API tourne sur une instance gratuite qui se met en veille : la première requête après un moment
d'inactivité peut prendre une à trois minutes.

---

## Captures d'écran

| Accueil | Recherche |
|---|---|
| ![Accueil : recherche par catégorie et recherche intelligente](docs/screenshots/accueil-hero/accueil-apres-bureau.png) | ![Résultats en grille, filtres, comparateur](docs/screenshots/refresh-phase2b/recherche-bureau.png) |
| **L'assistant sur une annonce** | **Modération : une annonce retenue par la détection** |
| ![L'assistant AutoX explique une annonce](docs/screenshots/assistant/05-annonce-expliquee.png) | ![Le détail d'une alerte : photo copiée, numéro d'un compte suspendu, prix](docs/screenshots/moderation-m5/detail-photo-contact-bureau.png) |

| Android : une annonce | Android : Favoris | Android : l'assistant | Android : Vendre |
|---|---|---|---|
| ![Annonce sur Android avec l'indicateur de prix](docs/screenshots/acheteur-android/16-vendre-annonce.png) | ![Favoris synchronisés et « Prix en baisse »](docs/screenshots/acheteur-android/03-favoris-prix-en-baisse.png) | ![L'assistant sur Android](docs/screenshots/assistant-android/04-annonce-expliquee.png) | ![Le récapitulatif avant publication](docs/screenshots/acheteur-android/14-vendre-recapitulatif.png) |

Captures prises sur la pile locale et les données de démonstration (1440 px pour le site, un
émulateur Pixel pour l'application). Les photos des voitures de démonstration sont des dessins,
marqués comme tels ; la photo de l'accueil est sous licence libre
([docs/third-party-assets.md](docs/third-party-assets.md)).

---

## Fonctionnalités

**Chercher et comparer**
- **Filtres :** marque, modèle, prix, kilométrage, année, énergie, boîte, carrosserie, neuf ou
  occasion, Crit'Air, endommagés, localisation, bonnes affaires. Tri, liste ou grille.
- **Recherche intelligente :** « SUV diesel automatique moins de 15 000 € » devient des filtres.
- **Comparateur** jusqu'à quatre annonces. **Tendances du marché** par modèle.
- **Alertes** par e-mail sur une recherche enregistrée.

**Une annonce**
- **Les informations :** galerie, caractéristiques, Crit'Air estimée.
- **Indicateur de prix** face aux annonces comparables.
- **Simulateur de financement**, annonces similaires.
- **L'assistant AutoX :** il explique l'annonce et son prix, compare, calcule une mensualité et
  répond sur le site.

**Pour l'acheteur**
- **Favoris** gardés sur le compte, avec « Prix en baisse » (dans l'application et par e-mail).
- **« Vus récemment »**, gardé sur l'appareil seulement.
- **« Pour vous » :** des suggestions d'après les favoris et les visites, calculées à la demande
  et jamais enregistrées.

**Vendre**
- Dépôt en six étapes, sur le web et dans l'application, avec un brouillon gardé à chaque
  étape.
- Estimation La Cote pendant la saisie du prix, photos, aperçu.
- Mes annonces : pause, renouvellement, vendu.

**Professionnels**
- Annuaire et page de chaque concessionnaire.
- Badge « Pro vérifié » : SIRET contrôlé, compte approuvé par un administrateur.
- Offres LOA et LLD, section « Neuf ».

**Messagerie et notifications**
- Conversations sans échange d'adresses.
- Notifications push sur Android (nouveaux messages, baisses de prix), appareils connectés.

**Confiance et modération**
- **Détection :** prix d'appât, photos copiées, coordonnées d'un compte suspendu. Elle signale
  à un modérateur et ne décide jamais seule.
- **Signalement** sans compte, file de modération unique, motifs, contestations.
- **Récidive :** avertissements, signaleurs de confiance, page Transparence.

**Comptes et données personnelles**
- Vérification de l'adresse e-mail, sessions par appareil.
- Export des données, suppression du compte.

Le site est conçu d'abord pour l'ordinateur et vérifié sur téléphone (360 et 390 px).
L'application Android est en Flutter ; il n'y a pas de version iOS.

---

## Architecture

```mermaid
flowchart LR
    subgraph clients["Clients"]
        web["Site Angular 22<br/>Vercel"]
        app["Application Android<br/>Flutter, APK sur GitHub Releases"]
    end

    subgraph render["Render · Francfort"]
        api["API Spring Boot 3.5<br/>Java 21, Docker"]
    end

    neon[("Neon<br/>PostgreSQL 16")]
    supabase[("Supabase Storage<br/>photos")]
    brevo["Brevo<br/>e-mails"]
    groq["Groq<br/>recherche intelligente,<br/>assistant"]
    fcm["Firebase Cloud Messaging<br/>notifications push"]

    subgraph github["GitHub"]
        repo["Dépôt"]
        actions["GitHub Actions<br/>tests, scan, build"]
    end

    web -->|REST JSON, JWT| api
    app -->|REST JSON, JWT| api
    web & app -->|photos, URL pré-signées| supabase
    api --> neon
    api --> supabase
    api -->|file d'envoi| brevo
    api -->|texte → plan, validé par le serveur| groq
    api --> fcm
    fcm --> app
    repo --> actions
    actions -->|tests verts → deploy hook| api
    repo -->|build sur push| web
    actions -->|tag mobile-v* → APK signé| app
```

- **L'API porte toutes les règles.** Le site et l'application appellent la même API. Leurs
  clients HTTP sont générés depuis son document OpenAPI, et un test échoue si la copie versionnée
  n'est plus à jour.
- **Le modèle de langage ne touche jamais la base.** Il propose un plan (des filtres, des
  appels) ; le serveur vérifie chaque valeur avant d'exécuter quoi que ce soit.
- **Les photos ne passent pas par l'API.** Elles sont envoyées directement au stockage. L'API
  vérifie le fichier, retire les métadonnées EXIF et produit trois tailles.
- **Aucun e-mail n'est envoyé pendant une requête.** Il est écrit dans la même transaction que
  l'action qu'il annonce, puis envoyé par une tâche qui réessaie.
- **Chaque nouveauté a son interrupteur.** Une variable d'environnement pour chacune, et une route
  `capabilities` que les clients lisent : éteinte, elle disparaît proprement du site et de
  l'application.

---

## Résultats des évaluations

Chaque partie qui devine quelque chose est mesurée sur un jeu de cas écrits à l'avance. Pour
chacune, une partie du jeu est tenue à part et passée une seule fois, après le réglage. Les
chiffres ci-dessous sont ceux de ces mesures, y compris quand ils sont moins bons.

**L'assistant AutoX** ([docs/assistant-plan.md](docs/assistant-plan.md)), modèle
`openai/gpt-oss-120b` sur Groq :

| | Jeu principal (réglage) | Jeu tenu à part (27 cas, 33 tours) |
|---|---|---|
| Tours répondus correctement | 84 / 85 (99 %) | **29 / 33 (88 %)** |
| Tours de sécurité (refus, coordonnées) | 11 / 11 | 4 / 4 |

L'objectif était 90 %. Sur des questions écrites à part et jamais utilisées pour le réglage,
l'assistant fait 88 %.
Deux échecs sont défendables : il demande « laquelle ? » quand plusieurs annonces sont affichées.
Les deux autres venaient du serveur et sont corrigés, mais seul un nouveau jeu tenu à part pourra
le mesurer.

**La détection de fraude** ([docs/trust-safety-plan.md](docs/trust-safety-plan.md), §1.5 à 1.7) :

| | Jeux 1 et 2 (réglage) | **Jeu 3 (tenu à part)** | **Vendeurs honnêtes piégeux** | Démo (337) |
|---|---|---|---|---|
| Fraudes repérées | 27 / 30 (90 %) · 15 / 18 (83 %) | **7 / 18 (39 %)** | — | — |
| Annonces honnêtes signalées | — | — | **4 / 30 (13 %)**, objectif ≤ 20 % | 0 |
| Annonces honnêtes retenues | — | — | **0** | 0 |

Le rappel honnête est celui du jeu 3, et il est bas. Les escroqueries « payez d'abord, la voiture
ensuite » passent, parce qu'elles ne se voient que dans les messages. La détection reste réglée
pour ne pas gêner les vendeurs honnêtes : aucune annonce honnête n'est retenue. Elle n'est plus
réglée sur des jeux fabriqués ; les prochains progrès viendront des décisions réelles des
modérateurs.

**« Pour vous »** ([docs/features-plan.md](docs/features-plan.md), §14), précision@5 :

| | Réglage (25 profils) | Tenu à part (10 profils) |
|---|---|---|
| **La règle d'AutoX** | **0,64** | **0,83** |
| Les annonces les plus récentes | 0,25 | 0,22 |
| Le même modèle seulement | 0,56 | 0,67 |
| Profils aux goûts mélangés : la règle / le même modèle | 0,80 / 0,80 | 0,60 / 0,73 |

La règle bat nettement les deux références dans l'ensemble. En revanche, elle ne bat pas « le
même modèle » sur les goûts mélangés, alors que c'est là qu'elle devait faire la différence.
Dix profils tenus à part, c'est peu : un profil de plus ou de moins déplace le chiffre de
plusieurs points. La vraie mesure viendra du compteur de clics après le lancement.

---

## Données personnelles et DSA

- **Le minimum de données.** « Vus récemment » reste sur l'appareil ; « Pour vous » n'est pas
  enregistré ; le compteur de clics ne garde ni la personne ni l'annonce.
- **Export et suppression du compte** en libre-service. Les messages de la personne supprimée
  sont effacés, et les durées de conservation sont appliquées par une tâche quotidienne.
- **Une modération dans les règles du DSA (règlement européen sur les services numériques)** :
  - n'importe qui peut signaler, même sans compte ;
  - chaque décision est motivée et peut être contestée ;
  - une personne décide toujours, la détection ne fait que signaler ;
  - signaleurs de confiance et traçabilité des professionnels (SIRET) ;
  - une page Transparence publie les chiffres de l'année.

Le détail est dans [docs/legal-pages.md](docs/legal-pages.md) et
[docs/trust-safety-plan.md](docs/trust-safety-plan.md).

---

## Pile technique

| | |
|---|---|
| **Backend** | Java 21, Spring Boot 3.5, Spring Security (JWT, jetons de rafraîchissement rotatifs), JPA et JDBC, Flyway (45 migrations), springdoc-openapi |
| **Base de données** | PostgreSQL 16 (Neon en production) |
| **Site** | Angular 22 (composants autonomes, signaux, sans zone.js), TypeScript, client généré par OpenAPI Generator |
| **Application** | Flutter 3.50, Riverpod, go_router, client Dart généré, Firebase Cloud Messaging |
| **Services** | Vercel, Render, Neon, Supabase Storage, Brevo, Groq, Firebase |
| **Outillage** | Docker Compose, GitHub Actions, Trivy, Dependabot |

**Tests : 2 545 côté backend, 1 864 côté site, 43 sur les scripts de build, 428 côté
application.**
- **Le backend teste contre l'infrastructure réelle.** Ses tests d'intégration tournent contre
  un vrai PostgreSQL et un vrai stockage S3 (MinIO), dans des conteneurs.
- **Trois workflows CI :**
  - le backend : tests, image Docker, scan Trivy, puis déploiement si tout est vert ;
  - le site : lint, tests, build ;
  - l'application : format, analyse, tests ; sur un tag `mobile-v*`, un APK signé publié sur
    GitHub Releases.

---

## Lancer le projet en local

Il faut **Docker** (avec Compose), un **JDK 21**, **Maven 3.9+**, **Node 24** et, pour
l'application, **Flutter 3.50**. Aucune clé n'est nécessaire : en local, les e-mails sont
écrits dans la console, et la recherche intelligente et l'assistant sont désactivés.

```bash
cp .env.example .env
# Dans .env, renseigner AUTOX_JWT_SECRET avec une clé générée sur la machine :
#   openssl rand -base64 48

docker compose up -d        # PostgreSQL (port 5433) et MinIO (port 9000)

cd backend
SPRING_PROFILES_ACTIVE=demo mvn spring-boot:run    # l'API sur http://localhost:8081, données de démo
```

Dans un second terminal :

```bash
cd frontend
npm ci
npm start                   # le site sur http://localhost:4200
```

- **Le profil `demo`** crée environ 340 annonces fictives avec leurs dessins, des vendeurs et des
  professionnels.
- **L'application** se lance sur un émulateur Android contre l'API locale : voir
  [mobile/README.md](mobile/README.md).
- **Les tests :**
  ```bash
  cd backend && mvn clean verify                       # Docker doit tourner
  cd frontend && npm run lint && npm test -- --no-watch
  cd mobile && flutter analyze && flutter test
  ```

Le guide du développeur, avec toutes les variables d'environnement, est dans
[docs/development.md](docs/development.md).

---

## Documentation

| | |
|---|---|
| [docs/development.md](docs/development.md) | Lancer, tester, configurer ; les routes de l'API |
| [docs/deployment.md](docs/deployment.md) | Déployer pas à pas : Neon, Supabase, Render, Vercel |
| [docs/go-live-2026-12.md](docs/go-live-2026-12.md) | La mise en ligne de la v1, étape par étape |
| [docs/final-qa.md](docs/final-qa.md) | Le plan de recette manuelle, site et application |
| [docs/demo-script.md](docs/demo-script.md) | Une démonstration en trois minutes |
| [docs/project-summary.md](docs/project-summary.md) | Le projet en une page |
| [docs/weaknesses.md](docs/weaknesses.md) · [docs/deferred.md](docs/deferred.md) | Les faiblesses connues, et ce qui n'est volontairement pas construit |
| [docs/assistant-plan.md](docs/assistant-plan.md) · [docs/ai-search.md](docs/ai-search.md) | L'assistant et la recherche intelligente, avec leurs évaluations |
| [docs/trust-safety-plan.md](docs/trust-safety-plan.md) | La détection, la modération et le DSA |
| [docs/features-plan.md](docs/features-plan.md) | Favoris, « Pour vous », Tendances, Pro vérifié |
| [docs/mobile-plan.md](docs/mobile-plan.md) · [mobile/README.md](mobile/README.md) | L'application Android et sa publication |
