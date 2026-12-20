# The test configuration shadowing, and what it was hiding

`src/test/resources/application.yml` was renamed to `application-test.yml`, so the suite now
runs against the production configuration with the test profile layered on top. This records
what the old arrangement was, what it concealed, and what turned out to be fine.

## What was wrong

Both files were called `application.yml`. Spring Boot loads `optional:classpath:/application.yml`
and takes the **first** match on the classpath; under Maven, `target/test-classes` precedes
`target/classes`. So the test file did not extend the production configuration — it
**replaced** it, entirely. Every setting production declared and the test file did not was
running on a framework default, and nothing anywhere said so.

The old file carried a comment explaining this, which made it look deliberate. It was not a
design; it was a name collision that had been rationalised.

Now, with `application-test.yml` and `@ActiveProfiles("test")`, Spring loads the main file
first and the profile file over it, **key by key**. `ConfigurationLayeringIntegrationTest`
asserts both directions: that production values reach the tests, and that the test profile's
deliberate deviations still win. The second half matters as much as the first — inheriting
everything would mean the suite had quietly stopped using its own fixtures, which is the same
class of bug in the other direction.

## What the suite was silently not testing

Ordered by how much it mattered.

### `spring.jpa.open-in-view: false` — the one with teeth

**Tests ran with open-in-view enabled. Production runs with it disabled.**

With it enabled, the persistence session stays open through response rendering, so a DTO that
lazily loads an association *during serialisation* works. With it disabled, the same code
throws `LazyInitializationException`. This is the classic Hibernate production-only failure,
and for the whole life of the project the suite was configured so that it could not catch it.

The startup warning saying so — *"spring.jpa.open-in-view is enabled by default. Therefore,
database queries may be performed during view rendering"* — was in the output of every single
test run.

**Outcome: no bug was hiding behind it.** All 228 tests passed with it correctly disabled at
the time of the change (231 now). The
DTOs map eagerly in the service layer, and `ListingService.respond` and the search projections
were already built that way. So this was a real hole in the suite's reach rather than a real
defect in the application — but it was luck that it was empty, not design, and it is now
closed.

### `server.forward-headers-strategy: framework` — a whole behaviour was unreachable

This is the setting that makes Spring treat `X-Forwarded-For` as the client address. Both
throttles key on that address; docs/development.md has a deployment warning entirely about it; the
IPv6 `/64` masking exists because of it. **No test could reach any of it**, because the
setting lived in a file the suite never read.

`PublicRateLimitIntegrationTest.forwardedAddressIsTheKey` now covers it: three requests
carrying `X-Forwarded-For: 203.0.113.7` exhaust that address's budget, the counter row is
keyed on the forwarded address rather than the socket's, and a second forwarded address is
unaffected.

### `spring.jackson.default-property-inclusion: non_null` — assertions against the wrong bodies

Production omits null fields; the tests saw Jackson's default, which includes them. So every
response-body assertion in the suite was made against a JSON shape **the API does not
produce**. A registration-created session, for instance, really returned
`"deviceLabel": null` in tests and omits the key entirely in production.

No assertion happened to depend on the difference, so nothing broke. That is worth being
uncomfortable about rather than relieved by: `jsonPath(...).doesNotExist()` was a weaker
assertion than it looked, and any future test pinning an exact body would have been pinning a
fiction.

### `spring.jpa.properties.hibernate.jdbc.time_zone: UTC`

Absent in tests, so Hibernate bound timestamps in the JVM's default zone (Europe/London on
this machine) rather than UTC. Benign **only** because every timestamp column is `TIMESTAMPTZ`
and every mapped field is an `Instant`, which carries no zone ambiguity. The day something is
mapped as `LocalDateTime`, this would have become an off-by-an-hour expiry bug reproducible in
exactly one of the two environments.

### `management.*` — how the problem was found

The health probe groups were configured in production and had no effect in tests. Rather than
investigate, the previous session duplicated the block into the test file to make the test
pass. That duplication worked and was the wrong fix; it is now deleted, and the block is
inherited.

### `spring.mvc.problemdetails.enabled` and `server.error.include-message/stacktrace: never`

Absent in tests. These govern responses produced by the **framework** rather than by
`ApiExceptionHandler` — an unroutable path, a malformed body, a wrong method. The application
handles most of those itself, so the blast radius was small, but "small" was not something
anyone had checked.

