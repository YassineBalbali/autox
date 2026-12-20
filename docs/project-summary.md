# AutoX: the project in one page

**AutoX** is a car marketplace for the French market, with a web site and an Android app on one
API. I built it alone, from October to December 2026: design, backend, web, mobile, deployment
and documentation.

- **Live site:** https://autox-demo.vercel.app
- **Android app:** an APK on the GitHub releases page
- **Code:** https://github.com/YassineBalbali/autox

## The problem

Buyers of used cars in France struggle to judge three things: whether a price is fair, whether a
listing is honest, and which car suits them. Sellers need a simple way to publish from a phone.
A marketplace also has legal duties under the EU Digital Services Act (DSA) and the GDPR, and
small sites often treat them as an afterthought. AutoX tries to answer all of this in one product
that a single developer can build, run on free hosting tiers, and measure honestly.

## What I built

- **The marketplace.** Used and new cars, private sellers and dealers, sale and leasing (LOA,
  LLD). Search with filters, photos, messaging, saved-search alerts by e-mail, and dealer pages
  with a « Pro vérifié » badge.
- **Price help.** A price indicator against comparable listings, adjusted for age and mileage;
  market trends per model; a valuation tool; a financing simulator.
- **Language-model features with server-side checks.**
  - A natural-language search turns a French sentence into filters.
  - An assistant explains a listing, compares cars, works out a monthly payment and answers from
    the help pages.
  - In both, the model only proposes a plan; the server validates every value before running it.
- **Recommendations.** « Pour vous » is computed on demand from favourites and recent views, and
  never stored.
- **Trust and safety.**
  - A rule-based fraud score (bait prices, copied photos, contact details of suspended accounts)
    that flags to a moderator and never decides alone.
  - Notices from anyone, reasons for each decision, appeals, trusted flaggers, repeat-offender
    handling and a public transparency page, as the DSA requires.
- **The Android app (Flutter).** Search, favourites synced with the account, selling with
  photos, messaging, push notifications, the assistant. Signed releases are built by CI from a
  git tag.
- **Operations.** CI/CD gates every deploy on the tests. Each new feature has its own on/off
  switch. A go-live runbook and a manual QA plan.

## In numbers

- **About 4,900 automated tests:** 2,545 backend, 1,864 web, 428 mobile and 43 build-script
  tests. The backend's integration tests run against real PostgreSQL and S3 storage in containers.
- **Size:** 45 database migrations, 383 commits in about eleven weeks.
- **The assistant,** measured on a held-out set never used for tuning: 88 % of turns right
  (29/33), against 99 % on the set it was tuned on. Every safety case passed in both.
- **Fraud detection on held-out cases:** 39 % of frauds caught (7/18). On tricky honest sellers,
  13 % flagged (4/30) and none blocked.
- **« Pour vous »:** precision@5 of 0.83 on held-out profiles, against 0.22 for newest listings
  and 0.67 for same model only. It doesn't beat same model on mixed tastes.
- **Web performance:** the initial bundle cut from 722 kB to 595 kB, under its 600 kB budget.

## Technologies

- **Backend:** Java 21, Spring Boot 3.5, Spring Security (JWT), JPA/JDBC, Flyway, PostgreSQL 16,
  OpenAPI.
- **Web:** Angular 22 (standalone components, signals), TypeScript, a generated API client.
- **Mobile:** Flutter, Riverpod, go_router, Firebase Cloud Messaging.
- **Services:** Groq (language models), Render, Vercel, Neon, Supabase Storage, Brevo.
- **Tooling:** Docker, GitHub Actions, Trivy, Testcontainers, Vitest.

## What I learned

- **Measure before claiming.** Each feature that guesses got a test set, and a held-out part run
  once, after tuning. The held-out figures were lower every time: 99 % became 88 %, and 83 %
  recall became 39 %. Publishing them as they are was a deliberate choice.
- **A language model is safer as a planner than as an actor.** Letting the model propose and the
  server validate turned hard-to-test free text into ordinary, testable input checks.
- **Legal duties shape the design.** Data minimisation, deletion that keeps conversations
  readable, reasons for decisions, and a person in every decision were much cheaper built in than
  added later.
- **One API, two clients.** Generating the web and mobile clients from the OpenAPI document, with
  a test that fails when it drifts, kept the site and the app in step.
- **Running on free tiers is an engineering constraint.** Cold starts, e-mail quotas, database
  compute hours and model token budgets each needed a design answer and a way to watch them.
