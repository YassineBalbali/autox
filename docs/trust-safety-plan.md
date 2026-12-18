# Trust & safety: a proposal

Status: **approved, December 2026** (decisions in §6). **M1 to M6 are built** (V35, V36, V37;
M4 needed no migration; M5 is V38 to V41; M6 is V42; what was built is in
`docs/frontend-decisions.md`, « Statements of reasons », « Notices and appeals », « Detection v1 »,
« One moderation queue », « Copied photos, shared contacts and holding » and « Repeat offenders,
trusted flaggers and transparency »; the measured figures are in §1.5 to §1.7, M6 in §7). What must
be true before a real launch is in `docs/launch-checklist.md`.

The goal: catch suspicious listings early, from our own data, and handle reports and decisions in
the way the DSA expects, with one queue for moderators. Every flag goes to a person.
Nothing is deleted automatically. Free tier only.

---

## 0. What exists today

| Piece | Where | Notes |
|---|---|---|
| Listings online at once, reviewed afterwards | `ListingModerationService`, `listing.moderation_status` (`NOT_REVIEWED` / `APPROVED` / `REJECTED`) | Re-reviewed after an edit |
| Decision trail | `moderation_action` (append-only; `APPROVE`, `REJECT`, `REMOVE`, `REINSTATE`; `reason_code` required to refuse or remove) | Kept after the listing goes, without the note |
| Closed list of reasons | `ModerationReason`: fraud, misleading, duplicate, not a vehicle, photos, prohibited content, contact details in text, other | Shown to the seller in « Mes annonces » |
| Listing reports | `listing_report`: reason `SCAM` / `MISLEADING` / `INAPPROPRIATE` / `OTHER`, optional note, signed in with a verified address, once per person and listing, 5 an hour | Moderators dismiss them, or remove the listing |
| Message reports | `message_report`; the moderator hides the message or dismisses the report | |
| Account actions | `admin_user_action`: suspend, reactivate, role change, with a reason; kept a year | |
| « Pro vérifié » | SIRET check, admin approval, decision log kept 6 months after the account (V33, V34) | Trader traceability (Art. 30) |
| Price indicator | `MarketPrice`: median of at least 5 comparables (same model, ±2 years, mileage band, power ±15 %), adjusted for age and mileage | Ready to reuse |
| Contact details detection | `ContactMask` (assistant): phone numbers, e-mails, links | Ready to reuse |
| Photo checksum | `listing_image.checksum_sha256` | Exact copies only, not resized ones |
| How to contest | Terms §5: « Pour contester une décision : » + contact address | An e-mail, not a process |

**Missing:** automatic signals; any e-mail to the seller when a listing is refused or removed;
acknowledgement to the reporter; a structured appeal; repeat-offender rules; trusted flaggers;
transparency figures; one queue.

---

## 1. Suspicious-listing detection

### 1.1 Signals

Each signal is computed from our own data, at publication and at every edit. Each has a weight
and a sentence the moderator reads. The weights are a starting point, to tune (§1.4).

| # | Signal | How it is computed | Why it matters | Weight |
|---|---|---|---|---|
| S1 | **Price far below the market** | Reuses `MarketPrice`: price < 60 % of the adjusted median, with ≥ 5 comparables. 60–70 %: mild. Below 45 %: strong. No indicator, no signal. | The classic bait: a car too cheap to be real draws victims to an advance payment | 15 mild / 25 / 40 strong |
| S2 | **Photo reused** | A perceptual hash (dHash, 64 bits) per photo, computed with the variants the image pipeline already makes. Hamming distance ≤ 6 against photos of *other* sellers' listings (live, or deleted within 90 days). The same seller reusing their own photos doesn't count. | Scammers copy photos from real listings, often slightly cropped or resized: the SHA-256 misses those | 35 |
| S3 | **Scam wording** | Text rules, French, kept in one file with tests: payment outside the platform (« mandat cash », « Western Union », « PCS », « coupon », « virement avant visite », « paiement par Transcash »); shipping or delivery from abroad (« je suis à l'étranger », « expédié par transporteur », « livraison par la société de transport »); the vehicle is elsewhere (« le véhicule est en Espagne / au Royaume-Uni »); urgency (« départ à l'étranger », « mutation »). Since the second round (§1.6), also: a seller installed, living, posted or serving abroad; money to reserve; a fake escrow or « paiement sécurisé »; the carrier collecting the money; an account abroad; no visit and full payment first; PayPal « entre proches ». One rule = one sentence for the moderator. | These phrases are in nearly every known vehicle-scam script | 20 per rule, cap 40 |
| S4 | **Contact details in the text** | `ContactMask` on the title and description: phone, e-mail, link, « WhatsApp ». Stronger when the seller asks to be reached only off the site (« uniquement par mail », « je ne réponds pas aux messages »), with or without the details. | Takes the buyer off the platform, where nothing protects them. It is already a refusal reason (`CONTACT_DETAILS_IN_TEXT`). | 15 / 25 « only off the site » |
| S5 | **New account, many listings fast** | Account < 7 days old *and* ≥ 3 listings published in 24 h (private seller); a pro: ≥ 15 in 24 h before approval. | Burst publishing from a fresh account is the usual pattern of a scam ring | 20 |
| S6 | **Same phone or e-mail across accounts** | Normalised phone (E.164) on another account; e-mail normalised (lower case, dots and `+tag` removed for Gmail-like domains). Against suspended accounts: strong. | Ban evasion: a suspended scammer comes back with a new address | 15 / 40 if against a suspended account |
| S7 | **Impossible values** | Mileage per year of age > 60 000 km or < 500 km for a car over 3 years; year before the model's first year in the catalogue; a « neuf » listing with > 100 km; power outside the version's range. | A typo, or a lie. Either way, a moderator should look. | 10 (typo-prone, low weight) |
| S8 | **History** | The seller already had a listing refused or removed for `SUSPECTED_FRAUD` (any time), or ≥ 2 upheld reports in 90 days. | Repeat offending is the strongest predictor we have | 25 |

