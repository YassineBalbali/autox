# Final QA, 24 December 2026

A manual test of everything built since mobile v1.2.0, on the **local stack**, web and app, before
go-live on the 25th ([go-live-2026-12.md](go-live-2026-12.md)). Nothing here touches production.
Tick each box when the result matches; write down anything that does not, with the step number.

About three hours. Parts A and B set up; the rest can be done in any order.

---

## A. Set up (once, about 30 minutes)

- [ ] **A1. Stack.** From a clean `main`: `docker compose up -d`, then the API with every switch on.
  In `.env`, add (or check):

  ```
  AUTOX_MARKET_TRENDS_ENABLED=true
  AUTOX_FAVOURITES_SYNC_ENABLED=true
  AUTOX_RECOMMENDATIONS_ENABLED=true
  AUTOX_PUSH_ENABLED=true
  AUTOX_PUSH_FCM_PROJECT_ID=<the autox-dev project id>
  AUTOX_PUSH_FCM_CREDENTIALS=<the autox-dev key, base64>
  ```

  Then `cd backend && mvn spring-boot:run`.
  **Expect:** `Started AutoxApplication`; no « Push is on but … not set » warning (the dev key is read).
- [ ] **A2. Demo data.** If the database is new: start once with `SPRING_PROFILES_ACTIVE=demo`
  (docs/development.md, « Demo data »). **Expect:** the « Seeded … » line, then « Demo market sample:
  … 150 … » and « Demo dealers: … shown as « Pro vérifié » » (or their « complete, nothing … » forms).
- [ ] **A3. Site.** `cd frontend && npm start`. Open <http://localhost:4200> at 1440 px wide, and
  later at 360 px (browser dev tools, device toolbar).
- [ ] **A4. App.** Emulator `Pixel_9`, then from `mobile/`:
  `adb reverse tcp:9000 tcp:9000` (photos) and
  `flutter run -d emulator-5554 --dart-define-from-file=firebase.dev.json` (push, dev project).
  Put two photos in the emulator's gallery: drag two JPEGs onto the emulator window.
- [ ] **A5. Mail.** Without Brevo locally, e-mails are written to the API log (« No email provider
  is configured »). Links in e-mails (verification, report confirmation, unsubscribe) are copied
  from there.

## B. Test accounts (invented, on `@exemple.fr`)

Register each on the site (« Créer un compte »), with a password of your own. Mark the e-mail as
verified from the link in the API log, or with SQL as shown.

| Account | Role | Used for |
|---|---|---|
| `essai.admin@exemple.fr` | Administrator (SQL below) | Admin queue, « Pro vérifié », decisions, Transparence CSV |
| `essai.vendeur@exemple.fr` | Particulier | Vendre (web and app), receiving decisions, appeals |
| `essai.acheteur@exemple.fr` | Particulier | Favourites, price drops, « Pour vous », messages, push |
| `essai.pro@exemple.fr` | Professionnel (SIRET of your choice, well-formed) | « Pro vérifié » request |
| `essai.signaleur@exemple.fr` | Particulier | Reports signed in, trusted flagger |
| Signed out | — | Reports signed out, Tendances, Transparence |

```bash
docker exec -i autox-postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"' <<'SQL'
UPDATE app_user SET role = 'ADMIN' WHERE email = 'essai.admin@exemple.fr';
UPDATE app_user SET email_verification_required = false WHERE email LIKE 'essai.%@exemple.fr';
SQL
```

- [ ] **B1.** All five accounts sign in on the site; `essai.admin` sees « Administration » in the
  account menu after signing in again.
- [ ] **B2.** `essai.acheteur` and `essai.vendeur` sign in in the app (Compte tab).

---

## C. Tendances du marché

- [ ] **C1. Web, signed out:** home page → the « Tendances du marché » card → `/tendances`.
  **Expect:** a make and model picker; choose Peugeot 208: median price per year, price spread, supply
  online, with counts written « 71 annonces · 40 % ».
- [ ] **C2.** A model with too few listings. **Expect:** a sentence saying there is not enough data,
  no chart.
- [ ] **C3.** A listing page of a Peugeot 208 → its link to the model's trends. **Expect:** `/tendances`
  opens on that model.
- [ ] **C4. 360 px:** `/tendances`. **Expect:** no horizontal scrolling; the table fits.
- [ ] **C5. App:** Rechercher → « Tendances du marché » → Peugeot 208. **Expect:** the same figures as
  the web; the share bars are filled.
