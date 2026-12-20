# Deploying AutoX

The public demo runs on four free services:

| Part | Service | What it is |
|---|---|---|
| Database | **Neon**, free plan | PostgreSQL 16 that sleeps after five idle minutes |
| Photos | **Supabase Storage**, free plan | A private bucket, reached over Supabase's S3-compatible endpoint; the browser uploads to it with URLs the API signs |
| API | **Render**, free web service | The Docker image in `backend/Dockerfile`, 512 MB, a tenth of a CPU |
| Site | **Vercel**, Hobby plan | The Angular build, with its security headers and single-page fallback in `.vercel/output/config.json` |

Do the steps below in order. Each service needs values from those created before it. The
one circular dependency (the API and the site each need the other's URL) is closed in
step 6, which goes back to fix it.

## Before you start: the values you will collect

Keep these in a password manager as you go. The ones marked **secret** must never be
committed, pasted in an issue, or put anywhere but the service that needs them.

| Name used below | Where it comes from | Example |
|---|---|---|
| `NEON_HOST` | Neon (step 1) | `ep-quiet-sun-a1b2c3d4.eu-central-1.aws.neon.tech` |
| `NEON_USER` | Neon (step 1) | `neondb_owner` |
| `NEON_PASSWORD` | Neon (step 1) — **secret** | |
| `S3_ENDPOINT` | Supabase (step 2) | `https://abcdefghijklmnopqrst.supabase.co/storage/v1/s3` |
| `S3_REGION` | Supabase (step 2) | `eu-west-1` |
| `S3_ACCESS_KEY_ID` | Supabase (step 2) — **secret** | |
| `S3_SECRET_ACCESS_KEY` | Supabase (step 2) — **secret** | |
| `API` | The Render service name (step 3) | `https://autox-api-kyuo.onrender.com` |
| `SITE` | The Vercel project name (step 5) | `https://autox-demo.vercel.app` |

**Choose the two names now**: a Render service name and a Vercel project name (it becomes
`<name>.vercel.app`). **Expect Render to add a suffix.** The real deployment asked for
`autox-api` and got `https://autox-api-kyuo.onrender.com`, because Render appends random
characters when a name is taken, which short names usually are. Vercel kept
`autox-demo`. Either way, the real URL is the one the service shows you once it exists, and
step 6 corrects everything that used the planned one.

**Commit and push first.** Render and Vercel build from GitHub, so they deploy what is on
`main`, not what is on your machine.

---

## Step 1 — Neon: the database

1. Sign up at neon.com and **create a project**:
   - **Postgres version: 16.** Neon offers newer versions; the app is built and tested on 16.
   - **Region: AWS Europe Central 1 (Frankfurt)**, next to the Render service.
2. **Project settings → Compute**: set autoscaling to **0.25 – 0.25 CU**. The free plan
   gives 100 CU-hours a month; a compute allowed to scale up to 2 CU spends them eight times
   faster for no benefit at this traffic. Leave scale-to-zero on (five minutes).
3. **Dashboard → Connect**: pick the `neondb` database and the `neondb_owner` role, and
   **switch "Connection pooling" off**. The connection string looks like:

   ```
   postgresql://neondb_owner:PASSWORD@ep-quiet-sun-a1b2c3d4.eu-central-1.aws.neon.tech/neondb?sslmode=require&channel_binding=require
   ```

   From it, note `NEON_HOST` (between `@` and `/`), `NEON_USER` and `NEON_PASSWORD`.

**Why not the pooled connection:** the pooled endpoint is PgBouncer in transaction mode.
Flyway takes a session-level lock while it migrates, which transaction pooling does not
keep. The API has its own pool, so the direct endpoint is the right one.

**The JDBC URL** — Java does not take Neon's string as it is. The user and password move
into their own variables, and Neon's `sslmode=require` is replaced:

```
jdbc:postgresql://NEON_HOST/neondb?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory
```

**Why not `sslmode=require`, which Neon's string has:** in the PostgreSQL JDBC driver it
encrypts the connection and checks nothing. Any certificate is accepted, so anything on the
path between Render and Neon can pose as the database, read every query and row, and take
the password. `verify-full` checks that the certificate chains to a trusted root and names
`NEON_HOST`. The driver's own default trust source is a file, `~/.postgresql/root.crt`,
which the container does not have. `sslfactory=…DefaultJavaSSLFactory` makes it use the
JVM's truststore instead, the same one the API's other connections use. Checked on 27
October 2026 against a Neon endpoint: with these parameters the connection gets past TLS to
the password exchange. Connecting by IP address instead of `NEON_HOST` is refused, while
`sslmode=require` accepts it.

**The API refuses to start** with any other setting for a database that is not on its own
machine. It names the host and the parameters to use, and does so before connecting.
Local development and the tests connect to `localhost`, which needs no TLS and is exempt.

There is nothing to create in the database. The API builds the schema on its first start.

## Step 2 — Supabase Storage: photos

AutoX uses Supabase for storage only. Its database, auth and APIs go unused, and the S3
keys below can reach every bucket in the project, so **give AutoX a project of its own**.

1. supabase.com → **New project**:
   - name: `autox`, on the free plan;
   - a database password: Supabase requires one. AutoX never uses it, but keep it;
   - **region: West EU (Ireland)**, which is `eu-west-1`.
2. **Storage → New bucket**:
   - name **`autox-photos`** (the name `render.yaml` expects);
   - **Public bucket: off.** The API hands out signed URLs that expire.
3. **Storage → S3 settings.** Depending on the dashboard version this is under Storage →
   Settings or Project Settings → Storage.
   - Make sure **S3 protocol connection is enabled**.
   - Note the **Endpoint** as `S3_ENDPOINT` and the **Region** as `S3_REGION`. Use the
     endpoint exactly as the page shows it, `/storage/v1/s3` included.
   - **S3 access keys → New access key**, described as `autox-api`. Note the **Access key ID**
     as `S3_ACCESS_KEY_ID` and the **Secret access key** as `S3_SECRET_ACCESS_KEY`. The
     secret is shown once.
4. **Check that browsers may upload to it.** The browser sends each photo straight to this
   endpoint, from the site's domain, so the endpoint has to answer the browser's CORS
   preflight. Supabase has no CORS setting to configure: its gateway answers for itself.
   Check it now, before anything depends on it (Git Bash works):

   ```bash
   curl -s -i -X OPTIONS "S3_ENDPOINT/autox-photos/cors-check.jpg" \
     -H "Origin: https://autox-demo.vercel.app" \
     -H "Access-Control-Request-Method: PUT" \
     -H "Access-Control-Request-Headers: content-type" | grep -i -E '^HTTP|^access-control'
   ```

   **Expected:** a `200` or `204` status, `access-control-allow-origin` naming the origin
   or `*`, and `access-control-allow-methods` including `PUT`. If any is missing, stop:
   photo upload cannot work from a browser, and no AutoX setting changes that.

**The free project pauses after a week without database activity.** The storage server
records every bucket and object in the project's database, so photo traffic counts as
activity. The API also checks the bucket every twelve hours
(`AUTOX_SCHEDULE_STORAGE_CHECK`), which runs a query there even when nobody visits.
Supabase does not document exactly what it counts, so treat this as likely rather than
certain. Supabase emails a warning before pausing. **If it pauses**, every photo and every
upload fails until you press **Resume project** in the dashboard. The rest of the site
keeps working.

Free allowances: 1 GB stored and 5 GB of egress a month. The demo uses about 120 MB, about 210 MB
with the market sample (measured locally in December 2026: some 620 KB of photos per listing).
Every photo a visitor views is egress.

## Step 3 — Render: the API

`render.yaml` at the repository root describes the service. Render calls this a
**Blueprint**.

1. render.com → **New → Blueprint** → connect GitHub → choose `YassineBalbali/autox`.
2. Render reads `render.yaml` and lists one service, `autox-api`. Rename it here if you chose
   another name.
3. It asks for the values the file leaves blank (`sync: false`). Enter:

   | Variable | Value | From |
   |---|---|---|
   | `AUTOX_DB_URL` | `jdbc:postgresql://NEON_HOST/neondb?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory` | Neon (step 1: why not `require`) |
   | `AUTOX_DB_USERNAME` | `NEON_USER` | Neon |
   | `AUTOX_DB_PASSWORD` | `NEON_PASSWORD` | Neon |
   | `AUTOX_S3_ENDPOINT` | `S3_ENDPOINT` — `https://<ref>.supabase.co/storage/v1/s3` | Supabase |
   | `AUTOX_S3_ACCESS_KEY` | `S3_ACCESS_KEY_ID` | Supabase |
   | `AUTOX_S3_SECRET_KEY` | `S3_SECRET_ACCESS_KEY` | Supabase |
   | `AUTOX_CORS_ALLOWED_ORIGINS` | `SITE` — e.g. `https://autox-demo.vercel.app`, no trailing slash. Several are comma-separated with no spaces | Vercel (planned) |
   | `AUTOX_PASSWORD_RESET_URL` | `SITE` + `/reinitialiser-mot-de-passe` — e.g. `https://autox-demo.vercel.app/reinitialiser-mot-de-passe` | Vercel (planned) |
   | `AUTOX_JWT_ISSUER` | `API` — e.g. `https://autox-api-kyuo.onrender.com` | Render (planned) |
   | `AUTOX_MAIL_API_KEY` | The Brevo API key | Brevo → SMTP & API → API keys |
   | `AUTOX_MAIL_FROM` | A sender verified in Brevo | Brevo → Senders |
   | `AUTOX_SITE_URL` | `SITE` — e.g. `https://autox-demo.vercel.app`, no trailing slash | Vercel (planned) |
   | `AUTOX_CONTACT_KEY` | A random value of at least 32 bytes: `openssl rand -base64 48`. Keep a copy in a password manager before pasting it | Generated by hand |

   Render asks for these **only this once**. Later changes go through the service's
   **Environment** page, never through `render.yaml`.

   **Check every key, character by character.** A mistyped key (`AUTOX_DB_PASWORD`,
   `AUTOX_S3_ENDPONT`) was the easiest mistake to make in the real deployment, and the
   hardest to see. Nothing rejects an unknown variable: it is simply never read, and the
   setting it was meant for keeps its default. The keys `render.yaml` creates are spelled
   right. Keys typed by hand on the Environment page are not checked by anything. Copy
   them from this guide rather than typing them. What a typo looks like:
   - a **required** variable (the database URL or password, the JWT secret, the storage
     keys): the API stops at startup and the log names the variable it cannot find. Look
     for a near-miss of that name on the Environment page;
   - an **optional** one: the API starts normally and quietly uses the default. A
     mistyped `AUTOX_CORS_ALLOWED_ORIGINS` leaves only `http://localhost:4200` allowed,
     so every call from the site fails in the browser with a CORS error. A mistyped
     `AUTOX_CLIENT_IP_HEADER` makes step 8 show a `10.x` address.
4. **Check `AUTOX_S3_REGION`** before applying. `render.yaml` sets it to `eu-west-1`. If
   Supabase showed a different region, change it on the Environment page once the service
   exists.
5. **Apply.** The first build takes several minutes: Maven downloads every dependency. Then
   the API starts, which at a tenth of a CPU takes **two and a half to three and a half
   minutes**. Render shows "Deploy live" once `/actuator/health/liveness` answers.
6. Open `API/actuator/health/readiness`. It should say `{"status":"UP"}`, which means the
   API reaches Neon. The log should also say `Object storage is ready`, which means it
   reaches Supabase with those keys. If it says `Object storage is not usable` instead, the
   endpoint, keys, region or bucket name is wrong.

### Everything the service is configured with

`render.yaml` sets the rest. For reference, and if you would rather enter the settings by
hand (New → Web Service → the repository), these are all of them:

| Setting | Value |
|---|---|
| Language / runtime | Docker |
| Branch | `main` |
| Region | Frankfurt |
| Dockerfile path | `./backend/Dockerfile` |
| Docker build context | `./backend` |
| Instance type | Free |
| Health check path | `/actuator/health/liveness` |
| Auto-deploy | Off |

| Variable | Value | Why |
|---|---|---|
| the ones in the table above | | |
| `AUTOX_JWT_SECRET` | generated by Render (Blueprint) — by hand, `openssl rand -base64 48` | Signs access tokens. Never the local one. |
| `AUTOX_CONTACT_KEY` | set by hand (`sync: false`), `openssl rand -base64 48`, at least 32 bytes, backed up outside Render | Keys the phone and e-mail digests detection compares (S6). Not generated by Render, so that the backup and the dashboard hold the same value. Never the local one. Never change it unless it leaked: live accounts are hashed again by the backfill (a few minutes, S6 blind meanwhile), but the digests kept for deleted suspended accounts cannot be rebuilt and are purged. |
| `AUTOX_S3_REGION` | `eu-west-1` | The Supabase project's region |
| `AUTOX_S3_BUCKET` | `autox-photos` | |
| `AUTOX_S3_PATH_STYLE` | `true` | Supabase requires it: the bucket goes in the path, on one host |
| `AUTOX_S3_CREATE_BUCKET` | `false` | The bucket exists |
| `AUTOX_CLIENT_IP_HEADER` | `True-Client-IP` | Where Render puts the real client address (see step 8) |
| `AUTOX_LOG_LEVEL` | `INFO` | |
| `AUTOX_DB_POOL_SIZE` | `5` | |
| `AUTOX_DB_POOL_MIN_IDLE` | `0` | Lets Neon sleep: see "Keeping Neon inside its allowance" |
| `AUTOX_DB_IDLE_TIMEOUT_MS` | `60000` | 〃 |
| `AUTOX_SCHEDULE_LISTING_EXPIRY` | `PT6H` | 〃 |
| `AUTOX_SCHEDULE_IMAGE_CLEANUP` | `PT6H` | 〃 |
| `AUTOX_SCHEDULE_AUTH_MAINTENANCE` | `0 17 */6 * * *` | 〃 |
| `AUTOX_SCHEDULE_SUSPENSION_ENDS` | `0 35 */6 * * *` | 〃 A 30-day suspension ends up to six hours late |
| `AUTOX_SCHEDULE_EMAIL_BUDGET` | `0 5 */6 * * *` | 〃 The 80 % alert of Brevo's 300 a day comes up to six hours late |
| `AUTOX_SCHEDULE_HELD_LISTINGS` | `0 35 * * * *` | Hourly: a held listing's statement goes out between 24 and 25 hours after the hold. Minute 35, with the suspension ends |
| `AUTOX_SCHEDULE_DETECTION_BACKFILL` | `0 */5 * * * *` | Only until the catch-up is done: the first run with nothing left stops it until the next deploy or restart |
| `AUTOX_LAUNCH_DATE` | unset until the launch day, then that day (`YYYY-MM-DD`) | Until it is set, the « Transparence » page labels every figure as the demonstration's. Not before the launch |
| `SERVER_TOMCAT_THREADS_MAX` | `20` | 200 threads' stacks do not fit in 512 MB |
| `AUTOX_LISTING_EXPIRYDAYS` | `3650` | The default 60 days would expire every seeded listing two months in |
| `AUTOX_LISTING_PROFESSIONNELACTIVELIMIT` | `3` | Dealers are uncapped by default, and anyone can register as one |
| `AUTOX_MAIL_PROVIDER` | `brevo` | Without it mail goes to the log, reset and verification links included, and nobody can verify an address. See `docs/email.md` |
| `AUTOX_MAIL_FROM_NAME` | `AutoX` | |
| `AUTOX_AI_PROVIDER` | `groq` | Turns on natural-language search. Leave unset, or `none`, to keep it off and hidden |
| `AUTOX_AI_API_KEY` | from console.groq.com → API Keys — **secret** | Required when the provider is `groq`; the API refuses to start without it |
| `AUTOX_AI_MODEL` | `openai/gpt-oss-120b` | Optional: this is the default, chosen on the evaluation in docs/ai-search.md |

**`AUTOX_ASSISTANT_ENABLED` is `true`** since 3 December 2026 (`docs/assistant-plan.md`, "A6: in
production"). Unset, Assistant AutoX's two endpoints answer 404 and nothing is counted or sent to
Groq, even with `AUTOX_AI_PROVIDER=groq`: that is how to switch it off. The per-user limits are on and the
evaluation trace is off: `AUTOX_ASSISTANT_LIMITS_ENABLED` unset or `true`, `AUTOX_ASSISTANT_EVAL_TRACE`
unset or `false`, never `true` in production. `AUTOX_AI_API_KEY` is a key of a Groq project used by production only, so local runs never
spend its quota.

**`AUTOX_MARKET_TRENDS_ENABLED` is not set**, so Tendances du marché is off: `/api/v1/market/capabilities`
says unavailable, the figures answer 404, and the site and the app show no entry to the page. Set it
to `true` to switch it on; nothing else is needed (no migration, no other variable). See
`docs/features-plan.md`, "M1 as built".

**`AUTOX_PUSH_ENABLED` is not set**, so push notifications are off: `/api/v1/push/capabilities` says
unavailable and nothing is queued. To switch them on, follow `docs/firebase-setup.md` (the production
Firebase project), then set three variables on the service's **Environment** page, by hand, not in
`render.yaml`: `AUTOX_PUSH_FCM_PROJECT_ID`, `AUTOX_PUSH_FCM_CREDENTIALS` (the key, base64: a
**secret**) and `AUTOX_PUSH_ENABLED=true`. The app's release must also have been built with the four
`AUTOX_FIREBASE_*` repository variables; an older app simply never registers. With push on, the
sender adds at most one wake of Neon a day of its own (its idle check); each notification rides on the
message that caused it.

**`AUTOX_FAVOURITES_SYNC_ENABLED` is not set**, so favourites stay on each device and the daily
price-drop job does nothing. Set it to `true` by hand to keep signed-in people's favourites on their
account and send price-drop alerts: a notification in the app (needs push on as well) and, for those who
ask, one e-mail a day through the outbox. The job runs at 7:05 Paris time, in the same wake as the
saved-search alerts, so it adds no wake of its own. Migration V44 adds its table; it runs on deploy.

**`AUTOX_RECOMMENDATIONS_ENABLED` is not set**, so the web and the app show no « Pour vous » row. Set it
to `true` by hand to turn it on. Nothing about anyone is stored: the device sends its favourites and
recent views, the server answers and forgets. Only a count of clicks per day and kind of card is kept,
thirteen months (migration V45, which runs on deploy). « Vus récemment » needs no switch: it stays on
the device.

`AUTOX_SCHEDULE_STORAGE_CHECK` is not set, so its default applies: twelve hours (see step 2).

**Variables added since v1.2.0, all in one place** (the go-live order is in
`docs/go-live-2026-12.md`):

| Variable | Default | In production |
|---|---|---|
| `AUTOX_CONTACT_KEY` | none: required | Set by hand, `sync: false`, backed up (above) |
| `AUTOX_LAUNCH_DATE` | empty | Unset while AutoX is a demonstration |
| `AUTOX_SCHEDULE_HELD_LISTINGS` | `0 35 * * * *` | `render.yaml`, same value |
| `AUTOX_SCHEDULE_SUSPENSION_ENDS` | `0 35 * * * *` | `render.yaml`: `0 35 */6 * * *` |
| `AUTOX_SCHEDULE_EMAIL_BUDGET` | `0 */10 * * * *` | `render.yaml`: `0 5 */6 * * *` |
| `AUTOX_SCHEDULE_DETECTION_BACKFILL` | `0 */5 * * * *` | `render.yaml`, same value; stops itself once caught up |
| `AUTOX_SCHEDULE_TRANSPARENCY` | `0 15 0 * * *` (Paris) | Unset: the default |
| `AUTOX_MAIL_DAILY_LIMIT` | `300` | Unset: Brevo's free allowance |
| `AUTOX_MARKET_TRENDS_ENABLED` | `false` | By hand, `true` at go-live |
| `AUTOX_FAVOURITES_SYNC_ENABLED` | `false` | By hand, `true` at go-live |
| `AUTOX_SCHEDULE_PRICE_DROPS` | `0 5 7 * * *` (Paris) | Unset: the default |
| `AUTOX_RECOMMENDATIONS_ENABLED` | `false` | By hand, `true` at go-live |
| `AUTOX_PUSH_ENABLED` | `false` | By hand, `true` at go-live, after the two below |
| `AUTOX_PUSH_FCM_PROJECT_ID` | empty | By hand: the `autox-prod` project id |
| `AUTOX_PUSH_FCM_CREDENTIALS` | empty | By hand: the key, base64, **secret** |

The switches and the push key are not keys of `render.yaml` (it lists them in a comment), so a
Blueprint sync never turns a feature back off.
`PORT` is set by Render, and the image listens on it. Do not set `AUTOX_PORT`.

**The API description and Swagger UI are off in production.**
- **The default:** `AUTOX_API_DOCS_ENABLED` is not set, so `/v3/api-docs` and `/swagger-ui.html`
  answer 404, as any path that does not exist. The application turns both off unless the
  variable is `true`. `ApiDocsDisabledIntegrationTest` holds that default.
- **Locally:** `.env` sets it, and `.env.example` has it on.
- **To open them on the deployed API for a while:** set it to `true` in Render, redeploy, and
  remove it afterwards.
- **The site does not need them:** its client is generated from the committed
  `frontend/openapi.json`.

There is no `.env` in the image. If a required variable is missing, the API stops at
startup and the log names the variable.

**Deploys come from CI.** A push to `main` that passes the backend workflow calls Render's
deploy hook for that exact commit. Render's "After CI checks pass" is not used: it waits for
every check on the commit, including the site hosts', so one of them being blocked stopped the
API from deploying. To set it up:

1. Render → `autox-api` → **Settings** → **Deploy Hook**: copy the URL. It is a **secret**.
2. GitHub → the repository → **Settings → Secrets and variables → Actions → New repository
   secret**: name `RENDER_DEPLOY_HOOK_URL`, value the URL.
3. Render → **Settings** → **Auto-Deploy**: **Off**. `render.yaml` says the same, so a
   Blueprint sync keeps it that way.

The workflow runs only for changes under `backend/`, to `frontend/openapi.json` or to itself,
so a change to the last two redeploys the same code. Without the secret the `deploy to Render`
job fails and says so. A new URL from **Regenerate Hook** has to be put in the secret again, or
the job fails with a 401. To deploy by hand: Render → **Manual Deploy**.

## Step 4 — The demo data

The demo seed runs at startup when the `demo` profile is on. Render's free plan has no
shell and no one-off jobs, so the profile goes on for one deploy and comes off again:

1. Render → `autox-api` → **Environment** → add `SPRING_PROFILES_ACTIVE` = `demo` →
   **Save, rebuild and deploy**.
2. **Logs**: wait for the line

   ```
   Seeded 160 demo listings, 10 demo accounts and 18 demo makes. This is invented data …
   ```

   Allow **about thirty-five minutes** after startup: a 60-listing seed took about twelve
   in a local test with Render's limits, and this one is two and a half times the size —
   152 listings and their photos, each drawn, uploaded and resized into three sizes. The
   service is live and answering throughout. The site shows the listings as they are
   written; only `/actuator/health/readiness` says 503 until the seed is done.
3. **Remove `SPRING_PROFILES_ACTIVE`** → Save, rebuild and deploy. Left on, it would only
   find the data present and do nothing — but a seeder has no business staying wired to a
   live database.

The seeded sellers' passwords are random and never shown, so nobody can sign in as them.

**If the seed fails**, the log shows `Application run failed` with the reason. It is
usually storage: a wrong key, endpoint, region or bucket name. Storage is checked before
anything is written, so a misconfiguration fails cleanly.

**If the seed stops partway** — the instance restarted or was replaced before the "Seeded"
line — the site shows the listings written so far, and the next start logs "An earlier demo
seed stopped partway: N of 152 listings. Nothing seeded." It does not add to a partial seed.
Do one deploy with `AUTOX_DEMO_ACTION=remove` added (it deletes only what the seed
recorded, the unfinished draft included), then one without it. Until the "Seeded" line
appears, do not deploy, restart or save environment variables, and do not push to the
branch Render deploys from if the push changes `backend/`: each of those replaces the instance
and stops the seed again.

**To clear demo listings out of the moderation queue** (a database seeded before they were
created approved), no reset is needed either. Deploy once with `SPRING_PROFILES_ACTIVE=demo`
and no `AUTOX_DEMO_ACTION`, then remove the profile. At startup the seed approves the
listings in its ledger that are online and unreviewed, and changes nothing else. A listing a
moderator refused or removed keeps that verdict, and visitors' listings stay in the queue. The
approval is the system's, so it adds nothing to the moderation trail. The log shows:

```
Demo catalogue: complete, nothing added (18 makes).
Demo listings: approved 152 awaiting moderation, by the system; nothing else changed.
Demo data is already present (152 listings); nothing seeded.
```

A start with nothing left to approve says `Demo listings: none awaiting moderation, nothing
approved.` in its place. Running it again is harmless.

**To add the damaged demo vehicles to a seeded database**, no reset is needed: the same single
deploy with `SPRING_PROFILES_ACTIVE=demo` and no `AUTOX_DEMO_ACTION`, then remove the profile. It
creates the 8 of `DemoCatalogue.DAMAGED` that are missing, each through the real upload and
publish steps, already approved and recorded in the ledger, so a removal takes them too. Allow a
few minutes, and do not deploy again until the lines below appear. The log shows:

```
Demo damaged listings: added 8 of 8; other listings untouched.
Demo data is already present (160 listings); nothing seeded.
```

A later start says `Demo damaged listings: complete, nothing added (8 listings).` A listing is
recognised by its title among those in the ledger, so a visitor's listing can never count as one.

**To add the demo leasing offers to a seeded database**, it is the same again: one deploy with
`SPRING_PROFILES_ACTIVE=demo` and no `AUTOX_DEMO_ACTION`, then remove the profile. It creates the
12 of `DemoCatalogue.LEASED` that are missing, from the existing demo dealers, through the real
upload and publish steps, already approved and recorded in the ledger. Allow a few minutes, and do
not deploy again until the lines below appear. The second figure counts everything in the ledger,
so it depends on what the database held before. The log shows:

```
Demo leasing offers: added 12 of 12; other listings untouched.
Demo data is already present (172 listings); nothing seeded.
```

A later start says `Demo leasing offers: complete, nothing added (12 offers).` As with the damaged
vehicles, an offer is recognised by its title among those in the ledger.

**To add the market sample for Tendances du marché** (December 2026), it is the same single deploy
with `SPRING_PROFILES_ACTIVE=demo` and no `AUTOX_DEMO_ACTION`, then remove the profile. It creates the
150 listings of `DemoCatalogue.MARKET_SAMPLE`: used cars on ten popular models, five per model and
registration year over three years, from the existing demo dealers' towns, with drawn photos, through
the real upload and publish steps, already approved and recorded in the ledger. **It is additive:** no
account, make, model or existing listing is created, changed or deleted. Other steps of the same boot
change nothing on a database already up to date, and each says so in the log.

- **Time:** about three minutes on a laptop; allow **about thirty minutes** on Render's free
  instance (the 60-listing seed took twelve there). Do not deploy, restart or save variables until
  the lines below appear. If the instance is replaced partway, the next demo boot carries on where
  it stopped (the ledger counts the sample's listings); nothing needs removing.
- **Storage:** about 93 MB in Supabase (1 800 objects: three photos per listing, each with its three
  sizes), and about 2 MB in Neon. Both stay well inside the free allowances.

The log shows (the second figure counts everything in the ledger):

```
Demo market sample: added 150 of 150 listings; other listings untouched.
Demo data is already present (337 listings); nothing seeded.
```

A later start says `Demo market sample: complete, nothing added (150 listings).` The sample goes with
the rest of the demo on a removal.

**To correct a seeded database's demo listings in place** (descriptions, fields and photos made by
an older seed), it is the same single deploy with `SPRING_PROFILES_ACTIVE=demo` and no
`AUTOX_DEMO_ACTION`, then remove the profile. For each listing in the ledger it rewrites the
description, the body, doors, seats, fuel and power where they differ from the demo catalogue, and
redraws the photos in the listing's body type. Each listing is matched to its car by its title. The
photos keep their rows and storage keys; the bytes and recorded sizes change. Status, verdict and
dates are not touched, so nothing re-enters the moderation queue. Visitors' listings are never
reached. Redrawing takes a few minutes (about three for 172 listings on a laptop), after the
"Started" line; do not deploy again until the lines below appear. On the 172-listing seed of
November 2026 the log shows:

```
Demo listings corrected in place: 172 descriptions, 17 with body, doors, seats, fuel or power, 172 redrawn (516 photos); 0 not matched. Status, verdict and dates untouched.
Demo data is already present (172 listings); nothing seeded.
```

The 17 are the 16 vans, which now have four doors, and the leasing Kangoo, which was a monospace. A
redrawn listing is marked in the ledger and not redrawn again. A later start says `Demo listings:
all match the catalogue, nothing corrected (0 not matched).` A figure other than 0 for "not matched"
counts ledger listings whose title is in no demo list; they are left as they are.

**To reset the demo later** (once visitors have filled it with test listings): deploy once
with `SPRING_PROFILES_ACTIVE=demo` **and** `AUTOX_DEMO_ACTION=remove`, then once with only
the profile (seed again), then remove both. Removal deletes exactly what the seed recorded.
Listings visitors created are left alone; remove those from the moderation screen. So are
the demo makes and models those listings use: they stay as ordinary catalogue rows, and the
next seed reuses them.

A reseed creates the demo makes and models again under new ids, and browsers keep the make
list for an hour (`Cache-Control: max-age=3600` on `/reference/makes`). For up to an hour
afterwards, a visitor who loaded the site before the reseed gets no results when searching
by make or model, until they reload with the cache cleared. Reseed when nobody is looking,
or allow that hour before showing the site.

**To add catalogue makes and models to a seeded database** (entries added to
`DemoCatalogue` since it was seeded), no reset is needed. Deploy once with
`SPRING_PROFILES_ACTIVE=demo` and no `AUTOX_DEMO_ACTION`, then remove the profile. At
startup the seed inserts each make and model whose slug is absent, before it checks whether
listings are present, and writes nothing else: no listing, account or photo is created or
changed, and an existing entry is never renamed. The log shows:

```
Demo catalogue: inserted what was missing (makes: 8, models: 42); listings untouched.
Demo data is already present (152 listings); nothing seeded.
```

The numbers are for adding the eight makes of October 2026 to a database seeded before them.
A start that finds nothing to add says `Demo catalogue: complete, nothing added (18 makes).`
Running it again is harmless. The new makes reach a visitor's make list within the hour the
browser keeps it.

## Step 5 — Vercel: the site

`frontend/vercel.json` holds the build. The dashboard only needs the root directory and the
three build variables:

1. vercel.com → **Add New → Project** → import `YassineBalbali/autox`. **Project Name** sets
   the address: `<name>.vercel.app`. **Root Directory**: `frontend`. **Framework Preset**:
   Other. Leave the build and output overrides off: `vercel.json` wins over them.
2. Add these for the Production environment. They are compiled into the site, because a static
   site has no server to read them at run time. Changing one means rebuilding.

   | Variable | Value | From |
   |---|---|---|
   | `AUTOX_API_BASE_URL` | `API` — e.g. `https://autox-api-kyuo.onrender.com` | Render |
   | `AUTOX_STORAGE_ORIGINS` | `S3_ENDPOINT` — the full endpoint is fine; the build keeps its origin, `https://<ref>.supabase.co` | Supabase |
   | `AUTOX_SITE_URL` | `SITE` — e.g. `https://autox-demo.vercel.app` | Vercel |

3. **Deploy.** At the end, the build log prints the API, storage and site URLs it used, and
   the security policy. Check them there.

Three things about this build:

- **Only `main` deploys.** `git.deploymentEnabled` turns off every other branch. Its rule is
  `**`, because `*` does not match a slash, and Dependabot's branches have several. Vercel
  reads the rule from the commit it is given, so a branch cut before this file existed has no
  such rule: rebase it, or it deploys.
- **The Node version comes from `scripts/pinned-node.sh`.** Vercel offers majors only, so the
  commands in `vercel.json` fetch 24.22.1 and check its checksum. Vercel's build image has
  Java 11, the level the generator's jar is compiled for.
- **The headers are in `.vercel/output/config.json`,** written by `npm run build` from
  `vercelOutputConfig` in `scripts/security-headers.mjs`. `vercel.json` is read before the
  build, too early to know the origins in the policy, and with a Build Output folder there is
  no output directory to set.

Check the result, with `SITE` the new address:

```bash
curl -sI SITE/annonces/1       # 200, Content-Security-Policy naming API and storage, no-cache
curl -sI SITE/robots.txt       # 200, text/plain: a real file is not replaced by the app
curl -sI SITE/missing.js       # 200, the app, and no year-long Cache-Control
```

and one hashed script from the page source, which should carry `immutable`.

## Step 6 — Close the loop

Open the site. If Vercel or Render gave you a different URL from the one you planned:

- **Render → Environment**: correct `AUTOX_CORS_ALLOWED_ORIGINS`, `AUTOX_PASSWORD_RESET_URL`,
  `AUTOX_SITE_URL` and `AUTOX_JWT_ISSUER`, then save (it redeploys).
- **Vercel → Settings → Environment Variables**: correct `AUTOX_API_BASE_URL` /
  `AUTOX_SITE_URL`, then **Deployments → the latest one → Redeploy**. A rebuild is the only way
  a build-time value changes. Check that the log ends with the `[build]` lines showing the new
  values.

Supabase needs no change: it has no origin list.

A custom domain later means the same edits, with the new origin.

## Step 7 — The uptime monitor

Render puts a free service to sleep after 15 minutes without a request. Waking it is a
full cold start, about three minutes. A monitor keeps it awake:

- **URL: `API/actuator/health/liveness`** — not `/actuator/health`. The full health check
  queries the database, so a ping every ten minutes would wake Neon every ten minutes, all
  month (see below). Liveness answers from memory.
- Interval: 10 minutes. Method GET; it answers 200 and `{"status":"UP"}`.

A month of one service always on is about 730 of the 750 free instance-hours Render gives a
workspace. Anything else free in the same workspace will run out of hours.

Keeping the API awake also keeps its twelve-hourly storage check running (step 2).

## Step 8 — Check that the rate limits cannot be dodged

Every throttle keys on the client's address: registration, sign-in, password reset and the
public read limit. Render passes requests through Cloudflare and then its own proxy.
Neither part of its `X-Forwarded-For` can be used: the front holds whatever the client
wrote, and the last untrusted entry is a Cloudflare edge that thousands of visitors share.
Render overwrites `True-Client-IP` with the real address. The API reads that header
(`AUTOX_CLIENT_IP_HEADER`), and only on connections from a private-network proxy.
`ClientAddressIntegrationTest` covers this locally; this check proves it on Render.

From a terminal (Git Bash works), with your `API`:

```bash
API=https://autox-api-kyuo.onrender.com
curl -s https://api64.ipify.org; echo     # your own address, as the internet sees it

for i in 1 2 3 4 5 6; do
  curl -s -o /dev/null -w "attempt $i: %{http_code}\n" -X POST "$API/api/v1/auth/register" \
    -H 'Content-Type: application/json' \
    -H "X-Forwarded-For: 198.51.100.$i" \
    -H "True-Client-IP: 198.51.100.$i" \
    -H "X-Real-IP: 198.51.100.$i" \
    -d '{"email":"xff-check@autox.test","password":"correct-horse-battery","role":"PARTICULIER","displayName":"XFF check","countryCode":"FR","locale":"fr-FR"}'
done
```

**Expected:** `201`, then `409` four times (the address is taken), then **`429`**. Five
attempts an hour per address, and every attempt counts, whatever it forged.

Then in **Neon → SQL Editor**:

```sql
SELECT scope, scope_key, event_count FROM throttle_counter WHERE scope = 'REGISTRATION_IP';
```

**Expected:** one row whose `scope_key` is **your address** from the first command. An
IPv6 address appears as its /64 (`2a01:e0a:1:2:0:0:0:0/64`). There is no row for `198.51.100.x`.

**On the live deployment** (2026-10-18), against `https://autox-api-kyuo.onrender.com`, the
answers were `201`, `409`, `409`, `409`, `429`, `429`: refused on the fifth attempt, not the
sixth, because one registration from the same address had already counted that hour. The
forged addresses changed nothing. If they had been believed, each attempt would have been
counted under a different address and none would have been refused.

If instead:

- **six answers and no `429`**, or rows for `198.51.100.x`: the forged headers are being
  believed. The limits do not hold. Stop and look at the configuration before going further.
- **one row keyed on a `10.x` or `172.x` address**: the API is not seeing `True-Client-IP`,
  and every visitor shares one bucket. Nothing can be dodged, but the limits would trip for
  everyone together. Check `AUTOX_CLIENT_IP_HEADER` is set exactly as above. If it is,
  Render's proxy is reaching the API from an address outside the private ranges Tomcat
  trusts by default. Name that address in `SERVER_TOMCAT_REMOTEIP_INTERNALPROXIES`, as a
  regular expression.

Then clean up, so your own registration is not blocked for an hour:

```sql
DELETE FROM throttle_counter WHERE scope = 'REGISTRATION_IP';
DELETE FROM app_user WHERE email = 'xff-check@autox.test';
```

## Step 9 — An administrator account

There is no endpoint that makes an administrator, on purpose:

1. On the site, **create an account** with your own email (any role).
2. **Neon → SQL Editor**:

   ```sql
   UPDATE app_user SET role = 'ADMIN' WHERE email = 'you@example.com';
   ```

   **The SQL Editor answers "No result"** for an `UPDATE`. That is not a failure: the
   editor shows rows, and an `UPDATE` returns none. To see that it worked, run:

   ```sql
   SELECT email, role FROM app_user WHERE email = 'you@example.com';
   ```

   It should show `ADMIN`. If it shows no row, the address does not match as typed:
   emails are stored in lower case, so type it in lower case.
3. **Sign out and in again**: the role travels in the access token. "Administration" then
   appears in the account menu. The queue holds only what visitors published: seeded listings
   are created approved, and are under "En ligne".

## Step 10 — Check from outside

- `curl -s -o /dev/null -w '%{http_code}' API/v3/api-docs`, and the same for
  `API/swagger-ui.html`: expect `404` for both.
- `https://securityheaders.com/?q=SITE` — expect an A, with a Content-Security-Policy.
- Open a listing link directly in a new tab, and paste one into a messaging app. It should
  load, and the preview should show the AutoX card.
- The browser console on the home page, a listing, and the photo step of "Vendre": no
  red. The photo step is the only place the browser uploads to Supabase, so it is the real
  test of step 2's CORS check and of `AUTOX_STORAGE_ORIGINS`.

---

## Keeping Neon inside its allowance

The free plan's 100 CU-hours a month cover a 0.25 CU compute for about 400 hours. A month
has 730. **Neon must therefore sleep for most of the month**, and three things would keep it awake:

| What | How it is prevented |
|---|---|
| The connection pool pinging its open connections every two minutes | `AUTOX_DB_POOL_MIN_IDLE=0`, `AUTOX_DB_IDLE_TIMEOUT_MS=60000`: the pool empties after a minute idle |
| The background sweeps, every 10 and 15 minutes | Every 6 hours (`AUTOX_SCHEDULE_*`); the transparency figures once a night; held listings hourly |
| Detection's catch-up, every 5 minutes | Stops for good once a run finds nothing left (a flag in memory); runs again only for a few minutes after a deploy or restart |
| The email poller, every 30 seconds | It asks the database only when mail is known to be waiting or due, or every 6 hours (`docs/email.md`) |
| Saved searches' alerts | One run a day, at 7:00 Paris time, and nothing in between (`docs/saved-searches.md`) |
| Health checks that query the database | Render and the uptime monitor both use `/actuator/health/liveness`, which does not |

The storage check does not touch Neon: it talks to Supabase only.

With all of these in place, Neon wakes for visitors and a few dozen short jobs a day.

**Estimate with no visitors.** Neon suspends after five idle minutes and the pool lets go of
its connection after one, so each wake costs about six minutes of compute. The uptime monitor
(step 7) keeps the API awake, so every job runs on time:

| Job | Wakes a day |
|---|---|
| Held listings, hourly at :35 (the suspension ends share four of them) | 24 |
| E-mail budget (:05) and auth maintenance (:17, which the 00:15 transparency run shares), every 6 hours | 8 |
| Listing expiry, image cleanup and the e-mail poller's fallback, every 6 hours from startup | up to 12 |
| Saved-search alerts (07:00) and retention (04:20) | 2 |
| Detection's catch-up, once done | 0 |

About 46 wakes, so roughly 4.5 hours a day, **about 140 hours a month: some 35 of the 100
CU-hours** at 0.25 CU. Visitors add to it. Before these schedules, the catch-up every five minutes
alone would have kept Neon awake all month (730 hours, about 180 CU-hours).

Without the uptime monitor, Render puts the API to sleep after 15 minutes without a request
and no job runs while it sleeps: Neon would use less, but a held listing's statement, like every
other job, would wait for the next visitor. Check
**Neon → Billing/Usage** after the first week. If compute hours climb by a few each day
with no visitors, something is holding a connection open.

The first request after Neon has slept waits under a second while it resumes. That is
the price, and on a demo it is the right one.

## What would have broken, and what changed

These are the parts of the earlier configuration that would have failed, or quietly
misbehaved, on these services. Each is fixed in the repository. The list is here so the
reason for each setting is not lost.

| Problem | Fix |
|---|---|
| The API listened on `AUTOX_PORT` (8080). Render routes to `PORT` (10000) | The image passes `PORT` to the server |
| The client address came from the **first** value of `X-Forwarded-For` — client-written on Render, so every rate limit could be dodged | Tomcat's own proxy handling (`native`), trusting private-network proxies only, reading Render's `True-Client-IP` |
| Hikari's idle connections, the sweeps and a database health check would have kept Neon awake and spent its month's compute in about two weeks | The settings above |
| A free Supabase project pauses after a week without database activity, which a quiet demo can reach | A bucket check every twelve hours (step 2) |
| Without a fallback rule, every deep link (`/annonces/…`) would have been a 404 | `npm run build` writes Vercel's routes: a path with no file behind it gets the app, with a 200 |
| The JVM's defaults in 512 MB: a heap too small for image work, and nothing bounding the rest | Memory flags in the Dockerfile, measured below |
| 200 Tomcat threads | `SERVER_TOMCAT_THREADS_MAX=20` |
| The demo seed, run against the demo's dealer cap of 3, stopped at the first dealer's fourth listing and left a half-seed that later starts skipped | The seed's own accounts are uncapped |
| The seed wrote rows before checking storage, so a storage fault failed it halfway | Storage is checked first |
| A missing variable's startup error told the operator to create a `.env` | It says to set the variable in the service's environment, then gives the local advice |

**Storage client settings, checked against Supabase.** Supabase's documentation lists
checksums (`x-amz-checksum-*`) as unsupported, and current AWS SDKs send them by default,
alongside a chunked upload encoding some S3-compatible stores reject. Both were tested
against Supabase's own storage server (`supabase/storage-api` v1.74.0, the version its
self-hosted setup pins). The test ran with the SDK version AutoX ships, over HTTPS, behind
a gateway that strips `/storage/v1` and sets `X-Forwarded-Prefix` as Supabase's gateway does:

- Put, get, head, delete and batch delete all worked, with chunked encoding on or off and
  with checksums at the default or only when required. Every object read back byte for byte.
- Presigned PUT signed over `Content-Type` and `Content-Length`, as AutoX signs it, and
  presigned GET both worked, with `/storage/v1/s3` inside the signed path.

The configuration keeps chunked encoding off, the one setting that works on every store
tried. What the local test cannot reproduce is hosted Supabase's gateway, and with it CORS;
step 2's check covers that.

**Measured locally** with Render's limits (`--memory=512m --cpus=0.1`, no `.env`, the
variables above):

