# A three-minute demo of AutoX

A walk through the live site and the Android app: what to click, and what to say. The times are a
guide; the order matters more than the seconds. Each step has a fallback if something is slow.

## Before you start (10 minutes ahead)

- [ ] **Wake the API.** Open https://autox-demo.vercel.app and wait for the listing count on the
      home page. The free instance sleeps, and its first answer can take one to three minutes.
- [ ] **On the laptop:** sign in with your own demo account (not an administrator). Keep two or
      three Peugeot 208 or Volkswagen Golf listings in Favoris and open a few others, so
      « Pour vous » has something to work from. Close the assistant panel.
- [ ] **On the phone:** the latest APK is installed and signed in with the same account. Start a
      « Vendre » draft up to the photos step, with one photo added.
- [ ] Open the tabs you will need, in order: home, `/tendances`, `/transparence`.
- [ ] Ask the assistant one question beforehand. It checks that Groq answers and the daily quota
      isn't spent.

## The script

### 0:00 – 0:20 · What AutoX is (home page)

> "AutoX is a used and new car marketplace for France: a web site and an Android app on one
> API, built alone, from the database to the release. The cars here are fictional, but everything
> else is real: accounts, photos, messages, moderation."

Point at the category tiles and the « Recherche intelligente » bar.

### 0:20 – 0:50 · Searching in plain French

Type in « Recherche intelligente »: **SUV diesel automatique moins de 15 000 €**, then press
Rechercher.

> "A language model turns the sentence into filters, but it never touches the database: the
> server checks every value before it becomes a filter. Anything it didn't understand is said, not
> guessed."

Point at the filled filters and at a « Bonne affaire » / « Prix du marché » badge on a card.

*Fallback:* if the smart search is slow, use the Marque and Budget filters; the point about the
price badge still holds.

### 0:50 – 1:30 · One listing: the price, the market, the assistant

Open a listing.

- Point at the price indicator: **« Comparé à N … de même motorisation … »**.
  > "The badge compares the car with similar listings, adjusted for age and mileage. It says how
  > many it compared with, and shows nothing when there are too few."
- Click **« Les prix des … sur AutoX »**. It opens Tendances for that model. Go back.
- Open **Assistant**, then **« Expliquer ce prix »**, then ask **« Compare avec la moins chère »**.
  > "The assistant answers from the listing's own data and the site's help pages. On questions
  > kept apart and never used for tuning, it gets 88 % right, under my 90 % target, and the
  > README says so."

*Fallback:* if the assistant says the quota is reached, say so. It is a free Groq quota, and the
page tells the user when it comes back.

### 1:30 – 1:50 · « Pour vous » (home page)

Go back to the home page and scroll to **« Pour vous »**.

> "Suggestions from my favourites and visits. The phone sends them, the server scores and forgets:
> nothing is stored. Each card says why it is there. It beats 'newest' and 'same model' overall,
> but not on mixed tastes, and ten test profiles is a small sample. The click counter will tell
> after launch."

### 1:50 – 2:25 · The Android app

Switch to the phone.

- **Favoris**: the same favourites as on the laptop, and a « Prix en baisse » line if a price
  dropped.
  > "Same account, same API, a Flutter app. Favourites are kept on the account, and price drops
  > can come as a push notification."
- **Compte → Vendre un véhicule**: the draft resumes at the photos. Tap **Suivant** to the
  summary.
  > "Selling works on the phone: six steps, photos straight to storage, the price estimate while
  > typing."
  Don't publish during the demo; go back.

*Fallback:* if the phone has no network, show the screenshots in `docs/screenshots/acheteur-android/`.

### 2:25 – 2:50 · Trust and safety (`/transparence`)

Open the **Transparence** page.

> "Fraud detection flags copied photos, bait prices and contact details of suspended accounts. It
> only ever flags: a person decides. Anyone can report a listing, even without an account;
> decisions have reasons and can be contested; the yearly figures are public here. That's the EU
> Digital Services Act, built in from the start."

### 2:50 – 3:00 · Close

> "Around 4,900 automated tests across the API, the site and the app. Every push runs them, and
> the API is only deployed when they pass. Every part that guesses was measured on a held-out set,
> and the honest figures are in the README."

## Things not to do live

- Don't sign in as an administrator on a shared screen, and don't open the admin pages.
- Don't publish a listing or send a message from the demo account. They would show to every
  visitor.
- Don't flip a server switch to show something off; the go-live runbook says why.
