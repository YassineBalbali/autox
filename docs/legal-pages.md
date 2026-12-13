# The footer's pages

The pages linked from the footer live in `frontend/src/app/features/info/`, one component each,
all inside `InfoPage` (title, introduction, and for the four legal ones the revision date, the
note "Ce texte n'est pas un avis juridique." and links to the others).

| Path | Page |
|---|---|
| `/mentions-legales` | Mentions légales |
| `/conditions-generales` | Conditions générales d'utilisation |
| `/confidentialite` | Politique de confidentialité |
| `/cookies` | Cookies |
| `/a-propos` | Qui sommes-nous |
| `/comment-ca-marche` | Comment ça marche |
| `/pro` | Espace professionnel |
| `/aide` | Centre d'aide |
| `/conseils-achat`, `/conseils-vente` | Conseils pour acheter, pour vendre |
| `/signalement` | Signaler une annonce: where the button is, what happens next |
| `/compte-supprime` | Where deleting an account leads (not in the footer) |

"Nous contacter" and "Presse" were removed from the footer: there is no contact form and no
press.

## The help pages' text is data

The seven pages from `/a-propos` to `/signalement` in the table (all but the four legal pages and
`/compte-supprime`) take their text from **`frontend/content/help.fr.json`**: pages, sections
(each with a stable `id`) and blocks (`p`, `ul`, `ol`). One component, `GuidePage`
(`features/info/guide-page.ts`), renders any of them inside `InfoPage`. Each page's component is
a one-line wrapper that names its page, so the routes and the specs are unchanged. The file is
also what the assistant searches (`docs/assistant-plan.md`, A1). The API's image is built from
`backend/` alone, so the API keeps a copy at `backend/src/main/resources/assistant/help.fr.json`.

Markup inside a text:

- `[words](/path)` is a link to a site path, the same notation as `labels.fr.json`, read by the
  same `linkedSegments`;
- `**words**` is bold, and may contain a link;
- `{contact}` is the contact address, or its placeholder while `CONTACT_EMAIL` is `null`.

To change a help page, edit the JSON, then copy it over the API's copy. `guide.spec.ts` fails on
a link to a path the router doesn't have, on unclosed markup, or on a duplicate section id. The
backend's `HelpContentCopyTest` fails when the two files differ. Its workflow watches the frontend
file for that reason, so on `main` an edit to the help text also redeploys the API. The legal pages stay as templates: the
assistant links to them and never quotes them.

The move changed nothing on screen. Each page's HTML, rendered before and after and normalised,
was identical, apart from two invisible details: the static `routerlink` attribute Angular used to
reflect, and one bold run with a link inside that is now two adjacent `<strong>` elements.

## To fill in

- **The contact address**: `CONTACT_EMAIL` in `features/info/info-page.ts`. While it is `null`,
  every page shows a highlighted `[adresse de contact à compléter]`. The spec asserts that it is
  `null`; change both together.
- **`LAST_REVISED`** in the same file, whenever a legal text changes.

## Where the facts come from

The privacy and cookies pages describe the code, and have to change with it:

| On the page | In the code |
|---|---|
| Sessions: 90 days, deleted 30 days after expiry | `autox.auth.refresh-token-ttl`; `AuthMaintenanceSweeper.AUDIT_RETENTION` |
| Verification and reset links: 24 hours, 30 minutes, deleted 30 days after | `application.yml`; `AuthMaintenanceSweeper` |
| E-mails sent: 90 days | `AuthMaintenanceSweeper.OUTBOX_RETENTION` |
| Anti-abuse counters: 24 hours after the last attempt | `login-throttle.reset-after`; `ThrottleCounters.deleteOlderThan` |
| Search filter counts: 200 days | `AuthMaintenanceSweeper` |
| Listings online 60 days; a deleted one erased with its photos 30 days later | `autox.listing.expiry-days`; `DataRetentionSweeper.DELETED_LISTINGS` |
| Conversations erased a year after their last message, not under an open report | `DataRetentionSweeper.CONVERSATIONS` |
| What deleting an account erases and keeps | `AccountDeletionService` |
| « Pro vérifié » decisions: while the account exists, then 6 months after its deletion | `DataRetentionSweeper.PRO_DECISIONS_AFTER_DELETION`; the trigger on `pro_verification_decision` (V34) |
| Statements of reasons: a year after the decision, or with the account | `DataRetentionSweeper.STATEMENTS`; `AccountDeletionService` (`statement_of_reasons`, V35) |
| Terms, the paragraph on statements (`data-terms="statements"`) and the anchors `#interdits`, `#moderation` the e-mails link to | `terms-page.ts`; `Statements`, `ReportNotices` |
| Notices without an account: unconfirmed 24 hours, confirmed a year after the decision (`data-retention="notices"`) | `ListingReportService.NOTICE_LINK_VALIDITY`; `DataRetentionSweeper.NOTICES` (`pending_notice`, `listing_report.reporter_email`, V36) |
| Appeals: a year after the answer, or with the account (`data-retention="appeals"`) | `DataRetentionSweeper.APPEALS`; `AccountDeletionService` (`moderation_appeal`, V36) |
| Terms 5: reporting without an account, good faith; contesting once within 6 months, before someone else, and what undoing does (`data-terms="appeals"`) | `ListingReportService`, `Appeals` (who may decide, the undo per restriction) |
| Detection of suspicious listings (`/confidentialite#detection`, `data-detection`): the six things read, a person always decides, the score changes only the queue's order, nothing leaves AutoX, legitimate interest; kept until the next scoring, erased with the listing (`data-retention="detection"`) | `ListingRiskScorer` (S1, S3, S4, S5, S7, S8; flag only, no hold); `listing_risk` (V37, `ON DELETE CASCADE`); `ListingRisks.forget` at the seller's delete |
| Photo metadata removed | `ListingImageService.rewriteStoredOriginal` |
| Text of the smart search sent to Groq, not stored | `GroqSearchInterpreter`; `InterpretUsage` counts only |
| The assistant (`/confidentialite#assistant`): what is sent to Groq (the message, the last four, each listing's catalogue make and model, year, mileage, price or monthly rent, fuel, gearbox and damage flag, the last search's criteria, the car described, the rules; no seller text), contact details removed first, no conversation stored, daily counts, hourly tokens erased after 48 hours, Groq in the US with Zero Data Retention | `AssistantPrompt.user`; `ContactMask`; `AssistantUsage` (`assistant_usage`, `assistant_token_hour`); the web's `Assistant` service holds the conversation in memory; ZDR is a setting of the Groq account, checked 29 November 2026 |
| Terms, 8: the assistant's answers are indicative | `terms-page.ts` |
| Brevo records clicks | Brevo's default link tracking; `BrevoEmailSender` does not turn it off |
| The five `localStorage` keys | exported from the modules that write them; `info-pages.spec.ts` checks the cookies page lists exactly those |