- startup in 145–195 seconds;
- the full seed in about twelve minutes, at roughly twelve seconds a listing;
- memory peaking at about 340 MB of the 512 during the seed;
- the pool down to zero database connections a minute after the last request, and a
  liveness ping opening none;
- the forged-header check of step 8 answering 201, 409 ×4, 429.

## What the demo will and will not do

- **No email is sent.** "Mot de passe oublié" accepts the request and nothing arrives. The
  link is written to the API's log, which only you can read on Render. Accounts are not
  for real use, and the footer says so on every page.
- **Anything a visitor publishes is public at once**, photos included, and is reviewed
  afterwards. The caps bound how much; the moderation screen removes it. There is no
  setting that turns publishing off.
- **Cold starts.** If the monitor stops, the first visitor waits for a full start (about
  three minutes). If Neon is asleep, the first query waits about a second. If Supabase has
  paused, photos are missing until it is resumed.
- **No preview deployments.** Vercel deploys `main` only. A preview's URL would not be in `AUTOX_CORS_ALLOWED_ORIGINS` anyway, so it could not reach
  the API.
- **No Swagger UI on the deployed API.** It is off unless `AUTOX_API_DOCS_ENABLED=true` (see
  step 3). The API is described in the repository, in `frontend/openapi.json`, and Swagger UI
  runs locally.

See `docs/weaknesses.md` for the rest, most of which matters only with real users.