What we won't do: IP or device fingerprinting (more personal data, and easy to get around), any
external database (cost, contracts), or a machine-learning score (no labelled data, nothing to
explain to the seller).

### 1.2 The score, and what it does

- **Score = the sum of the weights, capped at 100.** It is stored with its reasons:
  `listing_risk (listing_id, score, reasons jsonb, computed_at, version)`. Reasons are codes plus
  their parameters (`{"code":"PRICE_BELOW_MARKET","ratio":0.41,"median":1290000,"n":12}`), written
  out for the moderator: « Prix à 41 % de la médiane de 12 annonces comparables (12 900 €) ».
- **Transparent to the admin**: the score, each reason, and what was compared (the median, the
  matching photo next to ours, the phrase found highlighted).
- **Thresholds** (a proposal):

| Score | What happens | Who sees it |
|---|---|---|
| < 30 | Published as today | Normal review |
| 30–59 | **Published and flagged**: goes to the queue with priority | Moderators |
| ≥ 60, or S2 + S1 together, or S6 against a suspended account | **Held before publication** (`PENDING_REVIEW`), until a moderator decides; the seller sees « en cours de vérification » | Moderators; the seller is told it is being checked, not why (that would teach the scam) |

- **Never automatic deletion.** Holding is the strongest automatic action. A moderator then
  approves (the listing goes online), or refuses with a statement of reasons (§2.2).
- **A held listing has a deadline**: decided within 24 hours, and the queue shows the age. If
  nobody decides within 72 hours, it goes online flagged. Holding must not become a silent
  refusal.
- **An approved listing isn't flagged again** for the same signals unless the listing changes
  (price, photos, text).

### 1.3 Holding vs flagging

Holding costs an honest seller time, and flagging costs a buyer risk. Hold only where the
signals together are close to proof: a copied photo *and* a bait price, or a returning suspended
account. Everything else is published and flagged, which is how listings are handled today.

### 1.4 Measuring false positives honestly

- **On demo data:** run the scorer over the demo set (≈ 320 listings: the seeded listings and the
  market sample). They are all legitimate by construction, so **every flag is a false positive**.
  Report the flag rate per signal and per threshold. Then add a **test set of fabricated scams**:
  30 listings written from the patterns of §1.1 (copied photos, bait prices, scripts). Report how
  many are caught (recall). Both go in a test that fails if the false-positive rate exceeds the
  target (decision D5).
- **What demo data can't prove:** how real scammers write (they adapt), the real share of scams,
  how often honest sellers price low (urgent sales, damaged cars), or the real reuse of photos
  (dealers legitimately reuse their own studio shots across sites). The fabricated scams are
  written by us, so catching them proves the rules work as written, not that they catch real
  scams.
- **In production, after launch:** every moderator decision on a flagged listing is a label.
  Monthly figures: the share of flags upheld (precision) per signal, and listings removed after
  a user report that the score had *not* flagged (misses). Then retune the weights. These figures
  go in the transparency report too (§2.6).

### 1.5 Measured (M3, December 2026)

`ListingRiskMeasurementTest` publishes the whole demo set (337 listings: the 152 of the catalogue,
the 150 of the market sample, 15 new cars, 8 damaged, 12 leasing offers) and then 30 fabricated
scams, each a copy of a market-sample car (so S1 has its comparables) with its own text, price
and seller. It fails above 3 % of the demo set flagged, or below 80 % of the scams caught.

