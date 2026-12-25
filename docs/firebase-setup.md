# Firebase setup, for push notifications

**Who does this:** the owner, once, in the browser. It takes about 30 minutes. Nothing here
can be done from the repository, and nothing here costs money.

**What Firebase is used for:** delivering notifications to the Android app (Firebase Cloud
Messaging, "FCM"). Nothing else: no Analytics, no Crashlytics, no sign-in, no database. The
decisions are D2 and D3 in `docs/features-plan.md`.

**What you end up with:**

| Where it goes | What | Secret? |
|---|---|---|
| Your machine only: `mobile/firebase.dev.json` (git-ignored) | The development project's four app values | No, but kept out of the repository |
| Your machine only: `.env` at the repository root (git-ignored) | The development project's id and its service-account key | **The key is secret** |
| GitHub → repository **variables** | The production project's four app values | No |
| Render → `autox-api` → Environment | The production project's id and its service-account key, and the switch | **The key is secret** |
| Nowhere in the repository | Any `google-services.json`, any key file | — |

The app is built without `google-services.json`: it reads the four values at build time
(`--dart-define`), as it already reads the API's address. Without them, the app simply has no
push, and everything else works.

---

## 1. Create the two projects

Do this twice: once with the name **`autox-dev`**, once with **`autox-prod`**. Two projects so
that nothing you try on your phone or on your machine can ever reach a real user's phone (D3).

1. Go to <https://console.firebase.google.com> and sign in with your Google account.
2. **Create a project** (or **Get started with a Firebase project**).
3. Name: `autox-dev` (then, the second time, `autox-prod`). Firebase may add a suffix to the id,
   such as `autox-dev-3f2a1`: that id is what the steps below call the **project id**. Note it.
4. Accept the terms.
5. **Google Analytics: turn the switch off** ("Enable Google Analytics for this project").
   This is the most important click on this page. If you missed it, see step 5 of this guide.
6. If it asks about "Gemini in Firebase" or AI assistance, say no.
7. **Create project**, wait, then **Continue**.

**The plan:** new projects are on **Spark**, the free plan. Check it at the bottom of the left
menu: it says *Spark*. Never click *Upgrade*: nothing here needs the paid plan, and FCM is free on
Spark with no quota the site could reach.

## 2. Register the Android app in each project

In each project:

1. On the project's home page, click the **Android** icon ("Add app").
2. **Android package name:** `io.github.yassinebalbali.autox` — exactly that, it cannot be
   changed later.
3. **App nickname:** `AutoX Android` (only you see it).
4. **Debug signing certificate SHA-1:** leave it empty, or see section 3 (optional).
5. **Register app.**
6. **Download `google-services.json`.** You need four values from it (step 4 below), then you can
   delete the file. **Do not put it in the repository.**
7. Click **Next** past "Add Firebase SDK" and **Continue to console**: those steps are already done
   in the code, without the Gradle plugin.

## 3. SHA fingerprints: not needed for notifications

**FCM does not need any SHA fingerprint.** Firebase asks for one only for Google Sign-In,
phone-number sign-in, App Check and Dynamic Links, which AutoX does not use. You can skip this
section.

They are useful for one optional extra (step 7, restricting the API key to your app), and adding
them does no harm: a fingerprint is public, not a secret.

| Project | Which certificate | How you get it |
|---|---|---|
| `autox-dev` | Your **debug** keystore, which Flutter creates on your machine | In a terminal: `keytool -list -v -keystore "%USERPROFILE%\.android\debug.keystore" -alias androiddebugkey -storepass android -keypass android` (PowerShell: `$env:USERPROFILE` instead of `%USERPROFILE%`) |
| `autox-prod` | Your **release** keystore, the one in the GitHub secret `ANDROID_KEYSTORE_BASE64` | `keytool -list -v -keystore PATH\TO\autox-release.jks -alias YOUR_ALIAS` — it asks for the keystore password. The SHA-256 is the one already in the repository variable `ANDROID_CERT_SHA256` |