- [ ] **C6. Switch off** (`AUTOX_MARKET_TRENDS_ENABLED` removed, API restarted): **expect** no card on
  the web home or in the app, and `/tendances` says the page is unavailable. Put it back.

## D. The refreshed pages (web, 1440 and 360)

For each page: the layout is complete, nothing overlaps, no horizontal scroll at 360, the header and
footer are there.

- [ ] **D1.** Home `/`: hero, search, shortcuts, assistant card, Tendances card, dealers card.
- [ ] **D2.** Results `/recherche?marque=peugeot`: filters, sort, cards with « Pro vérifié » where it
  applies, pagination.
- [ ] **D3.** A listing `/annonces/…`: photos, price and market verdict, Crit'Air, financing
  simulator, seller card, « Annonces similaires », « Signaler cette annonce ».
- [ ] **D4.** Dealers `/professionnels` and one dealer page: address, « Itinéraire », opening hours.
- [ ] **D5.** Help and legal pages: `/aide`, `/comment-ca-marche`, `/confidentialite`, `/cookies`,
  `/conditions-generales`.
- [ ] **D6.** At 360: the burger opens the drawer with every entry, including « Vus récemment ».

## E. Favourites on the account, and price drops

- [ ] **E1. Web, signed out:** add two listings to favourites (heart). Sign in as `essai.acheteur`.
  **Expect:** `/favoris` says « Vos favoris sont enregistrés sur votre compte » and keeps both.
- [ ] **E2. App, same account:** Favoris tab. **Expect:** the same two listings.
- [ ] **E3.** Remove one in the app; reload `/favoris` on the web. **Expect:** gone there too.
- [ ] **E4. Price drop:** as the seller of a favourite (or by SQL on a demo listing), lower its price
  by at least 2 % and 100 €. **Expect:** on `/favoris` and in the app, « Prix en baisse » with the
  price when it was saved.
- [ ] **E5. E-mail switch:** on `/favoris`, tick « M'envoyer un e-mail quand le prix d'un favori
  baisse ». Trigger the job (restart the API with `AUTOX_SCHEDULE_PRICE_DROPS` set to a minute
  from now, e.g. `0 * * * * *`). **Expect:** one PRICE_DROP_DIGEST e-mail in the log, with an
  unsubscribe link; opening it (`/favoris/desabonnement?…`) turns the switch off.
- [ ] **E6. Push:** see section N.
- [ ] **E7. Two accounts on one device** (app, then web): signed in as `essai.acheteur` with
  favourites, sign out. **Expect:** Favoris is empty. Add one listing signed out, then sign in as
  `essai.vendeur`. **Expect:** `essai.vendeur` gets that one listing and none of `essai.acheteur`'s
  (in the API log, the merge carries one item). Signing back in as `essai.acheteur` shows its list.

## F. The comparator

- [ ] **F1. Web:** « Comparer » on three result cards. **Expect:** the bar at the bottom counts 3;
  « Comparer » opens `/comparer` with three columns, differences readable.
- [ ] **F2.** Try a fifth. **Expect:** refused politely at four.
- [ ] **F3. 360:** `/comparer`. **Expect:** two columns, swiped sideways.
- [ ] **F4. App:** « Comparer » on two cards → the bar above the tabs → the comparison screen.

## G. Vendre, end to end with photos

### G-web (`essai.vendeur`, 1440 then once at 360)

- [ ] **G1.** « Vendre » → step 1: Renault Clio, version, 2022, 31 200 km, Essence, Manuelle, 90 ch.
  **Expect:** the live preview card fills in as you type; « Suivant » with a field missing says what
  is missing, in French.
- [ ] **G2.** Step 2 (Détails): no damage. Step 3 (Prix): 14 200 €, 69003 Lyon.
  **Expect:** after step 3, a draft exists (`/mes-annonces` shows it as « Brouillon »).
- [ ] **G3.** Step 4: upload two photos. **Expect:** both appear, the first is the preview's photo.
- [ ] **G4.** Steps 5 and 6, then « Publier ». **Expect:** « en ligne » (or « En cours de
  vérification » if held, see K); the listing page opens with both photos.
- [ ] **G5.** Edit it from `/mes-annonces` (price), pause it, put it back online. **Expect:** each
  state shows in the list.

### G-app (`essai.vendeur` on the emulator)

