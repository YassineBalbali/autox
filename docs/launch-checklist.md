# Before a real launch

What must be true before AutoX opens to real users. Each line says where it was decided; none of
them blocks the demo.

| # | Item | Why | Where decided |
|---|---|---|---|
| 1 | **A second trusted moderator** with an administrator account. | An appeal is decided by someone other than the moderator who took the decision (DSA Art. 20). With one administrator, that person may decide their own appeals, and `statement_of_reasons.same_moderator` records it; that is acceptable for the demo only. | Owner, December 2026 (after M2); `docs/frontend-decisions.md`, « Notices and appeals » |
| 2 | **A lawyer confirms the small-enterprise status.** | It is why there is no job sending decisions to the EU transparency database; the data stays exportable in its format. | `docs/trust-safety-plan.md`, D10 |
| 3 | **A legal review** of the assistant's disclosure, the privacy page, the terms and the financing and leasing mentions. | Written by a developer from a reading of the texts. | `docs/weaknesses.md` (legal review), `docs/assistant-plan.md` |
| 4 | **The e-mail volume against Brevo's free tier** (300 a day). | Each moderation decision sends one to three e-mails; a refused e-mail is a person not told. | `docs/trust-safety-plan.md`, D8 |
| 5 | **Detection measured on real decisions.** | The M3 figures come from the demo set and scams written by us (`docs/trust-safety-plan.md` §1.5). Holding listings (M5) waits for the share of flags moderators uphold. | `docs/trust-safety-plan.md` §1.4 |
