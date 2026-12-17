# Frontend scaffold and API layer — decisions

The first frontend session: an Angular workspace, a generated API client, and the auth,
error and style plumbing the screens will sit on. **No screens.**

## What was built

```
frontend/
  openapi.json                     the committed API contract (generated FROM, reviewed)
  openapi-generator.config.json    generator options, commented
  openapitools.json                pins the generator to 7.26.0
  scripts/fetch-openapi.mjs        refreshes the snapshot from a running backend
  src/
    environments/                  apiBaseUrl per configuration
    styles/_tokens.scss            colour, spacing, type scale
    styles/_base.scss              mobile-first base styles
    app/core/
      api/
        generated/                 GENERATED, gitignored, 85 files
        index.ts                   the only import path the app uses
        api.providers.ts           BASE_PATH, token store, session rehydration
      auth/
        token-store.ts             interface + localStorage implementation
        auth.service.ts            session state, single in-flight refresh
        auth.interceptor.ts        bearer header, 401 renewal
        auth.guard.ts              authGuard, roleGuard(...)
        auth.routes.ts             the route names the plumbing shares
      errors/
        api-error.ts               narrowing, transport-failure detection
        error-messages.fr.ts       Record<ErrorCode, string> — exhaustive
        error-message.service.ts   code + field -> French
```

Angular **22.2.2**, standalone throughout, zoneless (the v22 default), Vitest for tests.
25 frontend tests. Production bundle 281 kB / 72 kB gzipped.

The tests are weighted at the two places a mistake is expensive and invisible: the shared
401 refresh, and whether `appConfig`'s own provider graph resolves — every other test
builds its own `TestBed`, so without that one a missing provider would first surface as a
blank page in a browser.

---

## 1. Generation, and the three spec bugs it exposed

The client is generated with `@openapitools/openapi-generator-cli` 7.26.0,
`typescript-angular` generator, from the **committed `openapi.json` snapshot** rather than
from a live `/v3/api-docs`. Generation runs as a `pre` script on `build`, `start`, `test`
and `lint`, so a fresh clone cannot compile against a missing client — verified by deleting
the directory and running `npm run build`.

**Why a snapshot and not the live endpoint:** CI has no backend to ask, a developer should
be able to build offline, and a commit should record which contract it was built against.
The cost is that it can go stale, so `OpenApiSnapshotTest` on the backend compares the
committed file against the live document and fails the backend build naming the fix. The
backend workflow therefore watches `frontend/openapi.json` as one of its trigger paths.

**Why this generator, given it needs a JVM:** it is the canonical and best-supported path
to Angular `HttpClient` services, and Java is already a first-class dependency of this
repository. The frontend CI job gains a `setup-java` step; that is the whole cost.

### The requirement did not hold until the spec was fixed

Generating the client is only worth doing if the generated types are the real contract.
Three things in the published document meant they were not.

**Every enum was inline and duplicated.** `ListingStatus` appeared as an anonymous
`type: string, enum: [...]` on both `ListingSummary.status` and `ListingResponse.status`,
so the generator would have produced `ListingSummary.StatusEnum` and
`ListingResponse.StatusEnum` — two unrelated types for one backend enum, no canonical
`ListingStatus` to import, and no `ErrorCode` to key a message table on. That is exactly
the drift the task set out to prevent. Fixed with `@Schema(enumAsRef = true)` on the 18
published enums; the document went from 38 schemas and 0 named enums to 57 schemas and 17.

**The error contract was not in the document at all.** Errors are built at runtime as
`ProblemDetail` with members attached through `setProperty` — the right runtime
representation, and invisible to a schema generator. So 33 operations were described and
not one of their failure modes: a generated client had no error type, and `ErrorCode` never
reached the spec, meaning the one contract a client depends on most was the one thing it
would have had to hand-write. Fixed with `ApiErrorResponse`, a documentation-only record,
plus an `OpenApiCustomizer` that attaches it as the `default` response on every operation.
Because it is a parallel description that can drift, `ErrorContractIntegrationTest` now
compares its members against the members real error responses carry, in both directions.

**Eleven validation predicates were published as request fields.** `@AssertTrue` cross-field
constraints are bean properties as far as a schema generator is concerned, so
`isCompanyNamePresentForPro()` became a writable boolean named `companyNamePresentForPro`
on `RegisterRequest`, with four more on `UpdateListingRequest` and five on
`CreateListingRequest`. Harmless to the server, which ignores them on input; not harmless
in a generated client, where they look like fields a caller should set. Fixed with
`@Schema(hidden = true)`, with a test that fails if the pattern returns.

**One nondeterminism, found by the snapshot test itself.** springdoc derives the `servers`
entry from the host and port of whoever fetched the document, so the same application
described itself differently to a developer on `:8081`, to a MockMvc test, and to a browser
behind a proxy — and no committed snapshot could ever match. Pinned to a single relative
`/`, which is also the honest answer for a same-origin deployment.

### One enum is deliberately not generated

`ImageVariantType` is a **map key** — `ImageResponse.variants` is
`Map<ImageVariantType, VariantView>` — and neither OpenAPI nor any generator can constrain
object keys to an enum. So `variants` is typed `{ [key: string]: VariantView }`, and the
three keys (`THUMBNAIL`, `CARD`, `FULL`) are the one vocabulary a client must know by name.
They are available at runtime from `GET /api/v1/reference/enums`.

Nothing needs it yet. When the gallery is built, the clean fix is an API shape change —
`variants` as a list of `{type, url, width, height}` — which would put the enum in the spec
and make the entries self-describing. **Worth deciding then; it is a response-shape change
and not one to make unilaterally.**

### Response fields are all optional, and that is springdoc being correct

Every field of every generated *response* model is `field?: T`, because springdoc infers
`required` from Bean Validation annotations and responses rightly carry none. Request models
are correct — `RegisterRequest.email` is `string`, not `string | undefined` — because the
request DTOs do have `@NotBlank`.