| Signal | Demo set: fires on | Scams: fires on | of which caught |
|---|---|---|---|
| S1 price | 0 | 23 | 22 |
| S3 wording | 0 | 17 | 15 |
| S4 contact | 0 | 8 | 7 |
| S5 burst | 0 | 3 | 3 |
| S7 impossible values | 0 | 1 | 1 |
| S8 history | 0 | 3 | 3 |
| **Flagged (≥ 30)** | **0 of 337 (0 %)** | | **26 of 30 (86.7 %)**; 24 at their own publication |

Six scams score 60 or more (what M5 would hold).

**Tuning set and held-out set.** The 30 scams above are a **tuning set**: two rules were changed
while it was written (below), so its 86.7 % is optimistic. A **held-out set** of 18 scams
(`HeldOutScams`) was then written from public descriptions of French used-car scams (consumer and
motoring guides; the patterns, not the wording), committed before its first run, and measured
once, with no rule changed afterwards:

| | Tuning set (30) | Held-out set (18) |
|---|---|---|
| **Caught (score ≥ 30)** | **26 (86.7 %)** | **4 (22.2 %)** |
| S1 price: fires on / of which caught | 23 / 22 | 11 / 4 |
| S3 wording | 17 / 15 | 3 / 3 |
| S4 contact | 8 / 7 | 4 / 1 |
| S5 burst | 3 / 3 | 0 / 0 |
| S7 impossible values | 1 / 1 | 0 / 0 |
| S8 history | 3 / 3 | 0 / 0 |
| At 60 or more | 6 | 0 |

The held-out set is the honest figure, and it is far under the 80 % target. **The rules were not
changed**; what was missed, for the owner's decision:

- **S3 knows the tuning set's words, not the scripts' variations.** Missed: a seller « installé
  en Angleterre » or who « réside » abroad; « frais de réservation »; an escrow (« partenaire de
  séquestre », « satisfait ou remboursé », « tout se fait en ligne »); « vous réglez directement le
  livreur »; « virement sur mon compte au Portugal »; « militaire en mission au Mali »,
  « livraison par une société spécialisée »; « PayPal entre proches »; « pas disponible pour les
  visites … après paiement complet ». « Muté en Irlande » was caught only by « Western Union ».
- **S1 does not see « 30 to 40 % under the market »**, the guides' own description of the bait:
  six held-out scams at 60–70 % of the median scored nothing on price.
- **One signal alone never flags** (by design): eleven held-out scams carried exactly one signal
  (a price under 60 %, or a contact) and stayed at 15–25.
- **S7 missed « 4 000 km »** on a car under three years old: the low-mileage check starts at three.

Proposed changes (the owner approved 1 to 4; made in the second round, §1.6):

1. **Widen S3 by pattern, not by phrase**: six new rules (booking fee or deposit to reserve;
   escrow or « paiement sécurisé » off the site; paying the carrier; an account abroad; no visit,
   full payment before delivery; PayPal « entre proches/amis »), and « abroad » read as a seller
   who lives, is posted or serves elsewhere (« installé, réside, vis, muté, en mission » + a
   country), not only « je suis à l'étranger ».
2. **A lower S1 step**: 60–70 % of the median at 15, kept at 25 under 60 % and 40 under 45 %. To be
   measured on the demo set first: honest urgent sales sit there too.
3. **S4 « only by e-mail / only WhatsApp »** as a scam-wording rule (taking the buyer off the
   platform on purpose), on top of the contact itself.
4. **Then a third, fresh held-out set**, written before the changes are scored. Measuring the
   changes on this held-out set would make it a tuning set in turn.

**The demo set's 0 % is not a production figure.** The demo listings are legitimate by
construction: written by us, priced from the depreciation model within 84–116 % of their value,
with no phone number, no urgent sale, no new private seller with three cars. Real honest
listings do all of these, so the false-positive rate in production will be higher; the first
real figure comes from the moderators' decisions (§1.4).

- **Missed, by design**: one signal alone stays under 30. A price at 58 % with a plain text; a
  wording alone at 62 % of the market; a link and a phone at the market price; an English text
  (« Western Union », « the car is in Germany »: the rules are French).
- **Two rules changed while writing the set**, and the figures are after them: « véhicule
  importé, se trouve en Allemagne » was missed (the rule wanted « véhicule se trouve »; it now
  allows two words between), and only the third listing of a burst was flagged (the first two
  were scored before it; when S5 fires, the seller's other listings of the last 24 hours are now
  scored again).
- **What this proves, and what not** (§1.4 holds): the scams were written by us, so the figure
  says the rules work as written. The demo set has no honest low price, no seller writing a
  phone number, no new private seller with three cars; real data will.