`keytool` comes with Java (it is in Android Studio's `jbr\bin` folder if it is not on your PATH).
Copy the lines **SHA1** and **SHA256**. To add them: Project settings (the gear) → General →
Your apps → AutoX Android → **Add fingerprint**.

## 4. The four app values

Open the `google-services.json` you downloaded (any text editor). For each project, note:

| Value | Where in the file | Name in AutoX |
|---|---|---|
| Project id | `project_info.project_id` | `AUTOX_FIREBASE_PROJECT_ID` |
| Sender id | `project_info.project_number` | `AUTOX_FIREBASE_SENDER_ID` |
| App id (starts `1:`) | `client[0].client_info.mobilesdk_app_id` | `AUTOX_FIREBASE_APP_ID` |
| API key (starts `AIza`) | `client[0].api_key[0].current_key` | `AUTOX_FIREBASE_API_KEY` |

The same values are in the console: Project settings → General → Your apps.

**These four are not secrets.** They are inside every copy of the app anyone can download, as for
any Firebase app. They are still kept out of the repository, like `AUTOX_API_BASE_URL`, so that
the repository does not decide which project a build talks to.

**Development** — create `mobile/firebase.dev.json` (git-ignored) with the `autox-dev` values:

```json
{
  "AUTOX_FIREBASE_PROJECT_ID": "autox-dev-xxxxx",
  "AUTOX_FIREBASE_SENDER_ID": "123456789012",
  "AUTOX_FIREBASE_APP_ID": "1:123456789012:android:abcdef0123456789",
  "AUTOX_FIREBASE_API_KEY": "AIza..."
}
```

and run the app with `flutter run --dart-define-from-file=firebase.dev.json`.

**Production** — GitHub → the repository → Settings → Secrets and variables → Actions →
**Variables** tab (not *Secrets*: these are public app values) → *New repository variable*, four
times, with the `autox-prod` values:

| Repository variable | Secret? | What goes in it (from the `autox-prod` `google-services.json`) |
|---|---|---|
| `AUTOX_FIREBASE_PROJECT_ID` | No | `project_info.project_id`, e.g. `autox-prod-xxxxx` |
| `AUTOX_FIREBASE_SENDER_ID` | No | `project_info.project_number`, twelve digits |
| `AUTOX_FIREBASE_APP_ID` | No | `client[0].client_info.mobilesdk_app_id`, starts `1:` |
| `AUTOX_FIREBASE_API_KEY` | No | `client[0].api_key[0].current_key`, starts `AIza` |

The tag-triggered `release` job of `.github/workflows/mobile.yml` passes them to the build with
`--dart-define`. Its *Release configuration is set* step checks them before building:

- **all four set:** the APK has push; the job summary says « Push: on »;
- **none set:** the APK is built without push (the Notifications switches for the phone are
  hidden, everything else works); the job shows a notice and the summary says « Push: off »;
- **one to three set:** the job fails before building, naming how many are missing.

The server's key never goes to GitHub: it is on Render only (step 6). Nothing new is needed in
GitHub **Secrets** for push; the existing `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`,
`ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD` sign the APK as before.

## 5. Turn off everything but messaging

In **each** project:

1. **Google Analytics:** Project settings → **Integrations** → Google Analytics. It must say
   *Enable* (meaning it is off). If it says *Manage*, open it and **Disable Google Analytics** /
   unlink it.
2. **Crashlytics, Performance Monitoring, In-App Messaging, Remote Config, App Distribution:**
   never open them, never click *Get started*. They do nothing unless the app contains their
   library, and AutoX's does not: it has `firebase_core` and `firebase_messaging` only.
3. **Data processing terms:** Project settings → **Privacy** (or *Data privacy*). Fill in a data
   protection contact if asked, and **accept the Data Processing and Security Terms**: under the
   GDPR, Google is AutoX's processor for the notification tokens, and these terms are the
   contract that says so.
4. **Data sharing:** Project settings → Integrations / Data sharing, if present: leave every
   "share with Google" option unticked.

What the app itself does (already in the code, nothing for you to do): token creation is off until
the user is signed in and has allowed notifications (`firebase_messaging_auto_init_enabled`
false), Analytics collection is switched off in the manifest even though the library is absent,
and a notification carries no message text and no name.

## 6. A key for the server (the only secret)

The API sends notifications with a **service account**: a robot account that may send FCM
messages and do nothing else. Do this in each project.

1. Check that the sending API is on: Firebase console → Project settings → **Cloud Messaging**.
   *Firebase Cloud Messaging API (V1)* must say **Enabled**. (The *legacy* API is gone; ignore
   anything about a "server key".)
2. Go to <https://console.cloud.google.com/iam-admin/serviceaccounts> and choose the project at
   the top (`autox-dev`, then `autox-prod`).
3. **Create service account**. Name: `autox-push`. **Create and continue**.
4. **Role:** type *Cloud Messaging* and choose exactly this one, and only this one:

   | Console in French | Console in English | Role id |
   |---|---|---|
   | **Administrateur de l'API Firebase Cloud Messaging** | **Firebase Cloud Messaging API Admin** | `roles/firebasecloudmessaging.admin` |

   **Not** « Administrateur Firebase Cloud Messaging (obsolète) » (*Firebase Cloud Messaging Admin
   (deprecated)*), which the list shows just next to it. That old role cannot send with the
   current API: every notification then fails with `403 PERMISSION_DENIED`, and the API's log says
   « FCM refused the request (403) — check the service account's role ». This happened during the
   final QA of December 2026. **Continue**, **Done**.

   To check or fix an existing account: <https://console.cloud.google.com/iam-admin/iam>, the
   project at the top, the `autox-push@…` line → the pencil → the role above. The key does not
   change; the next notification goes through within a minute or two.

   (The console's own *Project settings → Service accounts → Generate new private key* also
   works, but that account can administer the whole project. The one above can only send
   notifications.)
5. Click `autox-push@…` → **Keys** → **Add key** → **Create new key** → **JSON** → **Create**. A
   file downloads. **This file is a password.** Never e-mail it, never commit it, never paste it
   in a chat.
6. Turn it into one line of base64 (the variable holds it that way):
   - PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("C:\path\to\key.json"))`
   - Git Bash: `base64 -w0 /c/path/to/key.json`
7. Store a copy of the JSON in your password manager, then delete the downloaded file.

**Development** — in `.env` at the repository root (git-ignored):

```
AUTOX_PUSH_ENABLED=true
AUTOX_PUSH_FCM_PROJECT_ID=autox-dev-xxxxx
AUTOX_PUSH_FCM_CREDENTIALS=<the base64 line of the autox-dev key>
```

Without the last two lines, the API logs each notification instead of sending it, which is what
the tests and the local demo do.

**Production** — Render → `autox-api` → **Environment**:

| Variable | Value |
|---|---|
| `AUTOX_PUSH_FCM_PROJECT_ID` | the `autox-prod` project id |
| `AUTOX_PUSH_FCM_CREDENTIALS` | the base64 line of the `autox-prod` key — **secret** |
| `AUTOX_PUSH_ENABLED` | `true`, when you want push on (and the app built with the four values is out) |

If a key ever leaks: delete it on the service account's *Keys* tab, create a new one, and replace
the Render variable. Nothing else changes.

## 7. Optional: restrict the API key to the app

The app's API key is public by design. Restricting it stops anyone from using it from another
app. Only for `autox-prod`, after section 3:

1. <https://console.cloud.google.com/apis/credentials>, project `autox-prod`.
2. Open the key named *Android key (auto created by Firebase)*.
3. **Application restrictions:** *Android apps* → **Add** → package
   `io.github.yassinebalbali.autox`, SHA-1 of the **release** certificate.
4. **Save.** A debug build can then no longer use the production key, which is what you want.

## 8. Checking it works (development only, never production)

1. Start the API with the `.env` above, and the app with `firebase.dev.json`, on a phone or an
   emulator with Google Play.
2. Sign in, send a message from the app, accept the notification prompt.
3. From the site, signed in as the other party, reply. Within a minute the phone shows
   « Nouveau message — À propos de : … ». Tapping it opens the conversation.
4. Firebase console → **Messaging** shows nothing (the API sends through the V1 API, not the
   console's campaigns); the API's log line `Push … sent` is the record.