### Storage TTLs and region — matched by coincidence

The old test file had **no `autox.storage` block at all**. `@DynamicPropertySource` supplied
the endpoint, credentials, bucket and path-style flag from the MinIO container; everything
else — region, `upload-url-ttl`, `read-url-ttl`, `public-base-url` — was simply unset, and
came from `StorageProperties`' compact-constructor fallbacks.

Those fallbacks happen to be identical to the production YAML (`us-east-1`, 15 minutes, 6
hours). So the values agreed, by coincidence rather than by configuration. Changing a TTL in
`application.yml` would not have changed what the tests exercised.

## What turned out not to matter

Worth recording so nobody re-investigates:

- **`spring.web.locale: en` / `locale-resolver: fixed`.** Tests ran without these, yet
  `ErrorContractIntegrationTest` has always asserted English validation messages and always
  passed. The reason is `ValidationConfig`, which pins the interpolator to
  `Locale.ENGLISH` in Java. The YAML is belt and braces; the guarantee is in code.
- **`spring.flyway.validate-on-migrate: true`**, **`baseline-on-migrate: false`**, and
  **`spring.jackson.deserialization.fail-on-unknown-properties: false`** — all three restate
  a Spring Boot default, so their absence changed nothing.
- **`spring.datasource.hikari.maximum-pool-size: 10`** — also the default.
- **Batching and insert ordering** (`batch_size`, `order_inserts`, `order_updates`) —
  performance, not behaviour.

## The trap in making the change

Renaming the file in `src/` does **not** remove the copy Maven already placed in
`target/test-classes`. The first run after the rename therefore still loaded the stale
`application.yml`, and the full suite passed — against the old configuration, exactly as
before. The rename appeared to have worked and had done nothing.

`mvn clean test` fixes it. Because that is a fifteen-minute mistake to diagnose and an easy
one to repeat, `ConfigurationLayeringIntegrationTest.nothingShadowsTheProductionFile` asserts
that the `application.yml` on the classpath does not resolve inside `test-classes`, and its
failure message says what to do. CI runs `clean verify`, so it is immune by construction.

## Why the test profile now carries only deviations

The old file restated production values — TTLs, thresholds, image limits, content types — so
the two agreed by transcription, which is a form of agreement that expires. The new file
contains **only** what deliberately differs, each with a one-line reason:

| Deviation | Why |
|---|---|
| `spring.datasource.*` literals | Production's `${AUTOX_DB_*}` have no defaults and would fail to bind. Testcontainers overrides these at runtime anyway. |
| `spring.flyway.clean-disabled: false` | So a test could reset the schema. Never enabled in production. |
| `autox.auth.jwt-secret` | Production deliberately has no default. |
| `autox.auth.issuer` | A recognisable test issuer. |
| `login-throttle` delays in seconds | So escalation is observable without the suite sleeping. Thresholds are production's. |
| `autox.mail.provider: log` | Pinned, not inherited: production reads an environment variable, and a developer who has it set should not change what the suite tests. |
| `autox.mail.password-reset-url` | Asserted on in the reset-email test. |
| `rate-limit.enabled: false` | Every test shares one client address, so a suite-wide limit would couple unrelated test classes. One test turns it on for itself. |
| `particulier-active-limit: 2` | Reaches the quota cap in two calls instead of five. |
| `images.max-per-listing: 3` | Reaches the per-listing cap in three calls instead of twenty. |
| `logging.level` for containers | Quietens Testcontainers and Docker Java. |

Everything else — and there is a lot of it — now comes from the one copy that production uses.

---

## Continuous integration

`.github/workflows/backend.yml` runs `mvn -B --no-transfer-progress clean verify` on every
push to any branch, and on pull requests into `main`. Ubuntu runners ship with a working
Docker daemon, so Testcontainers needs no setup beyond being on a runner that has one.

Four choices worth naming:

- **`clean`, always.** Not thrift — correctness. The stale-resource trap above is precisely
  what an incremental CI build would reproduce, and CI is the one place where "it passed" has
  to mean something.
- **`verify`, not `test`.** It also packages the application, so a change that breaks the
  jar fails on the push that caused it rather than at deploy time.
- **An explicit `docker info` step.** It is an assertion, not setup: without a daemon every
  test in the suite fails with the same `ExceptionInInitializerError` from the container
  startup block, which says nothing about why. One line turns that into a readable failure.