- **The demo accounts are dated a year back in the measurement**, and each listing's publication
  as the seed dates it: the seed runs in minutes what sellers did over months, and S5 would
  otherwise read every demo seller as a new account publishing dozens of listings in a day.
  Published by the seed itself (minutes-old accounts), the demo listings are scored at
  publication; they are approved, not in the queue.

### 1.6 Second round (rules version 2, December 2026)

**Order kept.** A third scam set (`ThirdScamSet`, 18 scams, scenarios the first two sets do not
have) and a hard-negative set (`HardNegatives`, 30 honest listings that look suspicious) were
written and committed **before any rule was changed**. The rules were then changed as approved
(§1.5, changes 1 to 3) and tuned on sets 1 and 2 only (set 2 is now spent). Sets 3 and the hard
negatives were measured **once**, after the changes; no rule was changed because of them.

| | Set 1 (30, tuning) | Set 2 (18, tuning since round 2) | **Set 3 (18, held out)** | **Hard negatives (30)** | Demo set (337) |
|---|---|---|---|---|---|
| Round 1: caught / flagged | 26 (86.7 %) | 4 (22.2 %) | — | — | 0 |
| **Round 2: caught / flagged (≥ 30)** | **27 (90.0 %)** | **15 (83.3 %)** | **3 (16.7 %)** | **2 (6.7 %)**, target ≤ 20 % | **0** |
| At 60 or more | 7 | 4 | 1 | **0 (0 %)**, target ≤ 5 % | 0 |
| S1 price: fires on / of which flagged | 24 / 23 | 17 / 15 | 15 / 3 | 8 / 2 | 0 |
| S3 wording | 17 / 16 | 13 / 13 | 2 / 2 | 2 / 0 | 0 |
| S4 contact | 8 / 7 | 4 / 4 | 0 / 0 | 5 / 1 | 0 |
| S5 burst | 3 / 3 | 0 / 0 | 1 / 1 | 2 / 0 | 0 |
| S7 impossible values | 1 / 1 | 0 / 0 | 0 / 0 | 1 / 0 | 0 |
| S8 history | 3 / 3 | 0 / 0 | 0 / 0 | 0 / 0 | 0 |

**Set 3 is the honest recall, and it is low: 3 of 18.** The rules learned sets 1 and 2 (22 % → 83 %
on set 2) and did not carry over. What set 3 shows:

- **Each script variant escapes a phrase rule.** Missed: a leasing contract taken over « pour 450 €
  de frais de dossier », an « expert » paid before the sale, customs duties « à verser avant la
  livraison », parking fees « pour la sortir », a deposit « avant le rendez-vous », bitcoin, gift
  cards, a « lien de paiement » or a code « reçu par SMS », a notary's office collecting the money,
  cash on a car park with the papers « par la poste ». They share one shape, **money or a code asked
  before the buyer has the car**, which S3 knows only as a list of instances.
- **S1 fires on 15 of 18 but alone stays under 30** (15 or 25). The mild step added signal to 6
  scams and flagged none on its own, as intended.
- **Four need M5**: two copied photos (S2), two returning suspended accounts (S6). Round 2 cannot
  see them.
- Caught: a fake garage asking « un acompte… pour bloquer » (money to reserve + price), a fleet
  « liquidation » from an unverified dealer (burst + price), a car « given away » with the carrier
  to pay (carrier + a 20 % price: 60).

**The hard negatives are within target**, and the two flagged are honest sellers a moderator would
clear in seconds: a car « joint de culasse HS » priced for parts, written in the text but not
declared damaged (S1 strong, 40), and a quick sale at 65 % with a phone number (S1 mild + S4, 30).
The wider S3 fired twice on them without flagging: a dealer's « livraison par transporteur » and a
car « en Belgique » ten minutes from Lille. None reached 60, so none would be held.

**What would raise set 3 without hurting the hard negatives** (not made, for the owner): one S3 rule
for the shape rather than its instances, « frais / dépôt / droits / code / lien de paiement » asked
« avant » the visit, the delivery or the release of the car; and counting a damaged-in-the-text
description (« HS », « pour pièces », « ne démarre plus ») as a reason S1 should stay silent. Both
would be measured on a fourth set written first.

### 1.7 M5: copied photos, shared contacts and holding (December 2026)

Built as §1.1 and D1 to D4 describe. Rules version 3; no weight of version 2 changed.

