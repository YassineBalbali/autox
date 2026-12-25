# Where AutoX is weakest

An honest assessment, written when the MVP is feature-complete — backend and frontend —
and before any deployment work. It replaces the backend-only version written before the
frontend existed; what became of that version's ten items is in the table at the end.

Two lists, kept apart on purpose:

1. **Risks** — what would hurt a person, or the operator, if this were public tomorrow.
2. **Weaknesses** — where the product is incomplete or unproven, with nobody harmed by it.

Each is ordered by how much damage it would do, not by how hard it is to fix. Things that
were knowingly left out of scope are in `docs/deferred.md`; they are repeated here only
where "deferred" undersells what their absence means.

> **Direction since this was written:** AutoX is deployed as a public portfolio demo — no
> real users, invented listings, labelled as such on every page. The risks that only matter
> with real users (dealer verification, legal pages, account deletion, email verification)
> are knowingly left open for that reason. `docs/deployment.md` says what the demo will and
> will not do.

Nothing below is legal advice. Where a law is named, it is to say *a lawyer needs to look
at this*, not to say what the answer is.

---

## 1. Security and privacy risks if this went public tomorrow

### R1. Email does not exist, and three things rest on it — blocker

`autox.mail.provider=log` is the only sender. Consequences, in order of severity:

- **The password reset link is written to the application log.** Anyone who can read the
  log can take over any account. It warns at every startup; it does not refuse to start.
- **A user who forgets their password cannot recover it**, because nothing is sent.
- **No address is ever verified.** `email_verified` is never set. Anyone can register with
  an address that is not theirs and publish under it, and a seller's address may reach
  nobody. A comment in `AuthService.requireLoginAllowed` says verification "attaches to
  publishing a listing instead" — **it does not; nothing checks it.**

*Before going public:* a real `EmailSender`, a startup failure (not a warning) when the
provider is `log` outside development, and verification enforced at publication.

### R2. "Professionnel" is self-declared, uncapped, and displayed as fact — blocker

Anyone can register as a dealer by typing a company name and a registration number.
Neither is checked. That account then:

- has **no cap on live listings** (`professionnel-active-limit: 0`) — the private cap of
  five is the only flood control there is, and choosing the other radio button removes it;
- is shown to buyers with a **"Professionnel" tag** and its company name on every listing.

So the cheapest way to flood the site and the cheapest way to look trustworthy are the
same checkbox. In France a trade seller also carries legal obligations a private one does
not, so presenting an unverified account as one is a consumer-protection question as well.

*Before going public:* cap unverified dealers like private sellers (the per-account
`active_listing_limit` override already exists), and either verify the registration
number or stop displaying the tag until someone has.

### R3. A moderator can remove a listing but cannot stop the person — high

Moderation is post-publication: a listing is public the moment it is published and
reviewed afterwards. That was a deliberate MVP choice and is workable only with the things
around it, which are missing:

- **No account suspension.** `UserStatus.SUSPENDED` exists, blocks sign-in, and **no
  endpoint sets it.** A seller whose listing was refused publishes the next one.
- **A suspended seller's listings would stay public anyway**: the search's visibility rule
  checks the listing, not its seller. An access token already issued keeps working for up
  to 15 minutes.
- **Nobody can report a listing.** The footer's "Signaler une annonce" is declared and
  omitted because the page does not exist. A marketplace hosting user content is expected
  to offer notice-and-action (in the EU, under the Digital Services Act).
- **Uploads are not scanned.** Anything that decodes as an image is public until a
  moderator sees it: no hash-matching against known illegal material, no malware scan.
- **Nothing alerts anyone** that the queue is growing, and it is worked oldest-first.

Re-review after an edit (added in the last change) closes the approve-then-swap hole. It
does not shorten the window in which unreviewed content is public — that window is the
design.

*Before going public:* suspension (endpoint, UI, and seller status in the visibility
predicate), a report button feeding the queue, and a decision about whether first
publications by a new account should wait for review. `PENDING_REVIEW` is reserved in the
schema for exactly that.

### R4. A 90-day credential in `localStorage` — medium (was high: the policy now exists)