The hosts' legal details were taken from their own legal pages in November 2026. What is still
missing is W15 in `docs/weaknesses.md`.

## Deletion, export, retention, reports

**Deleting an account** (Mon compte → Mes données, `POST /api/v1/me/deletion` with the password).
`AccountDeletionService` deletes the listings with their photos in storage, the saved searches,
sessions, pending links, company profile, anti-abuse counters, and the e-mails sent to the
address, then queues one last e-mail to it (`ACCOUNT_DELETED`, through the outbox).

- **The account's row stays, as a tombstone**: status DELETED, display name "Compte supprimé",
  an address at `deleted.autox.invalid`, no names, no phone, a random password. Conversations,
  moderation decisions and the administration log refer to users by id; a tombstone keeps those
  readable with nobody behind them, where deleting the row would have meant rewriting every
  foreign key to it.
- **Messages: the text is erased, the message stays.** The other party keeps the conversation
  and its order, and their own side of it. The deleted person's words are theirs, and messages
  are where people write a phone number or an address, so they go. A message under an open
  report keeps its text until a moderator decides; the daily sweep erases it then. The message
  trigger allows this one change.
- **Records kept without personal data**: a moderation decision outlives its listing without its
  note; the administration log loses the addresses and a suspension's reason (its trigger allows
  only clearing those).
- **« Pro vérifié » decisions** (`pro_verification_decision`) outlive the account by six months
  (owner's decision, December 2026: DSA Art. 30, traceability of traders), then the retention job
  deletes them. They name the company and its SIRET, nothing about the person. Decisions an administrator made keep the decision and lose the
  administrator's address when that administrator's account is deleted. Both are the only changes
  the table's trigger allows.
- **Signed out at once**: the refresh tokens are deleted, and the access token still in hand is
  refused from the next request (401 `INVALID_TOKEN`): `CurrentAdminAuthenticationConverter` reads
  the account's row on every authenticated request, and a deleted or missing account ends there.
- **Who cannot**: a demo account (the seed removes those) and the last administrator able to
  sign in (409 `LAST_ADMIN`, the same row locks as the admin actions).

**The export** (`GET /api/v1/me/export`, three an hour): account and company, listings with their
photos (links valid six hours) and price history, conversations (the other party by display name;
a message they wrote and a moderator hid, without its text), saved searches, sessions, and the
moderation decisions that concern the person (`moderationDecisions`: the statements of reasons as
sent), and the person's appeals (`appeals`).

**Statements of reasons** (`statement_of_reasons`, V35) are deleted with the account, and a year
after the decision by the retention job (owner's decision, December 2026: long enough for the
6-month contest period and an appeal after it). The decision itself stays in `moderation_action`.

**Retention**, `DataRetentionSweeper`, once a day at 4:20 Paris time
(`AUTOX_SCHEDULE_DATA_RETENTION` to change it; optional): listings deleted more than 30 days ago,
with their photos; conversations whose last message is more than a year old, unless a message in
them is under an open report; the text of deleted accounts' messages once no open report holds it;
administration log entries (`admin_user_action`) more than a year old. Since V27 the log's trigger
allows a delete only for an entry over 365 days old, so the bound holds whatever asks.
« Pro vérifié » decisions of accounts deleted more than six months ago (calendar months, UTC);
since V34 that table's trigger allows a delete only then, or once the account row itself is gone. Moderation
decisions on listings are not swept: they keep no personal data.
A conversation now outlives its listing (`listing_id` set to null), and so does a moderation
decision.

**Listing reports**: `POST /api/v1/listings/{id}/report`, signed in with a verified address, not
one's own listing, a listing the public can see; once per person and listing (409
`LISTING_ALREADY_REPORTED`), five an hour. Moderators see them above the message reports on
Signalements, and dismiss them or take the listing down (a `REMOVE` decision with the report's
reason). Either closes every open report on that listing. The admin badge and the dashboard count
both kinds.