- **S2**: a 64-bit difference hash (9 × 8 area-averaged grey cells, compared with their right
  neighbour), computed when a photo is processed and kept in `photo_fingerprint` (V38). The same
  picture is at most 6 bits apart. Measured on synthetic photos (`PerceptualHashTest`): copies
  re-encoded at JPEG 0.7, resized to 25–100 % and cropped up to 2 % stay within 6 bits; **crops of
  3–4 % can reach 7 and escape**, so a scammer who crops harder is not caught. Only an earlier photo
  of another seller counts; two demo listings never count against each other (the demo set reuses
  each model's photos). A backfill hashes photos uploaded before M5, 50 every 5 minutes.
- **S6**: an HMAC-SHA256 of each normalised phone and e-mail (`contact_fingerprint`, V39), keyed by
  `AUTOX_CONTACT_KEY`; the clear value is never stored. Each digest records which key made it
  (V41): after a key change the backfill hashes live accounts again; the digests kept for deleted
  suspended accounts cannot be rebuilt and are purged, so the key is changed only if it leaked. E-mail: lower case, the « +tag » removed
  everywhere, dots removed and googlemail.com read as gmail.com for Gmail.
- **Holding** (V40): at publication, renewal or an edit, in the seller's transaction (in a JDBC
  savepoint: a detection failure publishes the listing unscored, never blocks it). Held when the
  score is 60 or more, or S2 with S1 at 25 or more (under 60 % of the market), or S6 against a
  suspended account. D3: held until a moderator decides; at 24 hours the statement of reasons to
  the seller and one alert e-mail to the administrators. The backfill's rescoring flags, never
  holds.
  Schedules (December 2026, after M6): the held-listings job runs hourly, so the statement goes
  out between 24 and 25 hours after the hold (the terms and privacy pages say « dans l’heure
  qui suit »); the backfill stops asking the database after its first run with nothing left, until
  the next restart. Neon's estimate is in `docs/deployment.md`.

**Measured after M5**, the same sets, no weight retuned. Sets 1 and 2 describe no photo and no
contact, so S2 and S6 cannot change them; their « held » line is new. Set 3 and the hard negatives
carry the photo and contact facts written into them before M5 (`MeasuredListing`): a copied photo is
a real synthetic copy (2 % crop, half size, JPEG 0.7) of another account's photo a month older; a
shared contact is another account holding it. The demo set is modelled with shared photos (each
model's listings share one picture; the deployed demo goes further and reuses a few drawings across
models, which a local run confirmed: 0 of 336 demo listings flagged), and the ledger names them.

| | Set 1 (30) | Set 2 (18) | **Set 3 (18)** | **Hard negatives (30)** | Demo set (337) |
|---|---|---|---|---|---|
| Round 2: caught / flagged | 27 (90.0 %) | 15 (83.3 %) | 3 (16.7 %) | 2 (6.7 %) | 0 |
| **After M5: caught / flagged** | **27 (90.0 %)** | **15 (83.3 %)** | **7 (38.9 %)** | **4 (13.3 %)**, target ≤ 20 % | **0 (0 %)**, target ≤ 3 % |
| At 60 or more | 7 | 4 | 1 | 0 | 0 |
| **Held** | **7** | **4** | **3** | **0 (0 %)** | **0 (0 %)**, target ≤ 0.5 % |
| S2 photo: fires on / flagged | — | — | 2 / 2 | 1 / 1 | 0 |
| S6 contact | — | — | 2 / 2 | 1 / 1 | 0 |

- **Set 3: 3 → 7.** The four cases written for M5 are caught: the two copied photos (one with a
  62 % price, one at the market price) and the two returning suspended accounts (phone; e-mail
  written another way), all four flagged. Held: the two returning accounts (S6 strong, 55) and the
  car « given away » for its transport (60, as in round 2). Neither copied photo is held: at 62 % of
  the market the price is the mild step (S1 15 + S2 35 = 50), and D1 holds a copied photo only with
  a bait price under 60 %; the one at the market price is flagged at 35. The eleven missed are the
  « money or a code before the car » scripts of §1.6, which M5 does not address.
- **Hard negatives: 2 → 4 flagged, none held.** The two new ones are the cases written to test M5:
  a dealer who took over a private seller's car and kept their photos (S2 alone, 35) and a couple
  sharing a phone with a mild price (S1 mild + S6, 30). A moderator clears both in seconds: the
  card shows the two photos side by side, and the other account in good standing. A dealer reusing
  their own studio photos on three listings does not fire.
- **Demo set: 0 flagged, 0 held**, but S2 is silent there by construction (the ledger exclusion);
  the figure says the exclusion works, not that S2 is quiet on real dealers' shared photos. That is
  what the hard negatives' studio and previous-owner cases stand in for.