- **Surefire reports uploaded on failure.** The XML is the only place the actual assertion
  failure is written down; the console log is truncated and interleaved. Without it a red run
  says "tests failed" and nothing more.

There is no path filter yet, because `backend/` is the whole repository. When `frontend/`
has landed, so both workflows are now path-filtered — an Angular-only change does not pay
for 231 backend tests. See docs/frontend-decisions.md.

The workflow is checked with [actionlint](https://github.com/rhysd/actionlint), which
validates the Actions schema rather than just the YAML:

```bash
docker run --rm -v "/$(pwd):/repo" -w /repo rhysd/actionlint:latest
```

---

## Running the suite in parallel

The suite took 10 to 14 minutes, locally and in CI, one class after another in one JVM.

**Four JVMs, each with its own containers.** Surefire runs the test classes in four forks
(`test.forks` in the pom); a fork takes the next class when it finishes one.
`AbstractIntegrationTest` starts PostgreSQL and MinIO once per JVM and every class in that JVM
uses them, so each fork has a database of its own. That is what makes the classes
independent: every test truncates the tables it wrote, so two classes running side by side
against one database would empty each other's. JUnit's own parallel threads would share one
JVM, and so one database, and are not used. `-Dtest.forks=1` runs the old way.

**Order.** Alphabetical, so the slowest classes, the demo seed's (about a third of the suite's
time), are under `com.autox.demo` and start early instead of finishing last.

**Fewer Spring contexts.** A context is cached and reused by every class that describes the
same configuration; a class with a configuration of its own starts a new one, about five
seconds each, now in every fork that meets it. The five classes that read their mail each
declared an identical nested configuration, which Spring counts as five configurations. They
now share `@RecordingMail`, one context. The ones left each set something that is the point
of the class, and stay: the registration, message and public rate limits switched on, the
stub language model, the demo profile with its own counts, and a real port for
`NoInternalDetailIntegrationTest` and the three proxy setups of `ClientAddressIntegrationTest`.
Because the mail classes now share one `RecordingEmailSender`, its `clear()` also undoes a
failure a test asked it to simulate.

**Password hashing at BCrypt's least cost.** Every registration and login hashes a password,
and the suite makes thousands of them: at production's cost of 12, about 250 ms of CPU each, a
large part of the suite's time, and more again with four JVMs sharing the cores. The test
profile sets `autox.auth.password-hash-cost: 4`. It is still BCrypt through the same encoder,
and a login still verifies the hash. Production sets no value and keeps the default, 12;
`ConfigurationLayeringIntegrationTest` checks both.

**Measured** (local: 8 logical cores, Docker Desktop on Windows):

| | before | after |
|---|---|---|
| `mvn clean verify`, local | 14.1 min | 6.5 min |
| CI "Build and test" step, last three runs | 8.0, 10.4, 11.6 min | not yet measured |

Each fork spends about 45 seconds starting: its containers, the migrations, the first context,
all four at once. After that the demo seed classes are the longest path, about four minutes,
most of it resizing photos.

**Docker Desktop on Windows.** Testcontainers finds Docker Desktop by checking that its named
pipe exists, and that check fails while the pipe is busy, which it is when four JVMs start at
once. A pom profile, active on Windows when `DOCKER_HOST` is not set, gives the test JVMs the
pipe's address so no check is made.

---

## Loading `.env` into the application

`mvn spring-boot:run` failed from a clean terminal with
`java.lang.IllegalArgumentException: 'url' must start with "jdbc"`, a hundred and fifty
stack frames down. `docker compose` reads `.env`; nothing else did, so the Maven process
inherited none of it.

`DotenvEnvironmentPostProcessor` now reads the same file at startup. Three things about it
are worth knowing.

**Precedence.** The source is inserted immediately *below* the real environment variables
and *above* `application.yml`:

```
system properties  >  OS environment  >  .env  >  application.yml  >  placeholder defaults
```

A real environment variable always wins, so CI, containers and production are untouched —
the file does not exist there and the loader is a no-op. Sitting above `application.yml`
makes it behave like the export it replaces rather than like a weaker default. Verified
live: `.env` sets `AUTOX_PORT=8081`, and `AUTOX_PORT=8099 mvn spring-boot:run` starts on
8099.