The app flow was run end to end on the emulator against the local API on 20 December; three defects
found then are fixed (the preview without the first photo, unformatted amounts on the summary, and
« Voir l'annonce » leaving the app on « Retour »). Check them again here.

- [ ] **G6.** Compte → « Vendre un véhicule » (or the Rechercher tab's « Vendre votre voiture »
  card). Step 1 as G1. **Expect:** « Étape 1 sur 6 », the tip card, the live preview.
- [ ] **G7.** Leave at step 2 with « Retour » (top left); sign out; sign in as `essai.acheteur`;
  open Vendre. **Expect:** an empty form (the draft is the other account's). Sign back in as
  `essai.vendeur`: **expect** the draft back at step 2.
- [ ] **G8.** Step 3: 14 200 €, 69003 Lyon, « Continuer ». **Expect:** step 4; the API log shows
  « created as DRAFT ».
- [ ] **G9.** Step 4: « Ajouter des photos » → the Android picker → two photos → « Add ».
  **Expect:** two thumbnails, « 2 photos · la première est celle des résultats. », and the preview
  card shows the first photo.
- [ ] **G10.** Remove one photo (×), add it again. **Expect:** the count follows.
- [ ] **G11.** Step 5 (title prefilled, a description), step 6. **Expect:** the summary reads
  « 31 200 km » and « 14 200 €, à débattre » (with spaces), « Photos 2 ».
- [ ] **G12.** « Publier l'annonce ». **Expect:** « Votre annonce est en ligne » (or the held text);
  « Voir l'annonce » opens it with two photos; « Retour » comes back to the app, not the home screen.
- [ ] **G13.** Compte → « Mes annonces ». **Expect:** the listing, « En ligne », opens on tap; the
  sentence about editing on the site.

## H. « Pro vérifié » and the admin queue

- [ ] **H1.** As `essai.pro`: `/mon-compte/entreprise`, fill the company (name, SIRET, address),
  send for verification. **Expect:** « en attente de vérification ».
- [ ] **H2.** As `essai.admin`: Administration → « Professionnels ». **Expect:** `essai.pro` in the
  list; approve it with a reason.
- [ ] **H3.** **Expect:** « Pro vérifié par AutoX » on its dealer page, its listings' cards and the
  directory, on the web and in the app; `essai.pro` gets the PRO_APPROVED e-mail (log).
- [ ] **H4.** Refuse another request (register a second pro). **Expect:** PRO_REJECTED e-mail with
  the reason; no badge.

## I. Reports, statements of reasons, appeals

- [ ] **I1. Signed in, web:** as `essai.signaleur`, on another seller's listing → « Signaler cette
  annonce » → a reason, details, the good-faith box. **Expect:** a confirmation; REPORT_RECEIVED in
  the log.
- [ ] **I2. Signed out, web:** same on another listing, with a name and e-mail. **Expect:** « check
  your mailbox »; NOTICE_CONFIRMATION in the log; opening its link (`/signalement/confirmer?…`)
  confirms the report. An unconfirmed report never reaches the queue.
- [ ] **I3. Signed in, app:** as `essai.acheteur`, a listing → « Signaler cette annonce ».
  **Expect:** sent, confirmation shown.
- [ ] **I4. Signed out, app:** sign out; a listing → « Signaler cette annonce ». **Expect:** the
  sheet asks for name and e-mail (« Vous avez un compte ? Se connecter » at the top); after sending,
  « Vérifiez votre boîte mail … valable 24 heures. »; confirm from the log's link.
- [ ] **I5. Decision:** as `essai.admin`, Modération → the report on `essai.vendeur`'s listing →
  remove the listing with a reason. **Expect:** the reporter gets REPORT_OUTCOME; `essai.vendeur`
  gets STATEMENT_OF_REASONS.
- [ ] **I6. Statement:** as `essai.vendeur`, `/mon-compte/decisions` (web) and Compte → « Décisions
  de modération » (app). **Expect:** the decision with its grounds, facts and « Contester ».
- [ ] **I7. Appeal:** « Contester » with a reason. **Expect:** it appears under Administration →
  « Contestations »; deciding it sends APPEAL_DECIDED; with one administrator, the decision is
  marked as taken by the same moderator (expected for the demo; launch-checklist item 1).

## J. The moderation queue: flags and holds

- [ ] **J1. Flag:** as `essai.vendeur`, publish a listing at about half its market price.
  **Expect:** online, and in the queue with priority and its reason (« Prix à … % de la médiane … »).
- [ ] **J2. Hold:** publish a listing that re-uses a photo of another seller's listing (save one
  from a listing page) and is priced under 60 % of the market. **Expect:** not online; the seller
  sees « En cours de vérification »; the queue shows it held, with its age and both reasons.
- [ ] **J3.** Approve it. **Expect:** online; not flagged again for the same signals.
- [ ] **J4.** Hold another and refuse it with a reason. **Expect:** a statement of reasons to the
  seller, « Contester » available.
- [ ] **J5.** The queue's filters (« Tous les motifs », sources) and « Suivants → » behave; keyboard
  « suivant, précédent » works.

## K. Repeat-offender and reporter-misuse suggestions

- [ ] **K1.** As `essai.admin`, refuse or remove two listings of `essai.vendeur` for fraud (or three
  for any reason). **Expect:** the queue's « comptes » source suggests a warning for the account;
  « Ne rien faire » and applying both work; applying sends a statement with « Contester ».
- [ ] **K2.** One more refusal. **Expect:** a 30-day suspension suggested.
- [ ] **K3. Trusted flagger:** on `essai.signaleur`'s account page, set « Signaleur de confiance »;
  file a report. **Expect:** first in the queue, with the badge.

## L. Transparence

- [ ] **L1. Signed out:** `/transparence`, 1440 and 360. **Expect:** the figures, labelled
  « Période de démonstration » (no `AUTOX_LAUNCH_DATE` locally).
- [ ] **L2.** As `essai.admin`, the dashboard: the transparency CSV downloads with the same
  figures; the « e-mails des dernières 24 heures » panel shows a count against 300.

## M. « Vus récemment » and « Pour vous »

- [ ] **M1. Web:** open three listings. **Expect:** the home page's « Vus récemment » row, most
  recent first; `/vus-recemment` lists them; « Effacer l'historique » empties it.
- [ ] **M2.** With favourites (E1), the home page's « Pour vous » row. **Expect:** cards, each with
  its reason (« Comme la … que vous avez aimée » or « Proche de la … consultée »); none of your own
  listings.
- [ ] **M3. App:** the Rechercher tab shows both rows; Compte → « Vus récemment ».
- [ ] **M4. Switch off** (`AUTOX_RECOMMENDATIONS_ENABLED` removed): **expect** no « Pour vous » row,
  « Vus récemment » still there. Put it back.

## N. Push notifications (dev Firebase project)

Needs A1's two FCM variables and A4's `firebase.dev.json`.

- [ ] **N0.** App as `essai.acheteur`, on a phone where AutoX's notifications are off (Android
  settings → Apps → AutoX → Notifications, off; or a fresh install on Android 13+). **Expect:**
  « Notifications » is the first group in Compte, under the profile, saying « Les notifications ne
  sont pas encore autorisées sur ce téléphone » with « Autoriser les notifications ».