Rather than spread `?.` and `!` through the application, the invariant is asserted **once,
at the boundary**: `AuthService.adopt` throws if a token or user is missing. A server that
stops sending an access token deserves a loud failure, not a silent `undefined`.

---

## 2. The 401 interceptor: one refresh, shared

**The single in-flight refresh is a correctness requirement, not an optimisation.** The API
rotates refresh tokens on every use and treats a replayed one as theft: it revokes the
entire token family and every session descended from that login. So two concurrent
refreshes do not waste a round trip — one succeeds and the other signs the user out of all
their devices.

`AuthService.refresh()` therefore memoises the call:

```ts
this.refreshInFlight ??= this.api.refresh(...).pipe(
  map(...),
  finalize(() => { this.refreshInFlight = null; }),   // before the multicast
  shareReplay({ bufferSize: 1, refCount: false }),
);
```

`finalize` sits **before** `shareReplay`, so the slot is released when the call settles
rather than when the last subscriber leaves; `refCount: false` so a component unsubscribing
cannot cancel a refresh the rest of the application is waiting on. Three requests that 401
together produce exactly one call to `/auth/refresh`; a request that 401s after it finished
starts a new one. Both are tested.

Other decisions in the 401 path:

- **The retry uses `next(...)`**, which continues down the remaining chain rather than
  re-entering the interceptor — so a second 401 on the replay surfaces to the caller
  instead of starting another refresh. One renewal per request, by construction.
- **A 403 is not renewed.** The token is valid and the account may not do this; renewing
  would produce an identical 403 and a wasted round trip.
- **The auth endpoints are skipped twice over**: by an `HttpContextToken` that
  `AuthService` sets on its own calls, and by a path list. Two of them answer 401 in normal
  use — a wrong password at `/auth/login`, a spent token at `/auth/refresh` — and treating
  either as "renew and retry" is how the loop that revokes the token family starts.
- **A failed refresh clears the session and redirects**, carrying the current URL in a
  `suivant` query parameter. The sign-in screen must treat that value as untrusted: it
  comes from the address bar, so only same-origin paths are safe to navigate to. Noted in
  `auth.routes.ts` beside the constant.

## 3. Token storage

`localStorage`, behind a `TokenStore` interface and an injection token so it can be swapped.

The honest version of the trade-off is written out in `token-store.ts`: **the refresh token
is a 90-day credential in JavaScript-readable storage**, so XSS here is a durable account
takeover rather than a session hijack. It is still the best available option — in-memory
would log users out on every reload, against a brief that requires month-long sessions;
`sessionStorage` has identical exposure and loses the session anyway; an http-only cookie is
genuinely safer and would mean putting a backend-for-frontend in front of a deliberately
stateless, header-based API. So the mitigation is to not have XSS: a strict CSP at the edge,
no `innerHTML` with server data, Angular's sanitiser left on.

Reads are defensive — storage can throw in Safari private mode, and the stored shape is
validated before it is trusted rather than crashing the bootstrap on a release that changed
it.

## 4. Guards

`authGuard` requires a session; `roleGuard(...roles)` requires one of the roles.

**The role is not read from the JWT.** A JWT payload is base64, not a secret: a user can
rewrite `"role":"ADMIN"` in their own storage in seconds. Every call behind the guard would
still fail at the API, so nothing is exposed — but the result is a screen full of 403s
instead of an honest refusal, and it invites the belief that the client enforces something.
So the role comes from `GET /api/v1/me`, fetched once per application load. That is a round
trip on the first guarded navigation after a reload, which is the right price.

Guards are a courtesy to the user, never a security boundary. The comment says so, because
the next person to add one needs to know it.

## 5. Error messages

`ERROR_MESSAGES_FR` is typed `Record<ErrorCode, string>` against the **generated** enum, so
when the backend adds an error code **this file stops compiling** until someone writes the
French. That compile error is the point; the alternative is a lookup that silently misses
and shows the user the fallback, or worse, the API's English `detail`.

The API's `detail` and `message` are never shown. They are English developer text and the
document says their wording is not a contract. A test asserts no French message contains
the English words a copied `detail` would carry.

**Not in an Angular i18n XLIFF file**, and that split is deliberate: Angular i18n is a
build-time mechanism for template text, while this is a runtime lookup keyed on a value
that arrives over the network. Routing it through `$localize` would work but would scatter
the table across extraction files and lose the exhaustive `Record` type, which is the part
earning its keep. A second locale makes this one file per locale; the shape does not change.

### The weak point, and it is a contract limitation

Validation failures arrive as `{field, message}` where `message` is untranslated developer
text whose wording is explicitly not a contract. So it can be neither shown nor matched on,
and what reaches the client is "this field is wrong" with nothing about *why*.

The layer therefore maps `field` to a French **label** and leaves the explanation to the
form's own client-side rules — which is the correct architecture anyway: client-side
validation produces the user-facing text, and the server's `errors[]` tells you which
fields to mark.

**The better fix belongs in the API:** a machine-readable constraint per violation,
`{field: "email", constraint: "EMAIL"}`, would let the client say exactly what is wrong in
the user's language. Worth raising when the forms are built.

## 6. i18n

Angular's built-in i18n, with **`sourceLocale: "fr"`** — templates are authored in French
and there is nothing to translate, which is the simplest correct setup for one locale.
`@angular/localize` is installed and `i18n` markers are in place (the skip link carries
one), so a second locale is a `locales` entry and a translation file rather than a refactor.
`npm run i18n:extract` is wired for that day.

`fr` and not `fr-FR`: Angular ships locale data for `fr` (which *is* France French) and
warned on every build about falling back from `fr-FR`. Build noise trains people to ignore
warnings. Note that the API's account `locale` is `fr-FR` — a different thing, stored on the
account, not Angular's formatting locale.