It is a `SystemEnvironmentPropertySource` rather than a plain map, so entries get the same
relaxed binding real environment variables get — `SPRING_PROFILES_ACTIVE` in the file works
instead of being silently inert.

**Not `spring-dotenv`.** The obvious library was last released in May 2023, registers a
`SpringApplicationRunListener` that cannot be scoped or ordered, and exposes values under an
`env.` prefix — which would have meant rewriting every `${AUTOX_*}` placeholder in the
production configuration to fix a local-development convenience. Changing how production
resolves configuration is a poor trade for seventy lines, and the fail-fast check needed a
precedence we could state and test.

**Registered in `spring.factories`, not an `.imports` file.** This cost a debugging round.
`META-INF/spring/org.springframework.boot.env.EnvironmentPostProcessor.imports` looks like
the modern form and is **silently ignored**: the `.imports` mechanism is `ImportCandidates`
and serves `@AutoConfiguration` only. `EnvironmentPostProcessor` and `FailureAnalyzer` both
come from `SpringFactoriesLoader`, which reads `spring.factories` and nothing else. No
warning, no error — the application simply started with neither hook and failed exactly as
it had before. `DotenvEnvironmentPostProcessorTest.hooksAreRegistered` asserts the keys are
in `spring.factories` *and* that no `.imports` file has been reintroduced beside them.

And the same stale-target trap as the configuration rename appeared again: deleting the
`.imports` file from `src` left a copy in `target/classes`, so the first run after the fix
still behaved as before. `mvn clean`.

## The failure message, and why the check is on properties

`RequiredConfigurationEnvironmentPostProcessor` refuses to start when configuration is
missing, and a `FailureAnalyzer` renders it as Boot's `APPLICATION FAILED TO START` report
naming each variable, what it needs, and which property it sets. It fails in nine seconds
rather than thirty-three, because it runs before Tomcat.

**It checks Spring properties, not environment variables.** The requirement is "the
application is configured", not "this variable is set" — the integration tests supply
`autox.auth.jwt-secret` from `application-test.yml` and the datasource from Testcontainers,
and never set an `AUTOX_*` variable at all. Checking variables would have failed all of
them. Checking properties asks the real question and still lets the message name the
variable that normally answers it.

**The root cause was subtler than "the variable is unset".** When a `${AUTOX_*}` placeholder
has no default and nothing supplies it, Spring hands back *the placeholder text itself* —
not `null`, not an exception. That literal then travels on as if it were a value, which is
why the symptoms were `'url' must start with "jdbc"` and, once the URL had a default,
`FATAL: password authentication failed for user "autox"`: PostgreSQL was being offered the
string `${AUTOX_DB_PASSWORD}` as a password. The check compares against the exact expected
placeholder, so a credential containing `$` is not mistaken for one.

Which surfaced a real constraint on `.env` contents, now documented in `.env.example`: a
password containing `${` is **unusable**, because Spring tries to expand it inside the
property value. Nothing in the application can rescue that — the value is broken before any
check sees it — so it is reported as not set and warned about up front.

**Defaults are split by whether the value is a credential.** `AUTOX_DB_URL` and
`AUTOX_DB_USERNAME` default to the docker-compose coordinates, so a stock local stack
starts. The four credentials have no default and will not get one: a default password is a
password in version control, and one that works locally is one that reaches a server
eventually. `defaultsCoverCoordinatesButNeverCredentials` asserts both halves against
`application.yml` itself, which is where that rule is either kept or quietly broken.

## Feature switches are pinned, whatever `.env` says

`.env` is loaded just below the real environment variables, so its values outrank
`application-test.yml`. A developer's `.env` that turned on push with FCM credentials, the
account favourites and the recommendations made five tests fail: the push tests got the
Firebase sender, and the « feature off » tests found their feature on. Only a test property
outranks the environment, so every switch production reads from an `AUTOX_*` variable (each
`*.enabled`, the assistant's eval trace and the push credentials) is now pinned in the
`@TestPropertySource` on `AbstractIntegrationTest`, at the value the suite assumes. The test
profile no longer carries any switch. A test about a feature turns it the other way with its
own `@TestPropertySource`, which wins over the base class.

`FeatureSwitchesPinnedTest` reads `application.yml` and fails when a switch is added there
and not pinned. Checked by running the whole suite from a working copy whose `.env` turns
every feature on.