- [ ] **N1.** Tap « Autoriser les notifications » (or turn « Nouveaux messages » on).
  **Expect:** Android asks for permission; allowed, the notice goes and the switch is on. Refused
  (twice on Android 13+): « Ouvrir les réglages » opens AutoX's notification settings, and turning
  them on there then returning to the app turns the switch on.
- [ ] **N2.** On the web as `essai.vendeur`, write to `essai.acheteur` about a listing; put the app in
  the background. **Expect:** a notification within a minute; tapping it opens the conversation.
- [ ] **N3.** Turn « Nouveaux messages » off; send another message. **Expect:** no notification.
- [ ] **N4.** « Baisses de prix » on; lower a favourite's price (E4) and trigger the job (E5).
  **Expect:** one notification; tapping it opens the listing.
- [ ] **N5.** Sign out in the app; send a message. **Expect:** no notification (the phone was removed
  from the account).
- [ ] **N6. Build without Firebase values:** `flutter run` without `--dart-define-from-file`.
  **Expect:** the app works; Compte shows no phone switches, only « Baisses de prix par e-mail ».

## O. Account extras in the app

- [ ] **O1.** Compte → « Appareils connectés ». **Expect:** this phone and the browser sessions, with
  their last use; « Déconnecter » on the browser one signs the web out at its next request.
- [ ] **O2.** Compte → « Mes annonces » with no listing (`essai.acheteur`). **Expect:** « Aucune
  annonce pour l'instant » and « Vendre un véhicule ».

---

## Sign-off

| Section | Passed | Notes |
|---|---|---|
| C Tendances | | |
| D Pages | | |
| E Favourites | | |
| F Comparator | | |
| G Vendre web / app | | |
| H Pro vérifié | | |
| I Reports and appeals | | |
| J Flags and holds | | |
| K Suggestions | | |
| L Transparence | | |
| M Vus récemment / Pour vous | | |
| N Push | | |
| O App extras | | |

Anything that fails blocks the go-live step that turns its feature on (each feature has its own
switch), not the whole go-live.