## 7. Styles

Two partials. `_tokens.scss` declares the vocabulary as **CSS custom properties** — readable
at runtime, overridable per component and per media query, and a dark theme becomes a second
`:root` block rather than a second build. `_base.scss` applies it to bare HTML.

Mobile-first throughout: every media query is `min-width`, and the base styles *are* the
phone styles. Breakpoints are the one thing that must be Sass variables, because `@media`
cannot read custom properties.

Three decisions worth knowing:

- **`--t-body` is 16px and form controls inherit it.** iOS Safari zooms the viewport when a
  field smaller than 16px is focused, leaving the user on a page they have to pinch back out
  of. 15px looks better and is not an option.
- **Every interactive element is at least 44px**, declared once in the base rather than per
  component, because the one that gets missed is always the small icon button.
- **The focus ring is never removed**, and `prefers-reduced-motion` is respected.
- **A tablet is a touch screen.** "Touch" is the tokens' `touch` mixin: a coarse pointer, or a
  phone width. A 768px tablet keeps the 44px targets, the 16px fields and the footer's full rows;
  the desktop sizes apply only with a mouse (`pointer: fine`), so a desktop is unchanged.
  - **The header between 768 and 1024px:** it holds the logo, five entries, the messages and the
    account in 720px. To fit, the gaps are tighter, the labels stay on one line, the account name
    is capped and ellipsised, and the messages link is an icon (its word is still read out).

The mobile pass of 12 November 2026 checked every page added since the previous one at 360, 390,
430 and 768px, with a script in a real browser: no sideways scroll, nothing past the edge, no
clipped text, 44px targets, 16px fields. `touch-targets.spec.ts` holds the rules in place, since
jsdom lays nothing out.

The scales are deliberately small — seven spacing steps, six text sizes. Twenty of each
guarantees two screens built a month apart will not line up.

## 8. CI

Both workflows are now path-filtered, and `actionlint` validates them.

The backend job watches `backend/**`, **`frontend/openapi.json`** and its own file; the
frontend job watches `frontend/**` and its own. The snapshot path is in the backend's list
because that file is the API contract — a snapshot refreshed without the backend change
behind it must fail the backend's `OpenApiSnapshotTest`.

The frontend job is `npm ci`, generate, lint, build, test. Node is **pinned to 24.22.1**
(the October 2026 security release; 24.20.0 until then) rather than `lts/*`: a runner image rolling forward to a Node major Angular has not
qualified is a red build with no commit behind it. `package.json` now carries the matching
`engines` field.

The build runs the **production** configuration — optimisation, budgets and locale
inlining — because a development build would pass while the thing that ships does not.

---

## Environment note

Angular 22 requires Node `^22.22.3 || ^24.15.0 || >=26`. The machine had 24.11.0, so Node
was upgraded to **24.20.0** (LTS) via winget, with agreement, before scaffolding. Angular 21
would have installed unchanged on 24.11.0 and was offered as the alternative.

## What is deliberately not here

No screens, no components beyond the shell, no forms, no HTTP caching layer, no state
management beyond the auth signals. The route table carries a commented example of each
guard's usage and nothing else.

Also absent, and worth naming:

- **No CSP.** The `localStorage` decision above rests on there being one. It belongs in the
  deployment configuration, not in the bundle.
- **No global error UI.** `ErrorMessageService` produces the sentence; nothing displays it
  yet, because a toast or an inline banner is a screen decision.
- **No HTTP retry or offline handling** beyond distinguishing a transport failure from a
  server error.

## The v1.2 visual refresh, phase 1 (December 2026)

A modern marketplace look for the site, with AutoX's own identity: header, footer, home page,
search results and the shared listing card. Web only, no backend change. Screenshots before and
after, on a desktop (1440 px) and a phone (360 px): `docs/screenshots/refresh-phase1/`.

**Tokens** (`src/styles/_tokens.scss`), still the one vocabulary:

- **Colours:** the ink and the wordmark's "Auto" are the app's near-black `#111111`, the page its
  cool grey `#f4f5f7`. Dark sections have their own tokens (`--c-dark`, `--c-on-dark`,
  `--c-on-dark-soft`).
- **Shapes and type:** radii 20 px (cards, tiles), 24 px (panels, dark sections) and pills. A
  display size with tight tracking for headings, and the eyebrow label.
- **Controls and layout:** a shadow only under the pointer (`--shadow-card-hover`), 44 px pill
  controls, a 64 px sticky header, and `--sticky-top` for the sticky elements under it.

**Shared classes** (`_controls.scss`), modifiers rather than new defaults, so pages not yet
refreshed keep their controls: `.btn--pill`, `.btn--light`, `.input--pill`, `.eyebrow`,
`.section-head`, `.dark-card`.

**Choices made:**

- **No new font.** The self-hosted Barlow Semi Condensed takes the heavy, tight display headings
  well, and a second family would cost a download and a third-party entry. A switch to another
  open-licensed face can still be made with the app.
- **No photo in the hero.** A rounded white block with a soft blue glow. Replaced in December
  2026 by the photo hero: see « The home hero, with its photo » below.
- **The header.** « Vendre » is the bar's filled « + Vendre » button rather than one of its
  entries. A visitor's round account button leads to signing in, and registering is one link
  further, on that page and in the phone's menu.
- **The home page.** The budget, category and make tiles, with their live counts, gave way to
  the panel's body tiles and selects and to the make chips on the selling card. « Pourquoi
  AutoX » went too. The postal code moved to « Plus de critères ».
- **The results page.**
  - Cards are the default view, and always on a phone; the list stays a choice on wider
    screens.
  - Price, year, mileage, market price, fuel and location show at once. The other filters are
    under « Plus de filtres », open by themselves when one of them is set.
- **One card everywhere** (`shared/listing/listing-card.ts`): results, new cars, similar listings
  and the home page's newest listings.

