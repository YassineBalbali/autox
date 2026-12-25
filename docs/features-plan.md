# Four features: design proposal

**Status: proposal, 4 December 2026. Nothing here is built, and nothing is migrated.** Every
decision the owner needs to make is marked **D1** to **D13** and listed again in section 10, with
what was decided.

The four features:

1. **Tendances du marché** (web and app): median asking price by model and year, the spread of
   prices, listings by fuel and body type, and time to sell if the data allows it.
2. **Push notifications for new messages** in the Android app.
3. **Price-drop alerts on favourites**: a push in the app, and optionally an e-mail.
4. **« Pour vous »**: recommendations from the user's favourites and recently viewed listings.

## 0. The recommendations in one table

| Question | Recommendation | Section |
|---|---|---|
| Favourites: device or account? | **On the account for signed-in users**, merged from the device at sign-in. Signed-out users keep device-only favourites, with an in-app « prix en baisse » badge but no alert | 2.1 |
| Push: Firebase or not? | **Firebase Cloud Messaging**, used for delivery only (no Analytics, no auto-init before sign-in) | 2.2 |
| Recommendations: what is stored? | **Nothing on the server.** The client sends its favourite and viewed ids; the server scores and forgets | 6 |
| Small demo dataset | No point under **5 listings**, no histogram under **20**, no shares under **30**; a demo banner whenever demo listings are counted | 3.4 |
| Order | Trends → push and message notifications → favourites sync and price drops → recommendations, each behind its own switch | 9 |

Total: **about 27 working days**, plus time to sell later if real sales accumulate.

---

## 1. What exists today, that this builds on

- **Listings** (`V4`):
  - `published_at`, `sold_at` and `deleted_at`, and a status (`ACTIVE`, `PAUSED`, `SOLD`,
    `EXPIRED`, `REMOVED`…).
  - No other status change has a date: a pause or an expiry leaves no trace of when.
- **Price history** (`V11`, `listing_price_history`): one row per public asking price, `INITIAL`
  then `SELLER_EDIT`, append-only. A price drop can be detected exactly from it.
- **The price indicator and La Cote** (`MarketPrice`, `LaCote`):
  - They already define "comparable": catalogue model, power, used, not damaged, a sale, the same
    currency.
  - They already require at least 5 comparables before saying anything.
  - Trends should use the same definitions, so the site never contradicts itself.
- **Similar listings** (`SimilarListings`): a tested SQL rule with tiers. It never shows the
  listing itself, anything not live, or one seller's copies of the same car twice.
  « Pour vous » reuses its exclusions.
- **Favourites live on the device only:**
  - web: `localStorage`, key `autox.favourites`;
  - app: `SharedPreferences`, same key;
  - at most 200 per device.

  Each entry keeps the listing as it was when saved, **including its price**. So a « prix en
  baisse depuis que vous l'avez ajoutée » badge needs no server change at all. The cookies page
  says « Les favoris ne sont gardés que dans ce navigateur ».
- **There is no "recently viewed" list anywhere.** Only the last three searches are kept, on
  each device.
- **Mail goes through the outbox** (`outbox_email`, V22):
  - It is written in the same transaction as the change it reports.
  - `OutboxPoller` sends it every 30 seconds, with retries.
  - New-message e-mails are limited to one per conversation per person per 15 minutes.
  - Saved-search alerts go in one digest a day at 7:00 Paris time (`AlertDigestJob`), with
    signed unsubscribe links.
- **Demo data is always told apart from real activity:**
  - The demo seed's accounts are in `demo_seed_ledger`.
  - The admin dashboard has a "Démo incluse" switch.
  - The seed has about 160 listings: about ten each on ten volume models, one to four on the
    rest. **It has no sold listings.**
- **Switches:** the assistant shows the pattern to copy. An environment variable that is off by
  default; endpoints that answer 404 while off; and a public `GET …/capabilities` that the
  clients read to hide their entries.
- **The free tier sets the limits:**
  - **Neon:** 100 CU-hours a month. The compute is 0.25 CU and sleeps after five idle minutes,
    so every request that wakes it costs about five minutes of compute.
  - **Render:** 512 MB, a tenth of a CPU, kept awake by a liveness ping that does not touch the
    database.
  - **Brevo:** 300 e-mails a day on the free plan.
  - **Groq** is not involved in any of the four features.
- **The Android app is a signed APK on GitHub Releases**, not on the Play Store. Push still
  works on any device with Google Play services, whatever the install source.

---

## 2. The two infrastructure questions

### 2.1 Favourites: sync to the account, or keep them on the device?

| | **A. Sync to the account (signed-in users)** | **B. Device only** |
|---|---|---|
| How price drops are found | On the server, at the moment a seller lowers a price, in the same transaction. Exact, immediate, one row per favouriter | A background task on each phone, every 6 to 12 h, sends the ids and compares with the saved price |
| Push | Through the push infrastructure of 2.2, shared with messages | A local notification from the phone's task |
| E-mail | Possible: the server knows who and what | Impossible: the server never knows |
| Web | The same favourites on every browser and in the app | Each browser and phone separate, as today; the web can only show a badge on visit (no background) |
| Recommendations | Could use them server-side, though section 6 keeps the stateless design anyway | Client sends the ids: the stateless design works the same |
| Reliability | Does not depend on the phone | Android's Doze, battery savers and some manufacturers' task killers delay or drop periodic work. A 15-minute minimum interval, often hours in practice |
| Cost on the free tier | No polling. Detection rides on the seller's edit; the e-mail rides on the existing 7:00 job | Every phone's check is a request that can wake Neon. A few dozen phones out of step keep it awake most of the day: at 0.25 CU, a compute awake all month is about 180 CU-hours, against 100 free |
| Privacy | New personal data on the server: which cars a person follows. Policy text, export, deletion, retention | Nothing new on the server. The ids pass through the API on each check and are not stored |
| Work | A table, four endpoints, a merge at sign-in, both clients changed | A background-task plugin, a notification plugin, the checks; no server work |

**Recommendation: A for signed-in users, B's in-app badge for everyone.**

- Option B's alert fails on both of its jobs: it cannot send an e-mail, and it is unreliable
  exactly where alerts matter (a phone left alone).
- Its polling is also the one design here that can exhaust Neon's free hours.
- A favourite on an account is what users of comparable sites expect.
- Signed-out users lose nothing they have today. They also gain the badge, which compares the
  saved price with the current one when the Favoris page is open, on the web and in the app.

How A works for the user:

- **At sign-in,** the device's favourites are merged into the account's (union by listing, the
  earliest `savedAt` kept, 200 at most, the oldest dropped past it), and the device keeps a copy.
  Only favourites saved while signed out, or by this same account, are merged. Each favourite on
  the device records its owner (`owner`: the account's id, or null when saved signed out). An
  entry stored before owners existed is never merged.
- **Signed in,** the account is the source of truth. The client keeps a local cache, so the
  Favoris tab still shows offline.
- **At sign-out,** or when the session ends on its own, a device list that was the account's is
  cleared: the account keeps it, and the next person to sign in on that phone or browser must not
  receive it. *Changed after the final QA of December 2026: the device used to keep the copy, and
  the next account to sign in received it in its merge.* With the server keeping favourites on
  devices only, nothing is merged and nothing is cleared.

**D1:** sync automatically at sign-in, said in the privacy policy and in one line on the Favoris
page (recommended)? Or only after an explicit « Garder mes favoris sur mon compte » the first
time? Opt-in is gentler, but it is one more choice, and without it price drops do not work.

### 2.2 Push: Firebase Cloud Messaging, or no Firebase?

| | **FCM** | **No Firebase: background polling + local notifications** |
|---|---|---|
| Delay | Seconds | 15 minutes at best; hours under Doze or battery savers |
| Reliability | Google Play services holds one connection for every app, and Android exempts high-priority FCM messages from Doze | Periodic work is batched and deferred; several manufacturers kill it outright |
| Battery and data | Nothing per app | One wake-up and request per check |
| Server cost | One HTTPS call per notification, from a transaction that is happening anyway | Every phone polls: the Neon problem of 2.1, for messages as well as price drops |
| Privacy | Google (Firebase) becomes a processor: it sees a device token and the notification's payload. That is why the payload stays minimal: see 4.4 | Nothing new leaves for a third party |
| Devices without Google Play services | No push; they keep the unread badge, refreshed when the app opens | Works, with the delays above |
| Setup | Once: a Firebase project (free Spark plan), the Android app registered in it, a service account for the server, two Render variables, two CI variables. A token table and a push outbox on the server | A background-task plugin and a notification plugin; no server change |

**Recommendation: FCM.** Polling cannot meet "a new message" expectations: a reply that arrives
two hours late is not a notification. Its cost on Neon also grows with every installed phone,
while FCM's cost does not. The privacy cost is real but small, and it is contained in three ways:

- The payload carries no message text and no name, only what 4.4 says.
- `firebase_messaging` is used alone: no Analytics, no Crashlytics.
- Auto-initialisation is off, so no token exists before the user signs in and allows
  notifications.

**D2:** FCM (recommended), or no Firebase and accept the delays?

**D3:** two Firebase projects, one for development and one for production, as the Groq keys are
split, so a test never reaches a real user's phone (recommended)?

---

## 3. Tendances du marché

### 3.1 Data, and where it comes from

All of it comes from the `listing` table. Nothing new is stored.

| Figure | Population | Computed as |
|---|---|---|
| **Median asking price by registration year**, for one model (optionally one fuel) | Live listings: sale, used, not damaged, catalogue model, EUR. The price indicator's population, without its version and mileage-band narrowing | `percentile_cont(0.5)`, plus the 25th and 75th percentiles for a band, per year; with *n* per point |
| **Distribution of prices**, for one model | The same | Eight equal bins between the 5th and 95th percentiles, rounded to 500 €, with the two ends open |
| **Listings by fuel and by body type** | All live sale listings, or one make | Counts and shares; categories under 3 listings grouped as « Autres » |
| **Time to sell** | `SOLD` listings: `sold_at − published_at`, by model | Median days, with *n* |

**These are asking prices, not sale prices.** Every chart's source line says so: « D'après les
prix demandés de N annonces en ligne le 4 décembre 2026 ».

**Time to sell is not reliable today, and should not ship in M1:**

- `sold_at` is declared by the seller, who may mark a car sold late or never, and may sell it
  elsewhere and delete the listing instead.
- An expiry, a pause or a deletion is not a sale, and only a deletion has a date.
- The demo seed has no sold listings at all, so the figure would be empty on the demo, or
  invented.

**D4:** defer time to sell until there are at least 20 real (non-demo) sold listings in the last
12 months for a model, and show it then only for those models (recommended)? And should a small
`listing_status_change` log (status, date) be added now, so that later figures can tell an
expiry from a withdrawal? It is cheap, but it is a migration and new data, so it is the owner's
call.

**D5:** "by model and year" is read here as **by registration year**, a depreciation curve that
the live listings support. A curve **over calendar time** (how a model's asking price moved month
by month) would need the price history and months of real listings. On the demo, seeded in one
go, it would be a flat line. Confirm that registration year is meant.

### 3.2 API

All public, no authentication, read-only. They are rate-limited per address, as La Cote is, and
answer 404 while the switch is off.

| Endpoint | Answers |
|---|---|
| `GET /api/v1/market/overview?make=` | Total live listings, counts by fuel and by body type, the demo share, `generatedAt` |
| `GET /api/v1/market/models/{modelId}?fuel=` | The year points (median, p25, p75, *n*), the histogram (bins with counts), the model's *n*, the demo share, the minimum sizes applied |
| `GET /api/v1/market/models` | The models with enough listings to have a page, for the picker |

**Caching:**

- Each answer is computed at most once every 15 minutes per key, in memory, as the admin
  dashboard caches its figures.
- It is sent with `Cache-Control: public, max-age=900`.
- A visitor wakes Neon at most as a search does; nothing runs when nobody looks.
- At the demo's size, every query is a scan of a few hundred rows.

### 3.3 UI

**Web, `/tendances`:**

- **Where it is linked:** the footer, the home page, a « Tendances pour Peugeot 208 » link under
  the price indicator on a listing page, and La Cote's result.
- **The page:**
  - a make and model picker, then three charts;
  - **median by year**: line and points, with the p25–p75 band;
  - **distribution**: a histogram. Opened from a listing, it marks that listing's price, so a
    buyer sees where it sits;
  - **fuel and body type**: horizontal bars.
- **Charts are drawn by hand in SVG** (`shared/charts`: bars, histogram, line with band), in the
  site's colour tokens.
  - Three chart types do not justify a chart library's weight.
  - Every chart has a visually hidden data table for screen readers, and a « Voir les données »
    toggle that shows it.
  - At 375 px the charts stack and keep their axes legible.

**App:**

- **Where it is reached:** a « Tendances » card on the Rechercher home, and the same link under
  the price on a listing screen.
- **The screen:** one scrolling screen with the same three charts, checked at 360 dp with text at
  200 % like the other screens.

**D6:** charts in the app with `fl_chart` (MIT, maintained, about a day saved), or a small
`CustomPainter` set matching the web's three types (no dependency)? Recommended: `fl_chart`.

### 3.4 A small demo dataset: minimum sizes and saying so

**Minimum sample sizes:**

- **A year point:** at least **5** listings, the same threshold as the price indicator and La
  Cote, so the site has one rule for "enough". A year with fewer is drawn as a gap, not
  interpolated.
- **A model's page:** at least **10** live listings and at least 2 year points. Under that, the
  model is not in the picker. A link from a listing to a model without a page is not shown.
- **A histogram:** at least **20** listings. Under that, the chart is replaced by the sentence
  « Pas assez d'annonces pour une répartition des prix (N sur 20) ».
- **Shares by fuel and body type:** at least **30** listings in the population. Under that,
  counts are shown without percentages.
- **Time to sell:** see D4.

On the demo, that gives the ten volume models a page with two to four year points each, and
every other model nothing. That is the honest picture of 160 listings.

**Saying it is demo data:**

- Every answer carries the number of demo listings it counted (from `demo_seed_ledger`, as the
  admin dashboard does).
- When that number is not zero, the page shows a banner above the charts:

  > **Données de démonstration.** Ces chiffres sont calculés sur les annonces fictives du site
  > de démonstration : ils montrent le fonctionnement de la page, pas le marché réel.

- Each source line also says « dont N de démonstration ».
- **When real listings exist,** a « Sans la démo » switch, as on the admin dashboard, recomputes
  without them; the minimum sizes then apply to what is left.

**D7:** confirm these thresholds (5 / 10 / 20 / 30) and the banner's wording.

### 3.5 Privacy

Only aggregates of public listings; nothing about the visitor is stored.

- **Policy text:** none needed.
- **Thresholds:** the minimum sizes also keep a "median" from simply being one seller's price.
  It would be public anyway, but presenting it as a market figure would be misleading.
- **Export and deletion:** no impact.

### 3.6 Testing

- **Backend integration tests on PostgreSQL** (Testcontainers, as now):
  - known prices give exact medians and percentiles;
  - 4 listings give no point, 5 give one;
  - leasing, new, damaged and uncatalogued listings are excluded;
  - the demo count is right;
  - the endpoints answer 404 while the switch is off.
- **Web:** specs per chart (bars, bins, the gap, the data table), and the banner shown or not. A
  page spec checks the picker against `GET /market/models`.
- **App:** widget tests for the screen and the thresholds' sentences, plus the 360 dp / 200 %
  layout test.
- **Consistency check:** on the demo, a listing that the price indicator calls a good deal sits
  below its year's median, or a footnote explains why. Version and mileage can legitimately
  disagree with a model-level median; that sentence goes on the page.

### 3.7 Effort

| Part | Days |
|---|---|
| Backend: queries, three endpoints, cache, switch | 2 |
| Web: three SVG charts, page, links | 2.5 |
| App: screen, charts, links | 2 |
| Tests, docs | 0.5 |
| **Total** | **7** |

---

## 4. Push notifications for new messages

### 4.1 Data

**`push_device`:**

| Column | |
|---|---|
| `id` | |
| `user_id` | FK, cascade |
| `token` | Unique; the FCM registration token |
| `app_version` | |
| `created_at` | |
| `last_seen_at` | Set at most once a day when the signed-in app starts |

**`notification_setting`**, one row per user, created on first change. Defaults apply without a
row:

| Setting | Default |
|---|---|
| `messages_push` | on |
| `price_drop_push` | on |
| `price_drop_email` | off |

**`outbox_push`:** the mail outbox's shape, for a different sender.

| Column | |
|---|---|
| `id` | |
| `device_id` | |
| `kind` | `MESSAGE` or `PRICE_DROP` |
| `payload` | JSON, ids only |
| `collapse_key` | The conversation or the listing |
| `status`, `attempts`, `next_attempt_at`, `last_error` | As in the mail outbox |
| `created_at`, `sent_at` | |

It is written in the same transaction as the message, and sent by the existing `OutboxPoller`
tick. So there is no new schedule, and no new wake-up of Neon beyond the message itself.

### 4.2 API

| Endpoint | |
|---|---|
| `PUT /api/v1/me/devices` | `{ token, appVersion }`: register or refresh; idempotent on the token |
| `DELETE /api/v1/me/devices` | `{ token }`: on sign-out |
| `GET`, `PUT /api/v1/me/notifications` | The three settings |
| `GET /api/v1/push/capabilities` | Public: whether push is on |

**Sending:**

- **Transport:** the FCM HTTP v1 API (`POST …/v1/projects/{project}/messages:send`), with an
  OAuth token from the service account.
- **Library:** the token comes from Google's small auth library, not the Firebase Admin SDK.
  That SDK pulls in a large dependency tree for one call, and the container has 512 MB.
- **Failures:** `UNREGISTERED` or an invalid token deletes the device row; 429 and 5xx back off
  as the mail outbox does.

**Render variables:**

| Variable | |
|---|---|
| `AUTOX_PUSH_ENABLED` | The switch |
| `AUTOX_PUSH_FCM_PROJECT_ID` | |
| `AUTOX_PUSH_FCM_CREDENTIALS` | The service account's JSON, base64. **Secret** |

### 4.3 UI (app)

- **Asking permission:** Android 13+ needs the notification permission. It is asked in context:
  after the user sends their first message, or from Compte → Notifications. Never at launch.
  Refused, the app says once where to turn it on, then stays quiet.
- **Channels:** two Android notification channels, « Messages » and « Baisses de prix », so
  either can be turned off in the system settings.
- **Tapping** opens the conversation (`/messages/{id}`) through go_router, signing in first if
  the session has ended.
- **In the foreground,** no system notification: the unread badge and the open conversation
  refresh.
- **Grouping:** one notification per conversation (the conversation is the Android tag), so a
  burst of messages replaces rather than stacks.
- **Throttle:** at most one push per conversation per recipient per minute. E-mail keeps its own
  15-minute limit, unchanged.
- **Compte → Notifications:** the three switches.
- **The web** has no push in this proposal. **D8:** web push (FCM for the web, or standard Web
  Push) later, or not at all? Recommended: not now. The web already has the unread badge and the
  e-mail.

### 4.4 Privacy

**Content of a message notification:** title « Nouveau message », body « À propos de :
Peugeot 208 » (the listing's label, which is public). No message text, no name.

**D9:** add the sender's display name (« Nouveau message de Julien »)? It is more useful, but it
sends a personal name to Google with every message. Recommended: no.

**What is stored, and how long:**

| Data | Kept until |
|---|---|
| Device rows | Deleted on sign-out, when FCM reports the token dead, after **60 days** without the app opened signed in (the daily retention sweep), and on account deletion |
| Push outbox rows | Deleted 7 days after sending |

**Export:** the registered devices (app version, registration date, last seen), but not the
token, which is a credential for sending to that phone. The notification settings.

**Account deletion:** devices, settings and pending pushes are deleted with the account
(`AccountDeletionService`).

**Policy text to add**, to the privacy page's table of data, and to its list of providers
(Firebase / Google Ireland, processor, EU-US data transfers under the Data Privacy Framework):

> **Notifications de l'application** : un identifiant technique de votre téléphone fourni par
> Google (Firebase Cloud Messaging), la version de l'application et la date de dernière
> utilisation. Pour vous prévenir d'un nouveau message ou d'une baisse de prix. Conservé tant que
> vous êtes connecté dans l'application, et supprimé à la déconnexion ou après 60 jours sans
> ouverture. Les notifications ne contiennent ni le texte des messages ni le nom de
> l'expéditeur.

### 4.5 Limits and cost

- **FCM:** free, with no quota this site could reach. **The Firebase Spark plan:** free.
- **The server:** one HTTPS call per notification, from the outbox tick that already runs.
- **Neon:** no extra wake-ups.
- **Render:** a few MB for the auth library; no SDK.

### 4.6 Testing

- **Backend:** FCM is behind a sender interface, stubbed in tests (a local HTTP stub for the real
  client's own test).
  - A message writes one push row per recipient device, and none for the sender.
  - The per-minute throttle holds.
  - A dead token deletes the device.
  - Sign-out, account deletion and the 60-day sweep remove devices.
  - The export lists devices without tokens.
  - The switch off means no rows are written.
- **App:** a `PushService` interface with a fake.
  - The permission flow (granted, refused, asked once).
  - Registration after sign-in and on token refresh; removal at sign-out.
  - Tapping routes to the conversation.
  - Foreground handling.
- **Manual:** one real phone against the development Firebase project and the local API. Never
  against production.

### 4.7 Effort

| Part | Days |
|---|---|
| Backend: tables, endpoints, push outbox, FCM sender, sweep, deletion, export | 2.5 |
| App: Firebase setup, permission, registration, channels, routing, settings screen | 2.5 |
| Firebase projects, CI variables, privacy text, docs | 1 |
| **Total** | **6** |

**Owner, once:**

- Create the two Firebase projects.
- Add the Android app to each.
- Create a service account with the messaging role.
- Put its key in Render (production) and in the local `.env` (development).
- Add the app's Firebase values as CI variables. They are not secrets, but are kept out of the
  repository like `AUTOX_API_BASE_URL`.

---

## 5. Price-drop alerts on favourites

The design assumes D1 = A (favourites on the account).

### 5.1 Data

**`favourite`:**

| Column | |
|---|---|
| `user_id`, `listing_id` | Primary key; `user_id` FK cascade; `listing_id` FK cascade (a listing is hard-deleted 30 days after its soft deletion, and its favourites with it) |
| `saved_at` | |
| `saved_price_amount`, `saved_currency_code` | |
| `alerted_price_amount` | Nullable: the lowest price already alerted for this favourite |

At most 200 per account, under a lock on the account, as saved searches are limited.

**Detecting a drop:**

- **When:** in the seller's price edit, in the same transaction that writes the `SELLER_EDIT`
  history row.
- **What counts:** the new price is a drop for a favouriter when it is below
  `min(saved_price, alerted_price)` by **at least 2 % and at least 100 €**, in the same currency,
  on a live listing that is not the favouriter's own.
- **Then,** for each such favouriter:
  - a push row (collapse key = the listing), if `price_drop_push` is on and they have a device;
  - `alerted_price_amount` is set to the new price.
- **Cost:** none when nobody follows the listing.
- **Gaming:** a seller who raises the price and lowers it again triggers nothing, because only a
  new low counts. Small 1 € steps trigger nothing either, because of the threshold.

**D10:** the threshold: 2 % and 100 € (recommended), or another?

**E-mail (optional, `price_drop_email`, off by default, verified address only):**

- Price drops are added as a section of the **existing 7:00 digest**: « Baisses de prix sur vos
  favoris », the drops of the last 24 hours, at most ten.
- That keeps one e-mail a day at most per person, and costs no new schedule.
- The section's own signed link turns the e-mail off, with the same token scheme as the
  saved-search unsubscribe.
- **Brevo:** 300 e-mails a day free, shared with every other e-mail. A daily digest per person
  stays far under that at this scale. The digest job stops at a configurable daily cap and logs
  it.

**D11:** offer the e-mail at all? If so, as a digest section (recommended), or as its own
e-mail?

**Message for a drop:** « Baisse de prix : Peugeot 208 », « 12 990 € → 11 990 € (−1 000 €) ».
Prices are public; the listing's label is public.

### 5.2 API

| Endpoint | |
|---|---|
| `GET /api/v1/me/favourites` | The account's favourites: ids, saved dates, saved prices |
| `PUT /api/v1/me/favourites/{listingId}` | Add; idempotent. 409 past 200 |
| `DELETE /api/v1/me/favourites/{listingId}` | Remove |
| `POST /api/v1/me/favourites/merge` | `{ items: [{ listingId, savedAt, savedPriceAmount }] }` at sign-in; answers the merged list |

The clients already fetch each favourite's current listing to refresh the cards: that stays.

### 5.3 UI

- **Web and app, everyone:**
  - On the Favoris page, a card whose current price is below the saved one shows « Prix en
    baisse : −1 000 € ».
  - Signed out, it compares with the device's saved copy; signed in, with the account's.
  - A sold or withdrawn listing keeps today's « Annonce retirée ».
- **Signed in:**
  - a line on the Favoris page: « Vos favoris sont enregistrés sur votre compte. »;
  - the Notifications settings (app) and, on the web, the e-mail switch in Mon compte →
    Notifications.
- **App:** a price-drop push opens the listing.

### 5.4 Privacy

**What is stored:** which listings a signed-in user follows, when, and at what price.

- **Retention:** while the account exists, or until the listing is hard-deleted.
- **Sellers never see who follows their listing.** No count is shown to sellers in this
  proposal; a count would be a separate decision.

**Export and deletion:**

- **Export:** the favourites (listing, date, saved price) and the notification settings.
- **Account deletion:** both are deleted.

**Policy text to add:**

> **Vos favoris**, si vous êtes connecté : les annonces que vous suivez, la date et le prix au
> moment de l'ajout. Pour les retrouver sur tous vos appareils et vous prévenir d'une baisse de
> prix. Conservés tant que votre compte existe ; supprimés avec lui, ou quand l'annonce est
> définitivement supprimée. Les vendeurs ne voient pas qui suit leurs annonces.

**The cookies page:** « Les favoris ne sont gardés que dans ce navigateur » becomes « Si vous
n'êtes pas connecté, les favoris ne sont gardés que dans ce navigateur. »

### 5.5 Testing

- **Price edits:**
  - a drop over the threshold writes push rows only for favouriters with a device and the
    setting on;
  - under the threshold writes nothing;
  - the same low twice gives one alert;
  - raising the price and lowering it back to the previous low gives none;
  - the owner's own favourite gets none;
  - another currency gets none.
- **The merge:** a union; the earliest date kept; the 200 cap drops the oldest; idempotent;
  concurrent merges are serialised.
- **The digest:** the section appears only when opted in and verified; one e-mail a day; the
  unsubscribe link turns the e-mail off.
- **Account data:** deletion and export.
- **Web and app:** the badge from the device's copy (signed out) and the account's (signed in);
  the merge at sign-in; offline display; the setting switches.

### 5.6 Effort

| Part | Days |
|---|---|
| Backend: table, four endpoints, merge, detection in the price edit, digest section, unsubscribe, deletion, export | 3 |
| Web: sync, merge at sign-in, badge, e-mail setting, cookies and privacy text | 1.5 |
| App: sync, merge, badge, push handling, settings | 2 |
| **Total** | **6.5** |

---

## 6. « Pour vous » recommendations, stateless

### 6.1 Data

**The client keeps a new list of recently viewed listings:**

- Key `autox.recent.viewed`; the last **20** listing ids opened, most recent first, with the
  date.
- Web `localStorage`, app `SharedPreferences`, on the device only.
- A « Effacer l'historique » button sits under the « Pour vous » row.

**The server stores nothing.** Each request sends:

- the favourite ids (at most 50, the most recent);
- the viewed ids (at most 20).

The server answers and forgets. The request is a POST, so the ids are never in a URL or an access
log. Request bodies are not logged, as for every endpoint today.

**D12:** add the recently viewed list on both clients, as described (recommended)? Without it,
recommendations come from favourites alone and most visitors, who favourite nothing, get none.

### 6.2 Similarity

**1. Candidates (SQL).** Live listings, in EUR, excluding the seeds themselves and the user's own
listings. The rest of `SimilarListings`' exclusions apply: one card per seller's identical cars.
A candidate is either:

- the same catalogue model as any seed; or
- the same body type as any seed, priced within ±30 % of it.

At most 300 rows, on the existing indexes (`ix_listing_live_market`, `ix_listing_live_price`).

**2. Scoring, in Java.** For a seed *s* and a candidate *c*, every term is between 0 and 1, and
the weights add up to 1:

| Feature | Weight | Term |
|---|---|---|
| Same catalogue model | 0.25 | 1 or 0 |
| Same make | 0.10 | 1 or 0 |
| Same body type | 0.15 | 1 or 0 |
| Same fuel | 0.10 | 1 or 0 |
| Same gearbox | 0.05 | 1 or 0 |
| Price | 0.15 | `1 − min(1, |ln(p_c / p_s)| / ln 1.4)`: 1 at the same price, 0 at 40 % apart |
| Registration year | 0.10 | `1 − min(1, |Δyear| / 4)` |
| Mileage | 0.05 | `1 − min(1, |Δkm| / 60 000)` |
| Power | 0.05 | `1 − min(1, |Δhp| / (0.3 × hp_s))`; 0.5 when unknown |

**3. Combining seeds.**

- **Seed weights:** a favourite weighs 1.0. A viewed listing weighs 0.5 × 0.85^rank (rank 0 is
  the most recent), so the last few views count and old ones fade.
- A listing that is both favourite and viewed counts once, as a favourite.
- **Score:** `score(c) = max over seeds of weight(s) × sim(s, c)`, plus 0.05 for each other seed
  with `sim > 0.6`, capped at +0.15.
- **Why max:** a user who follows both a small petrol hatchback and a diesel estate gets both
  kinds, instead of an average of the two that matches neither.
- **The bonus** rewards agreement between several seeds.

**4. Selection.**

- A score under **0.45** is dropped.
- At most **2 per model**, then the best **12**.
- **Fewer than 3 left, and the section is not shown,** the same rule as similar listings.
- Each card says why: « Proche de : Peugeot 208 (2020) », naming the seed that gave its score.

**The price verdict is not a feature:** recommending "good deals" is a different feature, and it
would push the same few listings to everyone.

The weights are set by hand, and only adjusted against the judged set of 6.5. There is no click
data, and none is collected.

### 6.3 Cold start

| Situation | What happens |
|---|---|
| No favourite, no view | No « Pour vous » section. The home keeps its latest listings; nothing generic is called "for you" |
| One seed | Works: the answer is close to that listing's similar listings, ranked by the score, and labelled as such |
| Seeds no longer live | They still count: a sold Clio still says what the user was looking for. The request only needs the ids, and the server reads the listings, sold ones included, without showing them |
| A new listing | Recommendable at once: everything is computed when read, and nothing is trained |

### 6.4 API

`POST /api/v1/listings/recommendations`:

- **Request:** `{ favourites: [ids], viewed: [ids] }`.
- **Answer:** `{ listings: [card + because: listingId] }`.
- **Access:** public; rate-limited per address like the search; 404 while the switch is off.
- **Signed in:** the client still sends the ids. The server does not read the synced favourites
  for this, so there is one design for everyone, and nothing about recommendations depends on
  stored data.

### 6.5 Evaluating it honestly on demo data

Demo data cannot say whether people like the recommendations. It can only say whether the rule
does what it claims. The evaluation keeps the two apart.

1. **Invariants (tests):**
   - nothing not live, no seed, none of the user's own listings;
   - no seller duplicates, no other currency;
   - at most 2 per model;
   - no section with fewer than 3;
   - the same input always gives the same output.
2. **A judged set:**
   - About 25 written profiles, each with an intent stated in words, for example:
     - « deux Clio TCe 90 de 2021 vers 12 000 € » → small petrol hatchbacks from 9 000 to
       15 000 €;
     - a mixed profile → both kinds present.
   - Each recommended card is graded against the intent's attributes: body type, fuel, price
     band, year band.
   - The figure is **intent match at 6**.
   - It is compared with two baselines: the newest listings, and the similar listings of the last
     seed alone. The rule must beat the first clearly, and beat the second on mixed profiles,
     which is the reason for having it at all.
   - The set and its grading rules are written before tuning, kept in the repository like the
     assistant's evaluation set, and run by a test.
3. **Coverage and diversity:** distinct models per answer, and the share of live listings ever
   recommended across all profiles. This catches a rule that sends everyone to the same ten
   Clios.
4. **What is not claimed:**
   - Leave-one-out over generated "users" is circular. The demo's listings and any made-up
     sessions come from the same hand-written distributions, so a high score would only measure
     that.
   - With about 160 listings, ten models carrying most of them, recommendations will often
     repeat the volume models. The doc will say so with the figures.

Measuring real usefulness needs engagement data. The privacy-preserving minimum would be an
**anonymous daily counter** of clicks on « Pour vous » cards, against clicks on similar-listings
cards: no user, no listing, no device. That is a separate decision, listed with the others as
**D13**; recommended: yes, once real traffic exists.

### 6.6 UI

- **Web:**
  - a « Pour vous » row of cards on the home page, below the search, when there are at least 3;
  - the same row under the Favoris list;
  - each card is a standard result card with its « Proche de : … » line.
- **App:** the same row on the Rechercher home and under the Favoris tab.
- **Both:** « Effacer l'historique » under the row.

### 6.7 Privacy

**Nothing is stored on the server.** No export or deletion impact on the server side.

**The device keeps the viewed list**, which the cookies page lists:

> `autox.recent.viewed` : les 20 dernières annonces que vous avez consultées. Pour vous proposer
> des annonces proches. Gardées seulement dans ce navigateur ; « Effacer l'historique » les
> supprime.

**Policy text to add:**

> **Suggestions « Pour vous »** : pour les calculer, votre navigateur ou l'application envoie les
> identifiants de vos favoris et des annonces consultées récemment. AutoX ne les enregistre pas :
> ils servent à cette seule réponse.

### 6.8 Limits and cost

- **Per request:** one query of at most 300 rows and an in-memory score, which fits the tenth of
  a CPU.
- **Neon and caching:** the request runs only when someone opens the page. No cache is needed at
  this size.

### 6.9 Testing

- **The backend:** the invariants of 6.5 as integration tests; the scoring as unit tests (each
  term, the weights, max and bonus, the threshold).
- **The judged set:** as a test with its figure asserted above the baselines.
- **Web and app:**
  - the viewed list (cap, order, clearing);
  - the row shown only with 3 or more cards;
  - the « Proche de » line;
  - the request built from both lists.

### 6.10 Effort

| Part | Days |
|---|---|
| Backend: candidates, scoring, endpoint, switch | 2.5 |
| Judged set, baselines, figures in the doc | 1 |
| Web: viewed list, row, clearing, cookies text | 1.5 |
| App: viewed list, row, clearing | 1.5 |
| **Total** | **6.5** |

---

## 7. Switches

Each feature has one variable, off by default. Off, its endpoints answer 404, and the clients hide
their entries after reading a public capabilities endpoint, as for the assistant.

| Feature | Variable |
|---|---|
| Tendances | `AUTOX_MARKET_TRENDS_ENABLED` |
| Push (messages, and price-drop pushes) | `AUTOX_PUSH_ENABLED` |
| Favourites sync and price drops | `AUTOX_FAVOURITES_SYNC_ENABLED` |
| Recommendations | `AUTOX_RECOMMENDATIONS_ENABLED` |

So the backend can ship before an app release, and an old app version simply never shows the
feature. Turning a switch off later leaves stored data in place: synced favourites and devices
stay until their retention ends.

## 8. Free tier summary

| Service | Effect of the four features |
|---|---|
| Neon (100 CU-hours) | No polling anywhere. Trends and recommendations run only on visits, trends cached 15 min. Price drops ride on the seller's edit. Pushes ride on the existing outbox tick. The e-mail rides on the existing 7:00 job |
| Render (512 MB) | A small auth library for FCM; a small in-memory trends cache. No Firebase Admin SDK |
| Brevo (300 a day) | At most one more digest section a day per opted-in person, inside the existing e-mail; a cap with a log line |
| FCM / Firebase Spark | Free |
| Supabase, Groq | Not used |

## 9. Milestones

Each one ships on its own, behind its switch.

| # | Milestone | Contents | Days |
|---|---|---|---|
| **M1** | **Tendances** | Section 3 without time to sell: three endpoints, the web page and the app screen, demo banner, thresholds | 7 |
| **M2** | **Push and message notifications** | Section 4: Firebase projects, device table, push outbox, FCM sender, app permission, channels, settings | 6 |
| **M3** | **Favourites on the account and price drops** | Section 5: favourites table and merge, detection in the price edit, push through M2, optional digest section; the « prix en baisse » badge for everyone | 6.5 |
| **M4** | **« Pour vous »** | Section 6: viewed list on both clients, scoring endpoint, judged set and baselines, rows on home and Favoris | 6.5 |
| later | Time to sell | Only when D4's threshold is met by real sales; optionally the status-change log first | 1.5 |

**Total M1 to M4: about 26 days**, plus about 1 day of setup, docs and the owner's Firebase
steps: about 27.

**Notes on the order:**

- **M1 first:** read-only, no personal data, and it makes the demo more interesting at once.
- **M2 before M3:** price drops need the push path, and messages are the bigger gap.
- **M3's badge** could ship alone, before M2, if wanted: it needs no server change.
- **M4 last:** it depends only on the viewed list, and it benefits most from the catalogue
  growing in the meantime.

## 10. Decisions (approved 5 December 2026)

The plan is approved milestone by milestone, in the order of section 9. The owner decided:

| # | Decision | Settled |
|---|---|---|
| **D1** | Favourites on the account | **Automatic at sign-in** for signed-in users, merged from the device, with a one-line notice in the UI and a privacy-policy addition. In the data export; deleted with the account |
| **D2** | Push | **Firebase Cloud Messaging, for delivery only**: no Analytics, no token before sign-in, no message text and no names in a notification |
| **D3** | Separate Firebase projects for development and production | Yes, as recommended (both on the free Spark plan) |
| **D4** | Time to sell | **Not now.** Deferred until 20 real sales per model in 12 months. **The status-change log: yes** (decided 7 December 2026), on the terms below |
| **D5** | "By year" | Registration year, as recommended |
| **D6** | App charts | `fl_chart` (MIT), as recommended |
| **D7** | Thresholds and demo banner | 5 / 10 / 20 / 30 and the wording of 3.4, as recommended |
| **D8** | Web push | Not now, as recommended |
| **D9** | Sender's name in message pushes | No (also covered by D2) |
| **D10** | Price-drop threshold | **At least 2 % and at least 100 €** |
| **D11** | Price-drop e-mails | **Yes, opt-in (off by default)**, one daily digest at most, through the existing outbox |
| **D12** | Recently viewed | **Yes, on both clients**, stored on the device only, sent for recommendations |
| **D13** | Anonymous click counter for « Pour vous » | **Yes** (decided 7 December 2026), on the terms below |

**Decided on 7 December 2026: the two calls that touched privacy or stored data.** The owner took
the recommendation on everything else, except anything that affects privacy or could cost money,
and answered these two separately. None of the decisions costs money: FCM and the Firebase Spark
plan are free, and `fl_chart` is an MIT package.

- **D4, the status-change log: yes.** One row per change of a listing's status, holding only the
  listing's id, the old status, the new status and when. Nothing about any person: not who made
  the change, not an address, not an account. **Retention:** the rows go with their listing, which
  the daily retention sweep deletes 30 days after the listing is deleted, and none is kept beyond
  24 months even while the listing exists (the same sweep). It is still built with time to sell,
  not before, since nothing reads it until then.
- **D13, the « Pour vous » click counter: yes.** Daily aggregate counts only: per day, how many
  clicks there were on « Pour vous » cards and how many on similar-listings cards. No user,
  device, address or listing identifier is stored or derived, and the request that counts a
  click sends none. **Retention:** 13 months of daily rows, enough to compare a month with the
  same month a year earlier, then deleted by the daily sweep. Built with M4.

---

## 11. M1 as built: Tendances du marché (5 December 2026)

Behind `AUTOX_MARKET_TRENDS_ENABLED`, **off by default**. No migration, no new stored data,
nothing about the visitor recorded.

### What was built

- **API** (`backend/.../market/`), public and read-only, rate-limited like the other public reads:
  - `GET /api/v1/market/capabilities`: always 200, `available` false while the switch is off.
  - `GET /api/v1/market/overview?makeId=`: live sale listings by fuel and by body type.
  - `GET /api/v1/market/models`: the models with a page.
  - `GET /api/v1/market/models/{modelId}?fuel=`: median, 25th and 75th percentiles by
    registration year, and the spread of prices.

  Off, the last three answer 404. Every answer carries its minimum sizes, the number of demo
  listings it counted, and when it was computed. It is computed when asked, cached in memory for
  15 minutes per key, and sent with `Cache-Control: public, max-age=900`.
- **Site:** `/tendances`. A model picker (with a fuel choice when the model has several), the
  median by year over the quartile band (a missing year breaks the line), the spread with the
  listing's price marked when opened from one, and the overview's bars. Each chart has its data
  table, always there for screen readers and shown with « Voir les données ». Entries: the footer,
  a card on the home page, a link under a listing's price, and a link under La Cote's result.
- **App:** the same screen (`/tendances`, over the tab bar), drawn with `fl_chart` 1.3.2.
  Entries: a card on the Rechercher home and a link under a listing's price.
- **The words** are in `frontend/labels.fr.json` (`market`), shared by both clients.

### Choices made in building it

- **Which listings each figure counts:**
  - Model figures use the price indicator's population (live, for sale, used, not damaged,
    catalogue model, euros) without its engine and mileage narrowing.
  - The overview counts every live sale listing, new and damaged cars included: it shows what is
    on sale, not a price.
- **Percentiles** interpolate as PostgreSQL's `percentile_cont` does, so the same listings give
  the same median as the price indicator.
- **The spread** has up to eight bins, edges on 500 €, both ends open.
- **Charts on the site:**
  - The year chart and the spread are hand-drawn SVG, sized to their box (no scaling, so their
    text stays legible at 320 px).
  - The fuel and body-type bars are HTML lists, which a screen reader reads row by row.
- **The page's address** carries the model's id (`?modele=<uuid>&energie=&prix=`), not a slug.
- **No entry ever leads to an empty page.** Each entry is shown only while the server has the
  feature on, and, from a listing or La Cote, only when the model has a page.
- **No header change:** the main navigation is untouched, on or off.

### What the demo data gives

**Update, 7 December 2026: the market sample.** The owner chose to add demo data rather than lower
the thresholds. A new demo-boot step (`DemoCatalogue.MARKET_SAMPLE`, `DemoData.addMissingMarket`)
adds 150 used listings on ten popular models, five per model and year over three years, additive and
idempotent like the other top-ups (`docs/deployment.md`, step 4). On the local demo afterwards:

| Model | Listings | Years of five or more | Spread |
|---|---|---|---|
| Peugeot 208 | 25 | 2021, 2022, 2023 | yes |
| Peugeot 308 | 26 | 2022, 2023, 2024 | yes |
| Peugeot 3008 | 26 | 2020, 2021, 2022 | yes |
| Renault Clio | 25 | 2022, 2023, 2024 | yes |
| Renault Captur | 25 | 2022, 2023, 2024 | yes |
| Volkswagen Golf | 26 | 2020, 2021, 2022 | yes |
| Dacia Sandero | 26 | 2022, 2023, 2024 | yes |
| Citroën C3 | 18 | 2019, 2020, 2021 | no |
| Toyota Yaris | 18 | 2020, 2021, 2022 | no |
| Volkswagen Polo | 17 | 2021, 2022, 2023 | no |
| Tesla Model 3 | 10 | 2022, 2023 | no |

Eleven models in the picker, seven with a spread. `DemoCatalogueTest` holds the rule in memory: the ten
models over three years, at least four with twenty listings.

The paragraph below is what was found before the sample.

#### Before the sample (5 December 2026)

The plan expected the ten volume models to get a page each. It was wrong:

- The seed spreads each model's ten or so listings over three or four registration years, so few
  years reach five.
- On the local demo (176 live listings), **one model has a page**: Tesla Model 3, with 10
  listings, 2022 and 2023 at five each.
- **No model reaches the 20 needed for a spread.**
- The overview (176 listings) shows full percentages.

Choices:

- **(a) Accept it** (recommended until real listings arrive). The page is honest and says why
  each figure is missing.
- **(b) Concentrate the seed** on fewer years per volume model. That changes `DemoCatalogue` and
  its test, and the production demo would need removing and reseeding.
- **(c) Lower the thresholds.** Not recommended: they were approved as the site's one rule for
  "enough" (D7).

### Trying it locally

1. Start the API with the switch on: `AUTOX_MARKET_TRENDS_ENABLED=true` in `.env`, or as a real
   environment variable for one run, which outranks `.env`. Then run `mvn spring-boot:run` in
   `backend/`, with the demo data loaded.
2. **Site:** `npm start` in `frontend/`, then `http://localhost:4200/tendances`. The footer link
   and the home card appear; a Tesla Model 3 listing has the link under its price.
3. **App:** `flutter run` in `mobile/` on the emulator (debug builds call `http://10.0.2.2:8081`).
   The card is on the Rechercher home, under the assistant's.
4. **Switched off:** restart the API without the variable. The entries disappear, and
   `/tendances` says the page is not available.

### Pushing it, with the switch off

Production gets the code and nothing changes for visitors:

- `/api/v1/market/capabilities` says unavailable; the three figure endpoints answer 404.
- No query runs and nothing is cached.
- The site and the app show no entry; `/tendances` typed by hand says the page is not available.
- No migration and no new Render variable. Setting `AUTOX_MARKET_TRENDS_ENABLED=true` later is
  the only step.

An app release is only needed for the app's screen. Versions already installed simply never show
it.

### Screenshots

- **Site** (`docs/screenshots/tendances/`):
  - 01: a model, on a desktop;
  - 02: the year chart with its table open;
  - 03: no model chosen;
  - 04: the link under a listing's price;
  - 05: the home card;
  - 06: a model on a phone (390 px);
  - 07: the switch off.
- **App** (`docs/screenshots/tendances-android/`), on the Pixel 9 emulator:
  - 01: the Rechercher card;
  - 02: no model chosen;
  - 03: a model;
  - 04: its table;
  - 05: the link under a listing's price.

  The debug build carried a temporary `.shots` package suffix, not committed, then uninstalled.

Taken against the local API and its demo data, never production.

## 12. M2 as built: push notifications for new messages (December 2026)

Section 4, behind `AUTOX_PUSH_ENABLED` (off). The owner's Firebase steps are in
`docs/firebase-setup.md`.

### What was built

- **V43:** `push_device` (token unique, app version, registered and last seen),
  `notification_setting` (one row per person who changed a switch; `messages_push` on by
  default) and `outbox_push` (the mail outbox's shape; ids only in `data`).
- **API:** `GET /push/capabilities` (public), `PUT /me/devices`, `POST /me/devices/remove`,
  `GET`/`PUT /me/notifications`. Off, all but the capabilities answer 404.
- **Sending:** `MessagePushNotifier` writes one row per device of the recipient in the sender's
  transaction; `PushPoller` sends on the mail poller's 30-second tick, touching the database only
  on a commit hint, a due retry, or once a day. `FcmPushSender` speaks the HTTP v1 API with an
  OAuth token signed by the JWT library Spring Security already brings: no Firebase Admin SDK.
  Without the project and key, `LoggingPushSender` writes the notification to the log.
- **The notification:** « Nouveau message », « À propos de : <listing label> »; channel
  « Messages »; the conversation is the Android tag, so a burst replaces rather than stacks; data
  is `kind` and `conversationId`. At most **one per conversation per person every 5 minutes**.
- **Failures:** `UNREGISTERED`, a token of another project, or a 400 about the token delete the
  device; 401 renews the access token once; 429, 5xx and timeouts back off (30 s, 2 min, 10 min,
  1 h), then FAILED after five attempts.
- **Privacy:** devices go at sign-out, when FCM says the token is dead, after 60 days without the
  app opened signed in, and with the account; sent rows after 7 days. The export lists devices
  without their token, and the switches. The privacy page has the plan's paragraph and Google
  Ireland (Firebase Cloud Messaging) among the processors.
- **App:** `firebase_core` and `firebase_messaging` only, started only when the build has the four
  `AUTOX_FIREBASE_*` values; automatic token creation and Analytics collection off in the
  manifest. The permission is asked once, after the person's first message, or from
  Compte → Notifications (« Nouveaux messages »); refused, the switch says where Android keeps
  the setting. The phone is registered after sign-in, again when its token changes, removed at
  sign-out (the token itself is deleted too, so an offline sign-out still ends it) and at account
  deletion. A tapped notification opens the conversation; in the foreground the unread badge
  refreshes instead.

### Choices made in building it

- **Throttle: 5 minutes**, not the plan's one minute: the brief asked for « one notification per
  few minutes ». E-mail keeps its 15.
- **`POST /me/devices/remove`**, not `DELETE` with a body: the token stays out of URLs and logs,
  and both generated clients handle a POST body.
- **A token moves** to the account that registers it last: a phone signed in by someone else stops
  notifying the previous account.
- **The registration-token API** of `firebase_messaging` 17 is deprecated in favour of
  registration by installation id, which switches the token API off and needs another target on
  the server. The token API is what the HTTP v1 send documents; it is kept, with the deprecation
  silenced in one file and the reason beside it.
- **No web push** (D8).

## 13. M3 as built: favourites on the account and price-drop alerts (December 2026)

Behind `AUTOX_FAVOURITES_SYNC_ENABLED`, off by default. Off, nothing changes: favourites stay on
each device.

### What was built

- **API:** table `favourite` (V44): the listing, when, the price when saved, and the last price
  told. `GET/PUT/DELETE /api/v1/me/favourites[/{listingId}]`, `POST /api/v1/me/favourites/merge`,
  public `GET /api/v1/favourites/capabilities` and `POST /api/v1/favourites/unsubscribe`. Adding
  keeps the listing's current price; 404 if it is not online. 200 per account, the newest kept.
- **Merge at sign-in (web and app):** a union by listing; for one on both sides the earlier date
  wins, with its price; the newest 200 are kept; listings that no longer exist are skipped. The
  result becomes the device's list. One line on Favoris says how many of the device's joined the
  account (« Vos favoris sont enregistrés sur votre compte » otherwise). Signed in, each heart
  follows to the account. Signed out, favourites keep working on the device.
- **Daily job** (`PriceDropJob`, 7:05 Paris, after the alerts): a drop is **at least 2 % and at
  least 100 €** (100 of the currency) below the reference, the lower of the saved and the last
  told price, so each drop is told once and a price raised then lowered back tells nothing. Online
  listings for sale only, same currency, not the person's own.
- **Alerts:** a notification on the phone (channel « Baisses de prix », on by default, switch in
  Compte → Notifications), one per listing, or one summary when more than two dropped at once; an
  opt-in e-mail, off by default (D11), at most one a day, through the outbox, with a signed
  unsubscribe link (`/favoris/desabonnement`). The « Prix en baisse » badge on web and app
  favourites now follows the same rule, measured from the saved price (the account's price for a
  favourite saved on another device).
- **Privacy:** favourites are in the export and deleted with the account; the privacy page has a
  row for them; the cookies page says they are also on the account when signed in.

### Choices made in building it

- **The badge uses the alert's rule** (2 % and 100 €) rather than any drop, so the badge and the
  notification never disagree.
- **Signing out leaves the list on the device**: it was the device's list before the merge; the
  account keeps its own copy.
- **The e-mail switch** is on the web's « Mes favoris » page, and in the app's Compte →
  Notifications; it needs an address that is not held back for verification.
- **Notifications are capped at two per person per run**; more drops make one summary that opens
  Favoris.
- **`/api/v1/me/notifications` is there when push or favourites is on**, since the e-mail switch
  lives there too.

## 14. M4 as built: « Vus récemment » and « Pour vous » (December 2026)

« Pour vous » is behind `AUTOX_RECOMMENDATIONS_ENABLED`, off by default. Off, the capabilities say
unavailable, the two endpoints answer 404 and no client shows the row. « Vus récemment » needs no
switch: it never leaves the device.

### What was built

- **« Vus récemment » (web and app):** the last 20 listings opened, with their card as it was,
  stored on the device only (`autox.recent.viewed`). A row on the home page (web) and the
  Rechercher tab (app), a page `/vus-recemment` reached from the account menu and the phone menu
  (web) and from Compte (app), and « Effacer l'historique » on each. Listed on the cookies page.
- **« Pour vous » (web and app):** the client sends its favourites (the newest 50) and recent views
  in a `POST /api/v1/listings/recommendations`; the server scores and forgets. The row appears on
  the home page only with **3 good matches or more**, at most 12, each with its reason: « Comme la
  Peugeot 208 que vous avez aimée » or « Proche de la … que vous avez consultée ».
- **Scoring** (`Recommender`, `Scoring`): the weights of 6.2, unchanged. Candidates are live sales
  in euros of a seed's model, or of its body type within 30 % of its price; never a seed, a copy of
  a seed's car, the requester's own, or more than one of a seller's identical cars; at most 2 per
  model.
- **Clicks (D13):** `POST /api/v1/listings/recommendations/clicks` adds one to a counter per day
  and kind of card (« Pour vous », « Annonces similaires »), table `recommendation_click_day`
  (V45), kept 13 months. Nothing about the person, the listing or the device.
- **Privacy:** a row on the privacy page; nothing in the export, since nothing is kept.

### Changes made while tuning

Each was made on the tuning profiles, before the held-out set was run once:

- **The threshold reads the best seed's own similarity**, not its weighted score. Weighted, a
  person who had only looked at listings (weight 0.5 and less) could never reach 0.45, and every
  « browsing » profile got no row.
- **No damaged car unless a seed is damaged**, as the similar listings already do.
- **Harness corrections:** the profiles said « HYBRID », which the catalogue splits into
  `HYBRID_PETROL` and `HYBRID_DIESEL`: either now counts. A seed resolves to the middle-priced
  listing of its model and year, not the cheapest, which had made every seed an outlier; never a
  damaged one.

### Results

The full demo set, published as the seed publishes it (`RecommendationEvaluationTest`). Precision@5:
the share of the first five cards that meet the profile's intent, over the profiles that get a
row. Reach: the share of live listings recommended to at least one profile.

| | Tuning (25 profiles) | Held-out (10 profiles) |
|---|---|---|
| **Rule**: precision@5 | **0.64** | **0.83** |
| Rule: mixed profiles | 0.80 (2 profiles) | 0.60 (2 profiles) |
| Rule: profiles with a row | 22 / 25 | 10 / 10 |
| Rule: reach | 27 % | 21 % |
| Newest listings: precision@5 | 0.25 | 0.22 |
| Same model only: precision@5 | 0.56 | 0.67 |
| Same model only: mixed profiles | 0.80 | 0.73 |

- The rule beats the newest listings clearly on both sets, and the same model on both overall.
- **On mixed profiles it does not beat the same model:** a tie on tuning, and behind on held-out
  (0.60 against 0.73). The plan expected mixed profiles to be where the rule earns its keep; on
  four profiles it has not shown that. Not tuned further, since the held-out set must not be tuned
  on.
- The held-out figure being higher than tuning says more about the held-out profiles (more
  common cars) than about the rule.
- Most misses on tuning are profiles whose price band sits above demo prices (a 2022 Polo at
  11 000 € against « 12 000 to 20 000 € »; Teslas at 23 000 to 27 000 € against « 30 000 € and
  more »). The rule follows the seed's price, as intended.

### What demo data cannot prove

- Whether anyone finds the cards useful: only the click counter, once real traffic exists, can
  begin to say that, and then only as a ratio against the similar listings.
- The profiles and their grading were written by the same hand as the demo catalogue; both carry
  the same idea of the market.
- Four mixed profiles is too few to conclude on mixed tastes either way, and ten held-out
  profiles is a small sample overall: one profile more or less moves precision@5 by several
  points. The figures say the rule is not worse than the baselines, not how much better it is.
- With most listings in ten volume models, the rule often repeats them; reach (21 to 27 %) is
  lower than the same-model baseline (29 to 48 %) for that reason.

### Decision: on at go-live (approved 20 December 2026)

« Pour vous » is turned on at go-live (`AUTOX_RECOMMENDATIONS_ENABLED=true`). The figures above
stay as they are, including the mixed-profile result. After launch, the daily click counter is the
real measure: clicks on « Pour vous » against clicks on « Annonces similaires », over the same days.

### Choices made in building it

- The endpoint is `/api/v1/listings/recommendations`, a `POST`, so the ids never sit in a URL or
  an access log.
- « Pour vous » is on the home page only, not on Favoris.
- The counter counts both « Pour vous » and « Annonces similaires », so the two can be compared.
- The baselines are the ones the brief named (newest; same model only) and precision is at 5,
  where 6.5 had said « at 6 » and « similar listings of the last seed ».

## 15. App parity as built (December 2026)

What the web had that the app lacked, and what was built. No server change: the app uses the
endpoints the web already calls. One new app dependency: `image_picker` (BSD-3, the Android photo
picker, so no storage permission).

**Built**

- **Vendre** (`/vendre`, from Compte and the Rechercher tab; signed in only). The web's six steps
  (Véhicule, Détails, Prix, Photos, Description, Récapitulatif) with a tip per step, a live preview
  card, and checks in French before « Suivant ». The draft is saved on the phone at each step, kept
  per account (`autox.sell-draft`); as on the web, the listing is created as a server draft at the
  end of « Prix », updated afterwards, and published from the summary (at least one photo).
  Photos go through the signed upload URL and are confirmed one by one, at most 20.
  The app sells only (no leasing offer); professionals also pick the vehicle's condition.
- **Signaler une annonce, signed out.** The sheet asks for a name and an e-mail, sends the notice,
  and says to confirm it from the e-mail (valid 24 hours), as on the web. « Se connecter » is offered
  in the sheet for those with an account.
- **Mes annonces** (`/mes-annonces`, read-only). Each listing with its price and the web's state
  words; an online listing opens. Editing, pausing, renewing or marking sold stay on the site, and
  the screen says so.
- **Appareils connectés** (`/mon-compte/sessions`). Where the account is signed in, last use, and
  « Déconnecter » per device.

**Accepted (20 December 2026):** the app sells only (no leasing offer); editing, pausing and
renewing a listing stay on the site; « Pour vous » is on the home page only; the click counter also
counts « Annonces similaires ».

**After launch** (nothing of this before 26 December 2026; feature freeze until v1 is live)

- Editing, pausing, renewing or marking a listing sold; leasing offers in Vendre.
- La Cote (price estimate) and the professional's Entreprise profile and dashboard.
- Mes recherches: saved searches and their alerts.
- Changing the password and e-mail from the app (the forgotten-password flow exists).
- The static and legal pages stay on the site.