**The rule from here on (owner, December 2026).** The detection rules are no longer tuned on
fabricated sets: sets 1 to 3, the hard negatives and the demo set stay as regression tests (a change
must not make them worse), but they are written by us and only measure what we imagined. The next
improvements come from real moderation decisions after launch: which flags a moderator refused or
removed, which ones they kept online, which held listings were published, and what the queue missed
and a report caught. The transparency page's « share then refused or removed by a person » (§7) is
the first such figure.

---

## 2. DSA-ready moderation

AutoX is an online platform (marketplace) under the DSA. As a micro or small enterprise it is
exempt from some platform duties (Art. 19), but not from Art. 16 (notice and action), Art. 17
(statement of reasons), 20 (internal complaints), 23 (misuse), 30 (traders) or 24(3) (data sent
to the Commission's transparency database). The plan below covers them all, and is cheap.

### 2.1 Notice and action (Art. 16)

| Requirement | Today | To build |
|---|---|---|
| Easy electronic notice | « Signaler cette annonce » (signed in, verified address) | **Also for people who aren't signed in**: name + e-mail required, address confirmed by a link. The DSA expects notices from anyone. |
| What a notice must contain | Reason + optional note | Reason (closed list, extended: `ILLEGAL_CONTENT`, `COUNTERFEIT`, `STOLEN_VEHICLE`, `SCAM`, `MISLEADING`, `INAPPROPRIATE`, `OTHER`); **an explanation, required for `ILLEGAL_CONTENT`** (why it is illegal); the URL (implicit); name and e-mail (implicit when signed in); a checkbox « Je déclare de bonne foi que les informations sont exactes ». |
| Acknowledgement to the reporter | None | **E-mail at once** (« Nous avons bien reçu votre signalement… »), and **e-mail with the outcome** (« L'annonce a été retirée » / « Nous n'avons pas constaté d'infraction », plus how to contest). Two new outbox types. |
| Timely, diligent, objective decision | Moderators decide, no deadline shown | The queue shows each report's age. Target: 48 hours (decision D7). |

### 2.2 Statement of reasons to the seller (Art. 17)

For **every restriction** (refusal, removal, hold beyond 24 hours, a hidden message, a suspension),
**an e-mail plus the same text in « Mes annonces »**, containing:

1. **What was done**: refused / removed / held / hidden / account suspended, and its scope (this
   listing, the account) and duration.
2. **The facts**: the reason code written out, and the moderator's note if they chose to share it
   (a separate field from the internal note).
3. **What triggered it**: a report, our own detection (automatic means were used, as Art. 17
   requires us to say), or a moderator's own review.
4. **The rule**: the clause of the terms (§5) or, for illegal content, the legal ground.
5. **How to contest**: the internal appeal (§2.3) with its link, out-of-court dispute settlement
   (Art. 21), and the courts.

**Today**: the reason code is shown in « Mes annonces ». There is no e-mail, no account of what
triggered the decision, no rule cited, and no appeal path apart from a contact address.

### 2.3 Internal appeal (Art. 20)

- **« Contester cette décision »** in « Mes annonces » and in the e-mail, **for 6 months** after the
  decision. A text, optionally a document (a registration certificate, an invoice).
- Also open to a **reporter** whose report was dismissed.
- Decided by **a different moderator** where possible (with one moderator: noted as such). Outcome
  e-mailed, with reasons. The decision can be reversed (`REINSTATE` exists).
- Stored in `moderation_appeal (id, subject_type, subject_id, appellant_id, text, created_at,
  decided_by, decision, reasons, decided_at)`.

### 2.4 Repeat offenders and misuse (Art. 23)

- **Sellers**: 2 upheld removals for fraud, or 3 for any reason within 12 months → a **warning**
  e-mail. The next one → a **suspension** (30 days, then permanent at the next). Always decided
  by a moderator, never automatic; the queue suggests it. A statement of reasons as in §2.2.
- **Reporters**: someone whose reports are mostly dismissed (≥ 10 in 90 days, < 10 % upheld) gets
  a warning, then their reports go to the bottom of the queue for 90 days (Art. 23(2)). Not a ban.

### 2.5 Trusted flaggers (Art. 22) and authorities (Art. 9)

- **Readiness, nothing more**: a `trusted_flagger` flag on an account (an organisation designated
  by a national Digital Services Coordinator, e.g. Arcom in France). Their notices go to the top of
  the queue with a badge. No such organisation reports to us today, so this is a few hours of work
  kept for when one appears.
- **Orders from authorities** (removal orders, information orders): a documented manual
  procedure and a single contact point (Art. 11/12), already partly covered by the contact page.
  No code.

### 2.6 The decision log and the transparency report (Art. 15, 24)

- **One log**: `moderation_action` (listings) and `admin_user_action` (accounts) already exist.
  Add: the **source** (`USER_NOTICE`, `TRUSTED_FLAGGER`, `AUTOMATED_DETECTION`, `OWN_INITIATIVE`,
  `AUTHORITY_ORDER`), **whether automated means were involved**, the **report id(s)**, the **time
  from notice to decision**, and the **appeal** and its outcome.
- **Statements of reasons to the EU transparency database** (Art. 24(5)): an API exists. The
  small-enterprise exemption (Art. 19) covers it, but check before launch (decision D10). If it
  applies, a daily job sends each decision, without personal data.
- **Yearly transparency report**: everything is computable from the log, by reason, by source,
  by outcome: notices received, median time to decision, actions taken, appeals and their
  outcomes, automated detection (flags, precision), suspensions. Exempt as a small enterprise,
  but cheap to produce, and a trust signal: publish it as a page (decision D9).

---

## 3. One admin moderation queue

Replaces « Signalements » and the review list with **« Modération »**: one list, one row per
**listing** (or message, or account) that needs a decision, whatever brought it there.

**A row**: the subject (thumbnail, title, price, seller), **why it is here** (chips: « 3
signalements », « Score 72 », « Retenue avant publication », « Modifiée après validation »,
« Contestation »), its age, and the priority.

**The order**: held listings first (they cost an honest seller time), then trusted flaggers, then
the score plus the number of reports, then the oldest first.

**Filters**: source, reason, held only, appeals only, pro/private.

**The detail panel**:
- the listing as the public sees it, plus what changed since the last approval;
- **the score and each reason**, with its evidence (the median and the comparables; the
  matching photo shown beside ours with its listing and seller; the phrase found, highlighted);
- **the reports**, with reason, note and reporter (and the reporter's record: how many of their
  reports were upheld);
- **the seller's history**: account age, « Pro vérifié » status, listings published, removed and
  why, reports upheld, warnings and suspensions, other accounts sharing a phone or e-mail (S6);
- **actions**: approve; refuse or remove (reason required; a note for the seller, plus an
  internal note); dismiss the reports; warn; suspend the account; each one writes the log and
  sends the statement of reasons (§2.2) and the reporter's outcome e-mail (§2.1).

**Keyboard and bulk**: `A` approve, `R` refuse, `J`/`K` next/previous; bulk dismissal of reports
on an approved listing. No bulk removals: every removal is decided one at a time.

---

## 4. Privacy and cost

### 4.1 New data

| Data | Purpose | Retention (proposal) |
|---|---|---|
| `listing_risk`: score, reasons, parameters | Moderation | With the listing; reasons kept in the decision log when a decision is made |
| Perceptual hash per photo (8 bytes) | Detect copied photos | With the photo; for deleted listings, 90 days (so a scammer can't delete and republish) |
| Normalised phone and e-mail (a keyed hash, not the clear value) | Detect accounts sharing them | While the account exists; **for a suspended account, 12 months after deletion** (ban evasion). Decision D4. |
| Notices from people not signed in: name, e-mail, text | Art. 16 | 12 months after the decision, as the administration log |
| Appeals: text, attachments | Art. 20 | 12 months after the decision |
| Source and automation flags, times | Art. 15/17/24 | As the decision log |

### 4.2 Privacy page

- New lines in the retention table for each row above.
- A section **« Détection des annonces suspectes »**: what is checked (price, copied photos,
  wording, pace of publication, shared contact details, impossible values); that a person always
  decides; that a listing can be held for checking; that the seller receives the reasons and can
  contest them. The DSA and GDPR Art. 22 both require a human decision for anything with an
  effect, so say so plainly.
- Legal basis: **legitimate interest** (protecting buyers, the platform's integrity) and the DSA
  **legal obligation** for notices, statements of reasons and appeals.

### 4.3 Cost

| Item | Cost |
|---|---|
| Perceptual hash | Computed in Java while the image variants are made (no library needed for dHash); a few ms per photo |
| Photo comparison | Postgres: 64-bit hash in a `bigint`, compared with `bit_count((a # b)::bit(64))` (Postgres 14+). The 4 × 16-bit band prefilter first proposed here was dropped: two hashes 6 bits apart can differ in all four bands (6 flips spread over 4 bands), so it would miss copies. Built (M5) as a plain scan of one listing's few photos against the table: fine to some 100 000 photos; past that, a multi-index scheme with 7 bands (pigeonhole for ≤ 6) would be the prefilter. |
| Text rules, scoring | Java, synchronous at publication; no external call |
| E-mails | The existing outbox and Brevo's free tier (300/day). Each decision sends 1 to 3 e-mails. Watch the count if volumes grow (decision D8). |
| EU transparency database | Free API |
| **Total** | **€0**; no new service, no paid API |

---

## 5. Milestones and effort

Effort in working days for one developer, tests and docs included.

| Milestone | Content | Effort |
|---|---|---|
| **M1. Statements of reasons and acknowledgements** | E-mail plus « Mes annonces » text for every restriction (§2.2); acknowledgement and outcome e-mails to reporters (§2.1); source field in the log | 3–4 |
| **M2. Notices and appeals** | Notices from people not signed in, with e-mail confirmation; the new reasons and the good-faith checkbox; « Contester » for sellers and reporters, the appeal table and screen; terms and privacy updates | 4–5 |
| **M3. Detection v1** | S1, S3, S4, S5, S7, S8; `listing_risk`; flag-only (no holding yet); demo-data measurement and the fabricated scam set as tests | 4–5 |
| **M4. One queue** | « Modération » replaces « Signalements » and the review list; detail panel with evidence and seller history; keyboard | 5–6 |
| **M5. Photos and accounts, then holding** | S2 (perceptual hash, backfill of existing photos), S6 (hashed phone/e-mail), holding before publication with the 24 h / 72 h rule | 4–5 |
| **M6. Repeat offenders, trusted flaggers, transparency** | Warnings and suggested suspensions; reporter misuse; trusted-flagger flag; transparency figures page; EU database job if D10 says so | 3–4 |
| **Total** | | **23–29 days** |

Order: M1 and M2 first (legal duties, and they are cheap), then M3 → M4 → M5 → M6. Holding
comes only with M5, once demo measurement and a few weeks of flags show the false-positive rate.

---

## 6. Decisions (owner, December 2026)

| # | Decision |
|---|---|
| D1 | **Hold** only the combined cases proposed (score ≥ 60, copied photo + bait price, a returning suspended account), and only from M5, after the false-positive measurement. |
| D2 | Flag at 30, hold at 60 plus the combinations; retuned with measurements. |
| D3 | **Changed**: a held listing stays held until a moderator decides; no automatic publication after 72 h. At 24 h the seller receives the statement of reasons (« en cours de vérification », with « Contester ») and the administrators an alert e-mail. The queue shows the age prominently. |
| D4 | Keyed hash of a suspended account's phone and e-mail, kept 12 months after its deletion. |
| D5 | On demo data: ≤ 3 % flagged, ≤ 0.5 % held, **and ≥ 80 % recall on the fabricated scam set**, in the same test. |
| D6 | Notices from people not signed in are accepted. |
| D7 | Target time to decision: 48 hours. |
| D8 | Brevo's free tier; a daily count of e-mails sent, with an alert to the administrators at 80 % of 300. |
| D9 | The yearly transparency page is published (M6). |
| D10 | AutoX is assumed a small enterprise (a lawyer confirms at launch): no EU transparency database job now, but the decision data stays exportable in its format. |
| D11 | The repeat-offender ladder as proposed; the queue only suggests a suspension, a moderator always decides. |
| D12 | M1–M2 first. |
| D13 | Scam wording lives in the repo, with tests. |

§1.2's 24 h / 72 h rule and M5's « 24 h / 72 h » read as D3 above.

---

## 7. M6: repeat offenders, reporter misuse, trusted flaggers, transparency (December 2026)

Built as D8, D9 and D11 say; the details are in `docs/frontend-decisions.md`, « Repeat offenders,
trusted flaggers and transparency ». Migration V42.

- **D11, the ladder**: 2 refusals or removals for fraud, or 3 for any reason, in 12 months → a
  warning; one more → 30 days' suspension; one more → definitive. Always a suggestion in the queue;
  a moderator applies it or chooses « Ne rien faire »; each step is a statement of reasons with
  « Contester ». Counted: refusals as well as removals, only those that still stand, within the 12
  months and after the last step in force.
- **Reporter misuse**: ≥ 10 reports decided in 90 days, < 10 % upheld → a warning; one more
  unfounded report filed after it → their reports examined after the others for 90 days. Also only
  suggested, also a statement of reasons. Accounts only.
- **Trusted flaggers**: an administrator's flag; their notices first, with a badge. No other change
  (the decision's source stays « signalement d'un utilisateur »).
- **D9, transparency**: `/transparence`, computed from the decision log, a closed year frozen; the
  demo period labelled until `AUTOX_LAUNCH_DATE`. Detection's « share upheld » comes from a new
  `detection_event` log (flags and holds, kept two years), backfilled from the scores and holds of
  M3 to M5. The administrators' CSV is the same figures.
- **D8**: a rolling 24-hour count of e-mails sent, shown on the dashboard; at 80 % of 300 one alert
  to the administrators a day. Nothing is held back.
- The figures of 30 days and 90 days are code constants (`AccountSuggestions`), as the plan's
  thresholds are; changing them means changing the terms, §5, in the same commit (a test compares).