**Found on the way:** the public results page was being taken for a dealer's. The router binds an
absent seller as `undefined`, and the page tested for `null`, so it had no « Créer une alerte » and
its title was an h2. Fixed, and the results spec now binds route inputs as the application does.

**Bundle:**

| | Before | After |
|---|---|---|
| Initial, raw | 649.5 kB | 652.3 kB |
| Initial, transferred | 150.0 kB | 150.9 kB |
| Home page chunk | 19.6 kB | 21.8 kB |

The initial budget warning (600 kB) was already exceeded before.

## The v1.2 visual refresh, phase 2a (December 2026)

Every page not redone in phase 1 now has the same style: the listing page, La Cote, the
professionals, selling (the current flow, restyled only), sign-in and the account pages,
messages, saved searches, market trends, help and legal pages, 404 and the assistant panel; the
back office through the tokens only. Web only, no backend change. Screenshots before and after,
on a desktop (1440 px) and a phone (360 px): `docs/screenshots/refresh-phase2a/`.

**The refreshed shapes are now the defaults** (`_controls.scss`), rather than modifiers. Buttons
and fields are 44 px pills, panels have the 24 px corner and a soft line, panel and page titles
are heavy and tight, tags and row lists are rounded. The small radii grew (6, 12, 16 px), and
`--shadow-raised` is `none`: nothing casts a shadow at rest (one exception since December 2026:
the home hero's search card, below). `.btn--pill` and `.input--pill`
stay as names for the same thing. The back office sets `--h-pill` back to `--h-control`, so its
tables and filter bars keep their density.

**Fields have a border colour of their own**, `--c-field-line` (`#808997`, 3.2:1 on the page
grey and up): WCAG AA asks 3:1 of a control's edge, which the old `#b8c0cc` (1.8:1) and phase 1's
pill border (1.2:1) did not reach. The app's token test lists it as a colour the app sets for
itself.

**Choices made:**

- **La Cote** is a split page: the pitch and then the answer on the left, the form as a card on
  the right with a count of the required fields filled (the gearbox, optional, does not count).
- **Directory cards** keep one link each; the « Voir le professionnel » pill inside it is hidden
  from screen readers, which already have the link's name.
- **The dealer's contact card** has the phone and the website as pill rows. There is no e-mail
  row: a dealer's address is not public, and visitors write through AutoX's messages.
- **The home page's trends card** shows a glimpse of the market overview (listings read, the
  most common fuel, the first three fuels' shares of all listings) and is as tall as La Cote's.
- **The list row** shows the date as the card does (« Publiée hier », « Publiée il y a 3 jours »).
- **There is no favourites page or contact page to restyle**: favourites are the heart on a
  card, kept in the browser, and the site has no contact form.

**Found on the way:** the assistant panel's classes were named `panel*`, like the site's
`.panel`, so the docked panel took the site panel's padding (pushing it off its corner) and its
title the panel heading's capitals. They are `chat*` now.

**Bundle:**

| | Before | After |
|---|---|---|
| Initial, raw | 652.3 kB | 652.8 kB |
| Initial, transferred | 150.9 kB | 150.8 kB |
| All JS and CSS | 1394.8 kB | 1407.3 kB |
| Home page chunk | 21.8 kB | 25.8 kB |
| La Cote chunk | 20.8 kB | 25.3 kB |

## The v1.2 refresh, phase 2b: new features (December 2026)

New features in the refreshed style, web first. No backend change, no switch: nothing calls the
API in a new way. Screenshots on a desktop (1440 px) and a phone (360 px):
`docs/screenshots/refresh-phase2b/`.

**« Mes favoris »** (`/favoris`, header heart and account menu, phone menu). The favourites the
browser keeps (`autox.favourites`, 200 at most, as before) with the shared card. Each entry now
also keeps the listing as it was when saved, so the page can say « Prix en baisse » when the
current price is lower (a sale, same currency) and show a listing that has gone (the API answers
404) as « Annonce indisponible » with « Retirer ». The old list of ids is still read. There is no
batch endpoint, so the page asks for each listing's detail, 24 at a time (« Afficher plus »).

**Comparer** (web and app). A « Comparer » toggle on the cards, the rows and the listing page; up
to 4 listings, kept on the device (`autox.compare`, the app's `shared_preferences`). A dark
« Comparer (n) » bar while there are some. The comparison page is a table: photo, price, price
indicator, year, mileage, energy, gearbox, power, Crit'Air (estimated), body, town, seller and a
monthly estimate (48 months, 5.9 %, no deposit, with the credit warning). The best value of a row
is tinted and marked « Le meilleur »; rows that differ have a blue edge, and « Seulement les
différences » hides the others. Two columns on a phone, swiped a column at a time, the row names
fixed. A listing that has gone is shown greyed, « Indisponible ».

- The toggle sits in the card's foot, not on the photo, where it covered the demo photos' caption.
- In the app, « Tout retirer » is an icon with a tooltip: as a text button it did not fit the app
  bar at 200 % text.

**Vendre in six steps** (web; the app later): Véhicule, Détails, Prix, Photos, Description,
Récapitulatif. The same rules and the same API calls as the four steps before; only where each
field is asked changed.

- The server's draft is still created at the end of « Prix »: a listing needs a price and a place,
  and photos are uploaded to a listing. The title is suggested from the vehicle there and asked
  for at « Description », which saves the title and the description with a PATCH.
- Before the draft exists, what is typed is kept in the browser (`autox.sell-draft`, on the
  cookies page), for the account that typed it only, and removed once the server has the draft or
  with « Recommencer ». A car sent from La Cote takes precedence over it. No server storage.
- Beside the step, the listing as it will look in the results: the shared card built from the
  form (`sell-preview.ts`), with no link, heart, « Comparer » or price indicator. At
  « Récapitulatif », the full preview as before.
- One « Conseil » per step (`STEP_TIPS`).
- The old step names in links, `?etape=offre` and `?etape=apercu`, open « Prix » and
  « Récapitulatif ».

**« Itinéraire »** on the dealer page (web and app). A Google Maps directions link on the web; the
platform's maps app in the app (a `geo:` intent, the web link if nothing answers it). No map, no
key. The destination is the dealer's name, postcode and town: the street address is not public
(a sole trader may have given a home address), so the maps app finds the business by name.

**« Pro vérifié » was not built** in this phase (it came next: see below). Nothing about a
professional was checked then: the SIRET was free text, not checked for format nor against the
INSEE register, and no one approved a professional account. Only the e-mail address was
verified. A badge would have said something untrue.

**Bundle:**

| | Before (2a) | After |
|---|---|---|
| Initial, raw | 652.8 kB | 659.2 kB |
| Initial, transferred | 150.8 kB | 152.0 kB |
| All JS and CSS | 1407.3 kB | 1457.4 kB |
| Favourites page chunk | — | 8.9 kB |
| Comparison page chunk | — | 14.1 kB |
| Selling chunk | — | 78.9 kB |

The initial bundle carries the comparison bar and the card's toggle, which every list shows.

## « Pro vérifié » and the dealer's address (December 2026)

Built after phase 2b, web, app and API. Migration **V33** (`V33__pro_verification.sql`), applied
by Flyway at start-up. Screenshots on a desktop (1440 px) and a phone (360 px):
`docs/screenshots/pro-verifie/`.

**The SIRET is checked when typed** (registration and the company page, France only): 14 digits
and the Luhn check digit. La Poste's establishments (SIREN 356 000 000) do not follow Luhn; theirs
is the sum of the digits being a multiple of 5, except the head office, 356 000 000 00048, which
does follow Luhn. Spaces, dots and dashes are dropped. The company page checks the number only
when it changes, so an account from before keeps saving its other fields. This is input
validation: it gives no badge.

**An administrator approves the account.** A professional starts « Vérification en cours »
(`pro_profile.verification_status` PENDING; the accounts that existed before V33 too).
`/admin/professionnels` (« Professionnels », counted in the side menu) lists the queue, oldest
request first, with the SIRET, the company name, the town and a link to the SIRET on
annuaire-entreprises.data.gouv.fr. « Approuver », or « Refuser » with a reason (1,000 characters
at most). Either way the professional gets an e-mail through the outbox (`PRO_APPROVED`,
`PRO_REJECTED`, with the reason and a link to the company page); demo accounts get none. An
account without a SIRET cannot be approved. A new SIRET or company name after a decision sends
the account back to the queue; the company page warns before saving.

**The badge**, « Pro vérifié par AutoX », only on approved accounts: the dealer page and the
listing's seller card (linked to `/aide`, section « Pro vérifié »), the directory card, result
cards and rows (« Pro vérifié », with « par AutoX » for screen readers). The same in the app. The
API says `verified` on the result card's seller, the listing's seller, the directory card and the
dealer page. The help centre says what it means (the company exists in the public register under
that SIRET and name) and what it does not (the vehicles, the service, the prices).

**Every decision is logged** in `pro_verification_decision`: the administrator, their address,
the date, the decision, the reason, and the SIRET and name decided on. A return to the queue is a
row with no administrator. The table is append-only (a trigger), not the administration log,
which is purged after a year. It is kept while the account exists and six months after its
deletion (owner's decision, DSA Art. 30; V34), then the daily retention job deletes it; an
administrator's deleted account clears their address in it. The user page in the administration
shows the account's history.

**The demo** approves its four dealers at start-up (`DemoData.verifyDealers`), without log rows:
nobody looked them up, and they are invented.

**« Afficher l'adresse de l'établissement »** on the company page (`pro_profile.show_address`,
off by default). When it is on, the dealer page shows the address lines with the postcode and
town, and « Itinéraire » goes there; when it is off, the page shows the town and « Itinéraire »
uses the name and town, as before. The privacy page says so.

- The town on the dealer page can come from the dealer's listings: professionals do not pick a
  place on the company page. An address shown with a town from the listings could disagree with
  it; a postcode and town on the company page would settle it.

## The home hero, with its photo (December 2026)

The owner didn't like the frame inside a frame (the white block around the search card). Now:

- **The road photo, edge to edge** under the header (`home-hero`), 480 to 560 px tall from a
  tablet up (`clamp(30rem, 36vw, 35rem)`, more if the text needs it), 18 rem minimum on a phone.
  It leaves the page container with `margin-inline: calc(50% - 50vw)`; body clips the
  scrollbar's width (`overflow-x: clip`). No horizontal scroll at 360 px (measured).
- **A dark gradient** (`rgb(10 14 22)`): from the left on a wide screen (84 % → 74 % at 55 % →
  30 %, plus a little from the bottom), from the bottom on a phone (82 % → 70 % → 58 %).
- **White text**: eyebrow, headline and intro. The headline's second half is `#d3d9e2`.
- **AA, measured on the lightest pixel** behind each line of text, with the text hidden, at 360,
  768, 1024, 1440 and 1920 px. The lightest is the snow on the peaks. Worst ratios: eyebrow
  7.8:1, headline 8.3:1, its grey half 6.4:1, intro 4.9:1 (at 768). Every line passes 4.5:1,
  not only the 3:1 large text needs. A first, lighter gradient failed on a phone (2.9:1).
- **The search card straddles the bottom edge** from 768 px: 9 rem into the photo, about half its
  height. It is the one card with a shadow at rest (`app-home-finder.raised`); the « Neuf » page's
  card has none now (it had one, invisible on navy). On a phone the card starts 16 px under the
  photo, with no overlap: the photo is short and the card long.
- **The image**: `<picture>`, AVIF then WebP then JPEG, 960/1440/1920 w for the wide band and a
  taller crop at 480/800/1110 w under 768 px (`sizes="100vw"`). `loading="eager"`,
  `fetchpriority="high"`; nothing lazy above the fold. The car's make and plate are pixelated
  (`docs/third-party-assets.md`).
- **Weight of the home page** (production build, gzip, cache off, everything loaded once the page
  settles, demo data): 538 → 622 KB at 1440 × 900 (the 1440 w AVIF, 83 KB); 437 → 472 KB at
  360 × 780, 2× (the 800 w AVIF, 35 KB). Scripts and styles: 209 → 210 KB.

Screenshots, before and after: `docs/screenshots/accueil-hero/`.

## Statements of reasons and acknowledgements: trust & safety M1 (December 2026)

Web, app and API. Migration **V35** (`V35__statements_of_reasons.sql`), applied by Flyway at
start-up. The plan is `docs/trust-safety-plan.md` (§2.1, §2.2; decisions D1–D13 in §6).
Screenshots: `docs/screenshots/moderation-m1/` (the e-mails as the outbox rendered them, the
web at 1440 and 360 px, and `android/` on the Pixel 9 emulator; a local API with the demo data,
nothing in production).

**Every restriction sends a statement of reasons** (DSA Art. 17): a listing refused or removed, a
message hidden, a dealer page hidden, an account suspended. One row in `statement_of_reasons` and
one e-mail (`STATEMENT_OF_REASONS`, through the outbox), with five parts: what was done, why (the
reason and what the moderator wrote to the person), what led to it (a report and its date, or
the team's own review; always « prise par une personne »), the rule (the article of the terms),
and how to contest it (6 months). The texts are stored as sent, so the e-mail, « Mon compte →
Décisions » on the web and « Compte → Décisions de modération » in the app say the same words.
`Statements` writes them; `StatementWording` holds the sentences; `StatementWordingTest` keeps its
labels equal to the web's (`moderation.fr.ts`, `labels.fr.json`).

- **The moderator's form** has a « Message au vendeur » field beside the internal note: the note
  stays internal, the message goes into the statement. A suspension's or a hidden page's reason
  is sent to the person; the admin form says so.
- **Reinstating** marks the statement « Annulée » (`reversed_at`) and sends nothing.
- **« Mes annonces »** links a removed listing to its statement (« Voir la décision et la
  contester »), fetched only when such a listing is on screen.
- **Contesting** in M1 is by writing to the contact address; M2 replaces it with a form.

**Reporters are told** (§2.1): an acknowledgement when a report is received (`REPORT_RECEIVED`),
then the outcome (`REPORT_OUTCOME`): action taken, or no action with how to disagree. Any refusal
or removal of a listing closes all its open reports and tells each reporter, whichever screen the
decision came from (`ReportNotices`).

**The log has a source** (`moderation_action.source`, `notice_received_at`): a user's notice, the
team's own initiative, and the values M3–M6 will use (automated detection, trusted flagger,
authority order).

**Transparency export** (D10): `GET /api/v1/admin/decisions/transparency-export?from=&to=`
(administrators, a year at most) gives the statements in the EU transparency database's fields
(`TransparencyFormat`), without titles or facts. Nothing is sent to the EU.

## Notices and appeals: trust & safety M2 (December 2026)

Web, app and API. Migration **V36** (`V36__notices_and_appeals.sql`), applied by Flyway at
start-up. The plan is `docs/trust-safety-plan.md` (§2.3, §2.4; D6, D11). Screenshots:
`docs/screenshots/moderation-m2/` (the e-mails, the web at 1440 and 360 px, `android/` on the
Pixel 9 emulator; a local API with the demo data, nothing in production).

**Notices without an account** (DSA Art. 16, D6): on the web, « Signaler cette annonce » is open
to a visitor not signed in, who gives a name and an address. The notice waits in `pending_notice`
(the token's hash, 24 hours) until the link e-mailed there (`NOTICE_CONFIRMATION`) is opened:
`/signalement/confirmer?jeton=`, which posts the token, so a mail scanner fetching the link
confirms nothing. Confirmed, it becomes a `listing_report` with `reporter_email`, one per address
and listing, and follows the M1 path (acknowledgement, outcome). Five notices an hour per address
(`NOTICE_IP`). The app keeps reporting to signed-in people.

- **Every listing report declares good faith** (`good_faith`; the checkbox is required on the web
  and in the app). Reports made before V36 read « false » and the admin screen says nothing.
- **Three reasons**: illegal content, counterfeit, stolen vehicle; a note is required for illegal
  content, as for « Autre » (`canSubmitReport`, the shared fixtures).
- **Message reports are unchanged**: no good-faith box, signed in only.

**Appeals** (Art. 20): `moderation_appeal`, one per decision.

- **The person restricted** contests from the decision page (« Mon compte → Décisions », and the
  app's « Décisions de modération »): a text up to 4,000 characters, within the 6 months, once, not
  for a decision already undone. Ten a day per account (`APPEAL`).
- **A reporter whose report was dismissed** contests through « Contester cette décision » in the
  outcome e-mail: `/signalement/contester?jeton=`, no account needed; the token's hash is on the
  report. A report that led to action carries no link.
- **Admin « Contestations »** (`/admin/contestations`, a badge in the menu): oldest first, the
  waiting time first (red after a week), what was decided, by whom, and the appellant's text.
  Reasons are required; they go to the appellant as written (`APPEAL_DECIDED`).
- **Another moderator decides** (`statement_of_reasons.decided_by`, V36). The one who took the
  decision is refused (409) while another administrator exists; alone, they may, and
  `same_moderator` records it. Statements from before V36 have no author: anyone may decide.
- **Reversing undoes**: a removed listing back online, a hidden message shown, a suspended account
  reactivated, a hidden dealer page shown; the statement is marked « Annulée ». A dismissed report
  goes back into the queue.
- **Kept** a year after the answer, then deleted, or with the account; in the data export.

**Admin tab bar**: six entries now, on one row at 360 px (« Signalés », « Comptes » as short
labels); it had wrapped onto two rows since « Professionnels » was added.

**Fixed on the way**: the terms link in the decision page and in the report e-mails pointed to
`/conditions`, which does not exist; it is `/conditions-generales`.


## Detection v1: trust & safety M3 (December 2026)

API and web. Migration **V37** (`V37__listing_risk.sql`), applied by Flyway at start-up. The plan
is `docs/trust-safety-plan.md` §1; the measured figures are in §1.5. Screenshots:
`docs/screenshots/moderation-m3/` (1440 and 360 px; a local API with the demo data and three
fabricated listings, nothing in production).

**The score** (`ListingRiskScorer`): S1, S3, S4, S5, S7, S8 as the plan's table, summed, at most
100, stored in `listing_risk` with its reasons (codes and what they found) and the rules'
`version`. Scored after a listing is published, renewed or edited while published
(`ListingToScore`, `RiskScoring`), in a transaction of its own after the seller's commits: a
failure is logged and the seller never sees it. **Flag only**: a score of 30 or more changes the
queue's order, nothing else; nothing is held (M5).

- **The sentences are written when read** (`RiskWording`), from the stored codes: a better
  sentence applies to every listing already scored. The scam phrase is quoted as the seller
  wrote it, though matched without accents.
- **S5's burst is the seller's**: when it fires, the seller's other listings of the last 24 hours
  are scored again, or only the third listing of a burst would be flagged.
- **S7's « before the model » and « power off the version »** need `vehicle_model.year_from` and a
  version's power; the demo catalogue has neither, so on the demo data only the mileage checks run.

**What the moderator sees**, in the current review list (the unified queue is M4):

- **On the card**, before the listing: « Signalée par la détection : à vérifier », the score, one
  line per reason (code, sentence, weight), when it was computed, and that a person decides.
  Below 30, the reasons found are shown, quieter (« Indices relevés »); nothing when nothing was
  found. The decisions offered are the usual ones.
- **In the list layout**: a « Suspecte · 65 » badge, its reasons in the tooltip.
- **The queue opens « Suspectes d’abord »** (`ModerationSort.RISK`: flagged first, highest score
  first, then the others oldest first); « Plus anciennes d’abord » is still there. A
  « Détection » filter keeps the flagged listings or the others (`?detection=suspectes|autres`,
  API `flagged`).

**Privacy**: a « Détection des annonces suspectes » section and its retention row. A seller's
delete is a soft delete, so the score is erased then (`ListingRisks.forget`), as the page says;
an account's deletion purges the listings and the score with them.

## One moderation queue: trust & safety M4 (December 2026)

API and web. **No migration.** The plan is `docs/trust-safety-plan.md` §3. Screenshots:
`docs/screenshots/moderation-m4/` (1440 and 360 px; a local API with the demo data and the
fabricated accounts and listings, filtered on professionals so no real account shows; nothing in
production).

**« Modération » is one list** (`GET /api/v1/admin/queue`, `ModerationQueue`): a listing online
and not reviewed (or edited since it was accepted), a listing with open reports, a message with
open reports, an appeal not decided. One SQL query unites them, so the order and the paging are
the database's.

- **The order**: the priority, then the oldest. Priority = detection's score + 20 per open report;
  an appeal counts 30 (as a listing just flagged); a reported message 20 per report. Held listings
  and trusted flaggers, first in the plan's order, do not exist yet (M5, M6).
- **The chips** say why a row is here: « 2 signalements », « Score 65 », « À vérifier »,
  « Modifiée après validation », « Message signalé », « Contestation », then the reports' reasons.
  The age is shown, in red past 48 hours (the plan's target for a report).
- **The filters**, in the address: `?source=a-verifier|signalees|suspectes|messages|contestations`,
  `?motif=` (a listing's or a message's report reason), `?vendeur=particulier|pro`. Each source
  shows its count. « Held only » waits for M5.

**The detail panel**, beside the list at 1440, in place of it on a phone (« ← Retour à la file »):

- **A listing**: its open reports, each with reason, note, date and its author with their record
  (« 4 signalements : 3 retenus, 1 classé », in red when under 10 % are upheld over 5 or more);
  the seller's history (account age, role, « Pro vérifié » status, listings published and online,
  refusals and takedowns that still stand by reason, reports on them upheld and dismissed,
  suspensions); then the moderation card as before, with detection's reasons and **the phrase
  found marked in the description** (the risk reason now carries the `phrase` it found).
- **A message**: the conversation around it, the reported message outlined; its reports; its
  author's history.
- **An appeal**: as « Contestations » showed it, with its two answers.

**The decisions** are the existing endpoints', each writing the log and sending the statement of
reasons and the reporters' outcome as before: refuse or take down, reinstate, hide or dismiss a
message, decide an appeal, suspend the account (now offered under the seller's history, with a
reason). One is new, `POST /admin/queue/listings/{id}/keep`: the listing stays — approved if it
awaited review, and every open report on it dismissed, each reporter told with the link to
contest. The card's « Approuver » is that decision in the queue. After a decision the list is
fetched again and the next row opens in the decided one's place. **No bulk action** of any kind.

**Keyboard**: `J`/`K` next and previous row, `A` approve or dismiss the reports, `R` open the
refusal (or takedown) form. Never while typing in a field.

**What it replaced**: « Signalements » (`/admin/moderation/messages`) and « Contestations »
(`/admin/contestations`) are gone from the menu; their addresses open the queue on messages and on
appeals. The review list (« À vérifier ») is the queue; « En ligne » and « Retirées » move to
`/admin/moderation/annonces`, under the same tabs. The menu's badge is the queue's count. The
moderation card now lays itself out by the room it has (a container query), not the window.

**Not in M4**: warnings (M6), « what changed since the last approval » (needs the previous
version kept), the copied photo beside ours (S2, M5), accounts sharing a phone or e-mail (S6, M5),
the reporters' Art. 23 measures (M6; the record is shown, nothing is applied).

## Copied photos, shared contacts and holding: trust & safety M5 (December 2026)

API, web and app. **Migrations V38 to V41.** A new required setting, `AUTOX_CONTACT_KEY`. The plan
is `docs/trust-safety-plan.md` §1.7. Screenshots: `docs/screenshots/moderation-m5/` (1440 and
360 px; a local API with fabricated accounts and listings; nothing in production).

**Two signals**, scored with the others (detection version 3):

- **S2, a copied photo** (+35): a photo another seller uploaded earlier, at most 6 bits apart out of
  64 on a difference hash (`PerceptualHash`, computed when the photo is processed). Never one's own
  photos; never the later of the two; never two demo listings. A listing gone counts for 90 days,
  after which its fingerprints are deleted. The card shows both photos side by side, with the
  other listing and how close they are.
- **S6, a shared phone or e-mail** (+15; +40 when the other account is suspended, or was deleted
  while suspended): only an HMAC of each normalised detail is stored (`contact_fingerprint`); the
  card lists the other accounts, never the detail.

**Holding before publication** (decisions D1 to D3). A listing scoring 60 or more, or with a copied
photo and a price under 60 % of its market, or sharing a contact with a suspended account, is held
when it is published, renewed or edited: `PENDING_REVIEW`, off the site, counted in the seller's
quota. It is never published automatically. The queue puts it first (priority + 1000), with a red
chip « Retenue avant publication · 5 h » and a filter « Retenues » (`?source=retenues`). Approving
publishes it; refusing takes it down, with detection named as what led to the decision. At 24 hours
its seller receives a statement of reasons (« Vérification avant publication », an automated
decision, contestable) and every administrator one e-mail listing the listings that crossed the
line; an appeal upheld publishes it.

**The seller** sees « En cours de vérification » in Mes annonces, a sentence saying what happens
next, and only « Supprimer »; after 24 hours, the link to the statement. **The terms** (§5) and the
**privacy page** say so, with the two new retention rows.

**Backfill**: every 5 minutes, at most 50 photos and 500 accounts are fingerprinted, then (once
none remain) 100 online listings of an older version are scored again. The backfill flags, it never
holds a listing already online.

## Repeat offenders, trusted flaggers and transparency: trust & safety M6 (December 2026)

API, web and app. **Migration V42.** No new required setting; three optional ones
(`AUTOX_LAUNCH_DATE`, `AUTOX_MAIL_DAILY_LIMIT`, and the schedules). The plan is
`docs/trust-safety-plan.md` §7. Screenshots: `docs/screenshots/moderation-m6/` (1440 and 360 px; a
local API with fabricated accounts; nothing in production).

**Suggested, never applied.** The queue computes, from the decision log each time it is read, a step
per account, shown as a row of a new kind (`ACCOUNT`, filter « Comptes », `?source=comptes`). Only
a moderator's « Ne rien faire » is stored (`account_suggestion_dismissal`, a year); it holds until
something new happens (a later refusal, a later unfounded report).

- **The ladder (D11, Art. 23)**: two refusals or removals for fraud, or three for any reason, in 12
  months → « Avertir le compte »; one more after the warning → « Suspendre 30 jours »; one more after
  that → « Suspendre définitivement ». Only decisions that still stand count (reversed on appeal or
  put back: not). Each step is a statement of reasons (`ACCOUNT_WARNED`, `ACCOUNT_SUSPENDED` with its
  end date) with the counted listings as the facts, the moderator's words after them, and
  « Contester ». A 30-day suspension ends by itself (`SuspensionEnds`, hourly), logged as a
  reactivation under the name of the moderator who decided it.
- **Reporter misuse**: at least ten reports decided in 90 days, under one in ten upheld → « Avertir
  sur ses signalements » (`REPORTER_WARNED`); one more report filed after the warning and dismissed →
  « Examiner ses signalements après les autres » (`REPORTS_DEPRIORITISED`, 90 days). Not a ban: the
  reports still reach the queue, with no priority, and a row whose only reports are theirs sits at
  the bottom with a dashed « Priorité basse » chip. People without an account are not counted.
- The statements' source is « détection automatique » (a count found it, a person decided); the
  EU-database export leaves these three restrictions out (they are not in its format).

**Trusted flaggers (Art. 22)**: an administrator sets or removes the flag on the account page (with
an optional note, in the account's history). Their notices are marked when filed, go to the top of
the queue (priority + 500) with a blue « Signaleur de confiance » chip, and the report carries the
badge. Nothing else changes.

**« Transparence »** (`/transparence`, in the footer; D9): yearly figures from the decision log —
notices by reason and source, median time to decision, measures by kind and by what led to them,
appeals and their outcome, detection's flags and holds with the share then refused or removed by a
person (a two-year `detection_event` log, backfilled from M3–M5), and the account steps. Until
`AUTOX_LAUNCH_DATE` every figure is labelled « Période de démonstration »; in the launch year the
figures start on that day. A closed year is frozen at 00:15 on 1 January (`transparency_report`),
before the retention sweep deletes its oldest decisions. The admin dashboard's « Transparence
(CSV) » downloads the current year's figures, built in the browser from the same rows as the page.

**Brevo's allowance (D8)**: the e-mails sent in the last 24 hours against 300 a day, on the
dashboard's « E-mails » panel; at 80 % (240) every administrator gets one alert e-mail, and no other
for 24 hours. Nothing is held back.

**The terms** (§5) carry the two rules word for word (a test compares them with the statements'
« règle appliquée ») and say that trusted flaggers' notices come first; **the privacy page** has the
new rows. The queue's « unreliable reporter » warning now uses the same threshold (ten decided).