The refresh token is readable by any script on the origin, so one XSS is a durable account
takeover — including an administrator's, who can read every seller's email address.
`docs/frontend-decisions.md` accepted this *on the condition of a Content-Security-Policy*.

**That condition is now met.** The production build writes a policy into the page and into
the host's headers (`.vercel/output/config.json`): scripts from the site's own origin only, no `eval`, `connect-src` and
`img-src` limited to the API and photo storage, no framing, plus `nosniff`,
`Referrer-Policy`, `Permissions-Policy` and HSTS on https. Verified in a browser against
the production build: no violation in normal use, and an injected inline script, an inline
handler, a third-party script, `eval`, and an attempt to send the session to another
origin by `fetch`, image or form were all refused. The API sends its own strict policy.

What remains: **`style-src` allows inline styles**, which Angular needs without a
per-response nonce; and on a host other than Vercel, only the `<meta>` form
applies — no `frame-ancestors`, no HSTS — unless the headers are configured by hand.

### R5. Abuse controls stop at the login form — high

- ~~**Registration is not rate-limited.**~~ **Fixed:** five attempts per hour per client
  address, successful or not, counted before the lookup and the hash, on the same counter
  table as the other throttles.
- **Login has the same CPU cost per attempt**, by design (the dummy hash that prevents
  account enumeration). The throttle counts failures per address and per IP; a spray
  across addresses and sources burns a core without tripping it.
- ~~**Every throttle trusts `X-Forwarded-For` — its first value.**~~ **Fixed:** Tomcat's
  RemoteIpValve trusts a forwarding header only from a private-network proxy and reads it
  from the right; on Render the client is read from `True-Client-IP`, which Render
  overwrites. Tested on a real port; `docs/deployment.md` step 8 is the check once deployed.
- **No CAPTCHA or proof-of-work anywhere.**

### R6. The legal surface of a public site is absent — high, and not an engineering call

No legal notice, terms, or privacy policy (the footer omits the links because the pages do
not exist), and no acceptance of terms at registration. For personal data specifically:

- **A user cannot delete their account or export their data.** There is no endpoint.
  `UserStatus.DELETED` exists and nothing sets it.
- **A private seller's display name, city and postal code are public** on every listing,
  with the month they joined. Normal for classifieds, but nothing tells the seller so at
  registration, and the display name defaults to whatever they typed.
- **A seller is not notified when a listing is taken down** — the reason appears on their
  dashboard, and no message is sent.

### R7. Administrator accounts are ordinary accounts — medium

Same login, single factor, no IP restriction, no audit of what an administrator *reads*
(only of moderation decisions). A demoted administrator keeps the role for up to 15
minutes, because it travels in the access token. Promotion is a SQL statement, which is a
strength (no endpoint to attack) and a process gap (no record of who promoted whom).

### R8. Smaller, and worth knowing

- **Registration reveals whether an address has an account**
  (`EMAIL_ALREADY_REGISTERED`). The forgotten-password endpoint is careful not to; this
  one is not.
- **The full OpenAPI document and Swagger UI are public**, administrator endpoints
  included. Deliberate — the endpoints are discoverable anyway — but worth a conscious
  yes for production.
- ~~**No dependency scanning in CI.**~~ **Fixed:** the API image (OS packages and libraries) is scanned with Trivy and
  production npm dependencies are audited on every push and weekly; Dependabot proposes
  upgrades. Still no secret scanning, and GitHub Actions are pinned by tag, not by commit.
- **Spring Framework 6.2 carries two CRITICAL advisories with no fixed 6.2 release** —
  `XsltView` and server-sent events with views, neither of which this API uses. Accepted in
  `backend/.trivyignore` with that reasoning. The remedy is the move to Spring Boot 4. Three
  more with no 6.2 fix followed in December 2026, excused with expiry dates: R13.
- ~~**Errors leaked internals in three places.**~~ **Fixed.** A type-conversion failure
  echoed Java class names in its message, the framework's own 405/406/415 had no `code`, and
  the HTTP parser's refusals were Tomcat's HTML page. Now asserted by a test that listens on
  a real port and sends thirty
  malformed requests.
- **`.env.example` sets `AUTOX_LOG_LEVEL=DEBUG`**; copied to a server, that logs more than
  it should.
