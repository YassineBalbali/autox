# Before a real launch

What must be true before AutoX opens to real users. Each line says where it was decided; none of
them blocks the demo.

| # | Item | Why | Where decided |
|---|---|---|---|
| 1 | **A second trusted moderator** with an administrator account. | An appeal is decided by someone other than the moderator who took the decision (DSA Art. 20). With one administrator, that person may decide their own appeals, and `statement_of_reasons.same_moderator` records it; that is acceptable for the demo only. | Owner, December 2026 (after M2); `docs/frontend-decisions.md`, « Notices and appeals » |
| 2 | **A lawyer confirms the small-enterprise status.** | It is why there is no job sending decisions to the EU transparency database; the data stays exportable in its format. | `docs/trust-safety-plan.md`, D10 |
| 3 | **A legal review** of the assistant's disclosure, the privacy page, the terms and the financing and leasing mentions. | Written by a developer from a reading of the texts. | `docs/weaknesses.md` (legal review), `docs/assistant-plan.md` |
| 4 | **The e-mail volume against Brevo's free tier** (300 a day). | Each moderation decision sends one to three e-mails; a refused e-mail is a person not told. | `docs/trust-safety-plan.md`, D8 |
| 5 | **Detection measured on real decisions.** | The M3 figures come from the demo set and scams written by us (`docs/trust-safety-plan.md` §1.5). Holding listings (M5) is built on those figures: before launch, check on real decisions how many held listings moderators publish, and raise the thresholds if it is more than a few. | `docs/trust-safety-plan.md` §1.4 |
| 6 | **`AUTOX_CONTACT_KEY` set, and kept.** | It keys the phone and e-mail digests of detection (S6). Set by hand in the Render dashboard (`sync: false`), at least 32 bytes (`openssl rand -base64 48`), with a copy kept in a password manager; never change it unless it leaked: the backfill rehashes live accounts, but the digests kept for deleted suspended accounts are lost. | `docs/deployment.md` |
| 7 | **`AUTOX_LAUNCH_DATE` set on the launch day.** | Until it is, the « Transparence » page labels every figure « Période de démonstration »; set it, the figures of the launch year start that day, without the test accounts' activity. | `docs/trust-safety-plan.md` §7 |
| 8 | **Trusted flaggers designated, if any.** | Only bodies designated under DSA Art. 22, or partners checked by hand; the flag is on the account page. | `docs/trust-safety-plan.md` §7 |