- **The `demo` profile on a production database** would publish sixty invented listings.
  It is profile-gated and removable by ledger, but nothing refuses it.

### R9. The compromised eMudhra intermediates — mitigated in the image, waiting on Temurin

**What was exposed.** Six TLS intermediates whose private keys were recovered (October 2026)
are issued by "emSign Root TLS CA - G3". That root is not in the JRE's `cacerts`, but it is
cross-signed by "emSign ECC Root CA - G3" (crt.sh 14658191778, valid to 2039), which was. Java
does not check revocation in a TLS handshake. So the API would have accepted a certificate made
with any of those keys, for any host. The keys were weak enough to be recovered independently,
so forging one cannot be ruled out. An attacker also needs a position on the path between Render
and Supabase, which is the real barrier.

**What was done (27 October 2026).** The Dockerfile's runtime stage deletes "emSign ECC Root CA
- G3" (SHA-256 `86:A1:EC:BA:…:A3:6B:BE:6B`) from `cacerts`, matched by fingerprint, and fails
the build if it is still there afterwards. This is OpenJDK's interim advice
(openjdk.org/emudhra). Checked in the built image with Java's own PKIX validator and the image's
default truststore:

- **The six intermediates:** all six are rejected ("does not chain with any of the trust
  anchors"); all six were accepted before the change.
- **Supabase Storage** (the project's `/storage/v1/s3` endpoint): TLS succeeds, and the chain
  ends at "GlobalSign Root CA".
- **Neon**, with `sslmode=verify-full` (R10): TLS succeeds through the same truststore.

**Still open.**

- **The step is temporary.** Temurin 21.0.13+9 (22 October) drops that root itself, and the same
  check rejects all six with its own `cacerts`. No `eclipse-temurin` image of it existed on
  27 October. When Dependabot proposes one (weekly for `backend/`), re-pin, check that the
  build log says the root was "already absent", and delete the step.
- **The other roots OpenJDK lists are not removed.** "emSign Root CA - G1" and the other emSign
  roots remain. No cross-certificate from them to "emSign Root TLS CA - G3" appears in the CT
  logs, so they are not a path to these six. A new cross-certificate would change that. The
  Sectigo route ("AAA Certificate Services") is not in `cacerts`.
- **Revocation is still not checked** for any certificate. That is Java's default, and this
  incident does not change it.
- **The two code-signing intermediates** do not matter here: the API does not verify signed
  JARs at runtime.

### R10. The database connection did not verify the server — fixed

`sslmode=require`, as in Neon's connection string, encrypts but accepts any certificate. Anything
on the path between Render and Neon could pose as the database, read every query and row, and
take the password. This was wider than R9. Since 27 October 2026 the URL is
`sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory`, and the API refuses
to start with a URL for another machine that does not verify (docs/deployment.md, step 1).

### R11. A picomatch advisory with no fix, excused in the audit until 18 December 2026 — closed

**Closed on 7 December 2026.** `npm audit` no longer reports GHSA-fc5q-39xc-vjpf against the
installed picomatch 4.0.7, so `npm run audit:prod` warned that the exception matched nothing,
and it was removed: `frontend/audit-exceptions.json` is empty. What follows is the record.

**The advisory.** GHSA-fc5q-39xc-vjpf (high, CVSS 7.5): a pattern with a repeated single-branch
extglob, such as `+(a)`, makes picomatch's regular expression backtrack for a very long time
(ReDoS). It covers every release up to 4.0.7, and 4.0.7 is the latest (checked 18 November
2026), so `overrides` cannot pin a fixed one. `npm audit fix --force` would move
`@angular/localize` back to 19, which this Angular 22 site cannot use.

**Why it does not apply.** The frontend's production dependencies reach picomatch only through
`@angular/localize` → `tinyglobby` → `fdir`. Within `@angular/localize`, only its three
command-line tools import `tinyglobby` (`tools/bundles/src/{extract,translate,migrate}/cli.js`,
the `localize-*` commands). Neither the runtime (`@angular/localize`, `/init`) nor the build's
translation inlining (`/tools`) does. Those tools glob file patterns that a developer types, and
this project does not run them: French is the source locale and nothing is translated. So none
of picomatch is in the browser bundle, and no visitor's input reaches it. The other
picomatch users (the Angular CLI, Vite, Vitest, ESLint) are development dependencies, outside
the gate, and see only patterns from the repository's own configuration.

**The exception.** `frontend/audit-exceptions.json` names this advisory in `picomatch` alone,
with `reviewBy` 2026-12-18. `npm run audit:prod` (`frontend/scripts/audit.mjs`, no added
dependency) runs `npm audit --omit=dev` and fails on every other HIGH or CRITICAL advisory,
as `--audit-level=high` did. It also fails on this one again from the review date, and it
warns when an exception no longer matches anything. `scripts/audit.test.mjs` tests those
rules, refuses an exception without a reason or a date, limits a review date to 30 days
ahead, and requires each exception to be explained here.

**On review.** If picomatch has a fixed release, pin it with `overrides` in `package.json` and
delete the exception. Otherwise, check the reasoning above again and set a new date at most
30 days ahead.

### R12. The assistant's AI disclosure has had no legal review — open, by decision

The planned Assistant AutoX (`docs/assistant-plan.md`) tells users they are talking to an
automated system and what happens to their messages (section 4 of the plan). The AI Act
(Regulation (EU) 2024/1689, article 50(1)) requires people to be informed that they are
interacting with an AI system, and that obligation applies from 2 August 2026. The French wording
of the notice, the labels on each answer, the privacy page section and the CGU clause were written
by a developer from a reading of the text.

**Decided on 19 November 2026: no legal review for this demo.** Before a real launch with real
users, a lawyer has to review the following:

- the disclosure and its placement against article 50 and any guidance issued under it;
- the privacy page's account of what goes to Groq, once Groq's retention terms are known (plan,
  D7);
- the CGU clause that the assistant's answers are indicative;
- the financing and leasing mentions as the assistant shows them. They are the simulator's and the
  listing page's own texts (`docs/financing-simulator.md`, `docs/leasing.md`), which have had no
  review either.

### R13. Three Spring Framework advisories with no 6.2 fix, excused in the image scan until late January 2027 — open

Each is reported fixed only in Spring Framework 7.0.9. Spring Framework 6.2.19 and Spring Boot
3.5.16 are the last releases of their lines on Maven Central (checked 25 December 2026), and
Boot 3.5 cannot move to Framework 7, so no version override can fix them. The real remedy is the
move to Spring Boot 4 (`docs/deferred.md`). Each is named in `backend/.trivyignore` with Trivy's
`exp:` date: from that date Trivy reports it again and the CI scan fails, so no exception can
outlive its review.

| Advisory | Library | Reported | Expires |
|---|---|---|---|
| CVE-2026-47889 (HIGH) | spring-web | 23 Dec 2026 | 22 Jan 2027 |
| CVE-2026-59313 (CRITICAL) | spring-webmvc | 24 Dec 2026 | 24 Jan 2027 |
| CVE-2026-59282 (HIGH) | spring-beans | 24 Dec 2026 | 24 Jan 2027 |

**CVE-2026-47889: WebFlux writes cookies without `SameSite` on Jetty.** The flaw is in the
reactive cookie handling on Jetty. AutoX is Spring MVC on embedded Tomcat. `mvn dependency:tree`,
in every scope, finds no spring-webflux, Reactor, Netty or Jetty artefact. The API also sets no
cookies: authentication is a bearer token in the `Authorization` header (R4).

**CVE-2026-59313: stream corruption with Server-Sent Events in the functional web framework.** It
affects `RouterFunction` endpoints that answer with `ServerResponse.sse`. AutoX declares no
`RouterFunction` and no `ServerResponse`, and sends no Server-Sent Events at all. The backend has
no `SseEmitter`, `ResponseBodyEmitter`, `StreamingResponseBody` or `text/event-stream`, and
neither the web nor the app opens an `EventSource`. Every endpoint is a `@RestController`
returning JSON. The older CVE-2026-47890 (SSE with view rendering) is excused on the same grounds.

**CVE-2026-59282: denial of service by unbounded list growth in data binding.** The fix
(spring-framework commit d186b38) is in the setter-path binder, `AbstractNestablePropertyAccessor`.
The vulnerable case needs a target `List` whose `get()` creates elements on demand, which lets an
index such as `list[50000000]` slip past the growth limit. Only one place lets a visitor choose
property paths: the public search's query parameters (`GET /api/listings`, `/count`, `/makes`),
bound onto the `ListingSearchCriteria` record. A record has no setters, so Spring binds it through
its constructor, a different path. The constructor path refuses any index at or past
`autoGrowCollectionLimit` (256, Spring's default, unchanged here) before allocating. Measured
behaviour: `fuelType[2147483647]` is refused in under 10 ms. `SearchBindingLimitsTest` pins this,
and it fails if the criteria stop being bound that way. Every other request object is a JSON
body, which Jackson reads, not the binder. The code has no `BeanWrapper`, `DataBinder`,
`AutoPopulatingList` or lazy list of its own.

**On review.** If a 6.2 release fixes one, or the move to Spring Boot 4 has happened, delete its
entry. Otherwise, check the reasoning above again (dependency tree, the searches for SSE and
functional endpoints, `SearchBindingLimitsTest`), and set a new date at most 30 days ahead. To
check locally, build the image and run the CI scan step as written in
`.github/workflows/backend.yml` (same Trivy digest and options).

**Found while checking CVE-2026-59282, fixed since.** A search index past the limit, such as
`?fuelType[300]=DIESEL`, was refused, but the binder's `IndexOutOfBoundsException` reached the
catch-all handler, so the visitor got a 500 `INTERNAL_ERROR` and an error was logged. It is now a
400 `MALFORMED_REQUEST`. `ApiExceptionHandler` maps that exception only when Spring's `DataBinder`
threw it; anywhere else it stays a 500. `NoInternalDetailIntegrationTest` checks this over a real
port on `/api/v1/listings`, `/count` and `/makes`.

The scan of 23 December 2026 also reported CVE-2026-118028 (CRITICAL) in `tomcat-embed-core`
10.1.61: matching a `RewriteValve` rule doesn't stop processing. It was fixed by overriding
`tomcat.version` to 10.1.62 in `backend/pom.xml`. AutoX was not exposed even before the bump. Its
only valves are Tomcat's `RemoteIpValve` (`server.forward-headers-strategy: native`) and its own
`ProblemJsonErrorReportValve` (`TomcatErrorConfig`). It has no `RewriteValve` and no
`rewrite.config`.

### Checked and found sound

Stated so they are not re-examined for nothing: ADMIN cannot be self-assigned at
registration; a listing someone else owns answers 404, not 403; the VIN, the seller's email
and a moderator's note never reach a public or seller-facing response; EXIF including GPS
is stripped from stored originals and variants; uploads go to storage with no bearer token
attached; a moderator's removal cannot be undone through the seller's endpoints, by the
seller or by an administrator; secrets come from the environment with no defaults, and
`.env` is not tracked; `health` is the only actuator endpoint exposed.

---

## 2. Where the product is weakest

### W1. A buyer cannot contact a seller — resolved, but nobody is told

A buyer writes from the listing page, and both sides have an inbox, through AutoX only
(`messaging.md`). What remains is W7's problem in a sharper form: **nothing tells a seller
that a buyer wrote.** The header shows a count to someone already on the site; a seller
who is not visiting never knows. Until email notifications exist, a buyer's first message
can wait unseen for days, which in a car sale is a lost sale.

### W2. There is no vehicle catalogue outside the demo — backend, data

`vehicle_make`, `vehicle_model` and `vehicle_trim` are empty in a real database. The ten
makes seen in development come from the demo seed. Without them the seller's form falls
back to free text for everyone ("BMW", "bmw" and "B.M.W." become three manufacturers), the
search's make filter has nothing to offer, and a make typed as text is filtered by a scan
rather than an index. It is a data-sourcing task, and it is the largest single thing
between this and a usable site.

### W3. Location is a typed string — backend, data

No gazetteer, so **no "within 50 km"** — the most-used filter on a car site — and
"Saint-Étienne" and "Saint-Etienne" are different places. The bounding-box query is built
and tested and matches nothing, because no listing has coordinates.

### W4. The seller's form covers a fraction of what a listing can hold — frontend

The API accepts, and the public page displays, power, doors, seats, colour, equipment,
previous owners, service history, warranty, inspection date, CO₂ and emission class. The
create/edit form asks for none of them. Only demo listings have a full specification
table; a real seller's listing will look thin beside them. Likewise the form never sends a
first-registration month or a VIN.

### W5. It has never been designed for a phone — frontend

Desktop-first at 1440px was the instruction, and mobile was held to "does not overflow".
It does not overflow. Nobody has designed the search filters, the gallery, the four-step
form or the moderation card for a thumb, and on a classifieds site most visits are on a
phone.

### W6. It is invisible to search engines — frontend

A client-rendered single-page app: no server rendering, no sitemap, no structured data.
A pasted link now previews as **the site** — a title, a description and an image, from
static Open Graph tags — but every address previews the same, because the crawlers that
build previews do not run script: a listing link does not show that listing. Per-page
previews need server rendering or a prerender step.

### W7. Nothing is ever sent to a seller — backend

Beyond R1's reset email: no notice of a new message (see W1), or that a listing is about to
expire, has expired, was taken down, or was reinstated. Everything is discoverable on the dashboard and nowhere
else, and listings expire silently after 60 days.

### W8. Moderation works for one moderator and a short queue — frontend and backend

Enough to do the job, and no more. Each list can now be searched (title, make, model, version,
seller's name and e-mail), filtered, sorted and read as compact rows (`docs/moderation-search.md`).
There is no claim on a listing, so two moderators can open the
same one, and when a listing returns to the queue after an edit the card says so but cannot show
*what* changed.

### W9. The backend is operationally blind, and so is the frontend — both

No metrics, plain-text logs with no correlation id except on a 500, no error tracking in
the browser, no analytics. A health endpoint exists, so a load balancer would notice an
outage; the next indication of any subtler problem would be a user complaining.

### W10. The browser flows are verified by hand-run scripts that are not in the repository — tests

1154 automated tests (341 backend integration, 813 frontend unit) and none of them drives
a real browser against a real API. Each screen *was* exercised that way while it was
built — real upload to object storage, real publish, real moderation — by throwaway
scripts that were never committed. So the most valuable class of test this project has run
is the one CI cannot repeat. There is also no load test: search is proven at 20 000 rows,
and one test covers concurrency.

### W11. CI — resolved

Both workflows have run on GitHub and passed, and now also scan dependencies weekly. The
MinIO image is pinned by digest, with Dependabot proposing the next one.

### W12. Images cannot be cached — backend, configuration

Read URLs are signed per response and expire in six hours, so no CDN and no browser cache
across sessions can hold them, and every listing response does signing work. One variable
(`AUTOX_S3_PUBLIC_BASE_URL`) fixes it. JPEG and PNG only; no WebP.

### W13. One language, by construction — frontend

The data model is multi-country and the API is language-neutral, as designed. The Angular
app has `i18n` markers on most template text and no extraction or second locale; strings
built in TypeScript (confirmations, notices, validation sentences) are French literals.
Adding a language is a real project, not a translation file.

### W14. Smaller things that will be felt

- **A seller cannot remove a listing a moderator took down** from their dashboard: the row
  has no buttons, although the API would accept their delete.
- **The editor opens for a listing that can no longer be edited** (sold, removed) and only
  says so when saving is refused.
- **Accessibility was built carefully and never audited** — no screen-reader pass, no
  automated checker in CI.
- **Validation failures from the API carry no machine-readable constraint**, so when the
  client's own rules and the server's disagree, the user is told a field was refused and
  not why.
- **The result count is capped at 10 000** and cross-currency price sorting is meaningless
  — both correct while one market is open.
- **Reference data is cached by the browser for an hour**, so a catalogue change is slow
  to appear.

### W15. Account deletion, data export, retention, listing reports — resolved, with what is left

Resolved in November 2026 (`docs/legal-pages.md`, "Deletion, export, retention, reports"): an
account can be deleted and its data downloaded from Mon compte → Mes données; deleted listings
are erased with their photos 30 days later, and conversations a year after their last message,
by a daily sweep; a listing can be reported, and moderators deal with those reports beside the
message reports.

What is left:

- ~~A deleted account's access token works for up to 15 minutes.~~ Fixed: the token converter
  reads the account's row on every authenticated request, and a token whose account is deleted
  or gone is a 401 at once. The cost is one primary-key read per request.
- ~~The administration log has no end date.~~ Fixed: kept one year, then deleted by the daily
  sweep; the trigger refuses to delete a younger entry, whatever asks.
- **Moderation decisions on listings have no end date.** They keep no personal data (no name, no
  address; the moderator's note goes with the listing), so nothing erases them.
- ~~A suspended account's token still works for up to 15 minutes.~~ Fixed the same way: a
  suspended account's next request is a 401, on every route.
- **An expired or sold listing is kept until its seller deletes it**, on purpose (it is theirs to
  renew or relist), and the privacy page says so.
- **The data export gives photos as links valid six hours**, not as files.

### W16. No technical sheet from manufacturer data — decided against, for now

A "Fiche technique" with WLTP consumption, CO2 and fiscal power from ADEME's open data was studied
in November 2026 and not built:
- **Car Labelling** lists only the cars on sale new today, with no year.
- **The older dataset** stops at the 2015 edition (NEDC figures).
- **The gap:** nothing covers registrations from 2016 to 2023, which is most used cars on sale,
  and most of the demo.

Matched strictly (the source by year, then make, model, fuel, power within 1 kW and gearbox, and
every remaining candidate with the same figures), **2.7 % of the demo listings** (4 of 150) would
get a sheet. Looser rules reached 14 % only by matching wrong cars: a van to the passenger car, a
Sandero to a Stepway. A sheet that is right on 3 % of listings and absent on the rest was not worth
its import. What was built instead is the Crit'Air estimate (`docs/crit-air.md`), from the
listing's own fuel and date.

---

## 3. What became of the earlier ten

| Earlier item | Now |
|---|---|
| 1. No way to take a listing down | **Fixed.** Moderation: queue, approve, reject, takedown, reinstate, trail, re-review after edit. What is missing around it is R3. |
| 2. No content safety on uploads | **Unchanged.** Now part of R3. |
| 3. Forgotten password locks the user out | **Fixed in code, not in fact** — see R1. |
| 4. Operationally blind | **Partly fixed** (health, CI written). See W9, W11. |
| 5. Login is a CPU exhaustion vector | **Unchanged**, and registration shares it. R5. |
| 6. Quota race | **Fixed**, and the rule now lives in one class shared with reinstatement. |
| 7. Uncoordinated scheduled jobs | **Fixed.** |
| 8. Search proven only at 20 000 rows | **Unchanged.** W10. |
| 9. Rate limiting weaker than it looks | **Fixed** for addresses (IPv6 /64, proxy headers read from the right or from Render's `True-Client-IP`). No CAPTCHA. R5. |
| 10. Smaller things | Price history fixed, MinIO pinned; signed image URLs (W12) and accents (W3) stand. |

---

## 4. What is actually solid

For balance, and because knowing what not to re-examine is useful.

- **The contract.** One OpenAPI document, a client generated from it on every build, and a
  backend test that fails when the committed copy falls behind. It caught real bugs —
  most recently two DTOs sharing a schema name, which had silently given the public seller
  type an email field in the document.
- **Rules live in one place and the client is told the answer.** Listings carry
  `allowedTransitions`, `editable`, `renewable`; moderated listings carry
  `allowedActions`. No screen keeps its own copy of the state machine.
- **The error contract.** One RFC 9457 shape, a stable `code`, French keyed on the code
  and typed so a new code breaks the frontend build until someone writes its sentence.
- **Token handling.** Rotation on every use, family revocation on replay, hashed storage,
  a single in-flight refresh in the client.
- **Schema integrity.** Flyway owns it; Hibernate validates and refuses to start on drift.
- **The test suites.** Backend tests run against real PostgreSQL and real S3-compatible
  storage with nothing mocked. Frontend tests address fields by label and assert the
  French a user reads.
- **The moderation trail.** Append-only, written in the same transaction as the decision,
  and not bypassable through any other endpoint.
