import { inject } from '@angular/core';
import { Router, Routes } from '@angular/router';

import { authGuard, roleGuard } from './core/auth/auth.guard';
import { UserRole } from './core/api';
import { legacySearchRedirect } from './features/search/legacy-search-redirect';

/**
 * Route table.
 *
 * <p>Every screen is lazy via `loadComponent`. On a marketplace most visitors see one
 * search page and one listing; shipping the account screens in that first download is bytes
 * a phone on 4G pays for and never uses.
 *
 * <p>Paths are French, because they are part of the interface the user reads. The two the
 * plumbing needs by name are in `auth.routes.ts`, and one of them — the password reset
 * page — has to match `autox.mail.password-reset-url` on the backend exactly, since that is
 * what the emailed link points at. So do `verifier-email` and `messages/:id`, with the paths
 * `EmailVerificationService` and `NewMessageNotifier` link to.
 *
 * <p>The home page is a way in to the search — a short form, the visitor's recent
 * searches, and shortcuts by make, budget and kind of car — and the results are at
 * `/recherche`. Every search link from before the split started with `/?`; those still
 * work, forwarded by `legacySearchRedirect`.
 */
export const routes: Routes = [
  // ---- the shop window ----------------------------------------------------

  {
    // A bare `/` is the home page; `/?marque=…` is an old search link, and the guard
    // forwards it to the results.
    path: '',
    pathMatch: 'full',
    canActivate: [legacySearchRedirect],
    title: 'AutoX · Voitures d’occasion',
    loadComponent: () => import('./features/home/home-page').then((m) => m.HomePage),
  },
  {
    // Filters, sort order and nothing else live in this route's query string — see
    // features/search/search-query.ts for the parameter names, which are a contract once
    // a link has been shared.
    path: 'recherche',
    title: 'Voitures d’occasion · AutoX',
    loadComponent: () => import('./features/search/search-page').then((m) => m.SearchPage),
  },

  {
    // New and zero-kilometre cars from professionals: the search, preset to "neuf".
    path: 'neuf',
    title: 'Voitures neuves · AutoX',
    loadComponent: () => import('./features/new-cars/new-cars-page').then((m) => m.NewCarsPage),
  },

  {
    // Tendances du marché: asking prices by model and year, and what is on sale. Public; the
    // page says so itself when the server has the feature off (docs/features-plan.md, M1).
    path: 'tendances',
    title: 'Tendances du marché · AutoX',
    loadComponent: () => import('./features/market/market-page').then((m) => m.MarketPage),
  },

  {
    // La Cote: a car's value against live listings. Public, like the listings it is made
    // from. The described car lives in the query string — see features/la-cote/la-cote.ts.
    path: 'la-cote',
    title: 'La Cote : estimer sa voiture · AutoX',
    loadComponent: () => import('./features/la-cote/la-cote-page').then((m) => m.LaCotePage),
  },

  {
    // One listing. Public, like the search. The id reaches the component as an input
    // through `withComponentInputBinding()`. No static title: the page sets its own
    // once it knows which car it is.
    path: 'annonces/:id',
    loadComponent: () => import('./features/listing/listing-page').then((m) => m.ListingPage),
  },

  {
    // The directory of professionals, and each one's page. Public, like their listings. The
    // directory's state is its query string — features/dealers/dealer-directory-page.ts.
    path: 'professionnels',
    title: 'Annuaire des professionnels · AutoX',
    loadComponent: () =>
      import('./features/dealers/dealer-directory-page').then((m) => m.DealerDirectoryPage),
  },
  {
    // The slug reaches the page as an input, and the listings' filters are its query string.
    // No static title: the page names the dealer once it knows who they are.
    path: 'professionnels/:slug',
    loadComponent: () => import('./features/dealers/dealer-page').then((m) => m.DealerPage),
  },

  {
    // « Mes favoris » and the comparison: listings kept in this browser, so public — a visitor
    // marks a heart or compares before having an account, and finds them here.
    path: 'favoris',
    title: 'Mes favoris · AutoX',
    loadComponent: () => import('./features/favourites/favourites-page').then((m) => m.FavouritesPage),
  },
  {
    // « Vus récemment »: kept in this browser only, so public too.
    path: 'vus-recemment',
    title: 'Vus récemment · AutoX',
    loadComponent: () =>
      import('./features/recently-viewed/recently-viewed-page').then((m) => m.RecentlyViewedPage),
  },
  {
    path: 'comparer',
    title: 'Comparer des annonces · AutoX',
    loadComponent: () => import('./features/compare/compare-page').then((m) => m.ComparePage),
  },

  // ---- public -------------------------------------------------------------

  {
    path: 'connexion',
    title: 'Se connecter · AutoX',
    loadComponent: () => import('./features/auth/login-page').then((m) => m.LoginPage),
  },
  {
    path: 'inscription',
    title: 'Créer un compte · AutoX',
    loadComponent: () => import('./features/auth/register-page').then((m) => m.RegisterPage),
  },
  {
    path: 'mot-de-passe-oublie',
    title: 'Mot de passe oublié · AutoX',
    loadComponent: () =>
      import('./features/auth/forgot-password-page').then((m) => m.ForgotPasswordPage),
  },
  {
    // Must stay in step with `autox.mail.password-reset-url`. The token arrives as
    // `?token=…` and reaches the component as an input through
    // `withComponentInputBinding()`.
    path: 'reinitialiser-mot-de-passe',
    title: 'Nouveau mot de passe · AutoX',
    loadComponent: () =>
      import('./features/auth/reset-password-page').then((m) => m.ResetPasswordPage),
  },

  {
    // The verification email links here (autox.mail.site-url + this path). The token arrives
    // as `?token=…`, like the reset page's. Public: the link may be opened on another device.
    path: 'verifier-email',
    title: 'Vérification de votre adresse · AutoX',
    loadComponent: () => import('./features/auth/verify-email-page').then((m) => m.VerifyEmailPage),
  },

  {
    // The price-drop e-mail's unsubscribe link: no sign-in, the token is the authority. Has to
    // match PriceDrops on the backend.
    path: 'favoris/desabonnement',
    title: 'Baisses de prix · AutoX',
    loadComponent: () =>
      import('./features/favourites/price-drop-unsubscribe-page').then((m) => m.PriceDropUnsubscribePage),
  },

  {
    // An alert e-mail's unsubscribe link: no sign-in, the token is the authority. Has to match
    // SavedSearchLinks on the backend.
    path: 'alertes/desabonnement',
    title: 'Alerte e-mail · AutoX',
    loadComponent: () =>
      import('./features/saved-searches/unsubscribe-page').then((m) => m.UnsubscribePage),
  },

  {
    // The link in a notice's confirmation e-mail (someone not signed in reported a listing).
    // No sign-in: the token is the authority. Has to match ListingReportService on the backend.
    path: 'signalement/confirmer',
    title: 'Signalement · AutoX',
    loadComponent: () =>
      import('./features/moderation/notice-confirm-page').then((m) => m.NoticeConfirmPage),
  },
  {
    // « Contester cette décision » in a report's outcome e-mail: the reporter contests a
    // dismissal. No sign-in. Has to match ReportNotices on the backend.
    path: 'signalement/contester',
    title: 'Contester une décision · AutoX',
    loadComponent: () =>
      import('./features/moderation/report-appeal-page').then((m) => m.ReportAppealPage),
  },

  // ---- the account section -----------------------------------------------
  //
  // A routed layout with the screens as children. The sidebar is rendered once and stays
  // put while the content changes, `authGuard` is declared once instead of four times,
  // and the profile is loaded once for the whole section rather than per screen.

  {
    path: 'mon-compte',
    canActivate: [authGuard],
    loadComponent: () =>
      import('./features/account/account-layout').then((m) => m.AccountLayout),
    children: [
      {
        path: '',
        title: 'Mon compte · AutoX',
        loadComponent: () =>
          import('./features/account/profile-page').then((m) => m.ProfilePage),
      },
      {
        path: 'mot-de-passe',
        title: 'Changer mon mot de passe · AutoX',
        loadComponent: () =>
          import('./features/account/change-password-page').then((m) => m.ChangePasswordPage),
      },
      {
        path: 'sessions',
        title: 'Appareils connectés · AutoX',
        loadComponent: () =>
          import('./features/account/sessions-page').then((m) => m.SessionsPage),
      },
      {
        // The moderation decisions about the person (DSA Art. 17), and each one in full.
        path: 'decisions',
        title: 'Décisions de modération · AutoX',
        loadComponent: () => import('./features/account/decisions-page').then((m) => m.DecisionsPage),
      },
      {
        path: 'decisions/:id',
        title: 'Décision de modération · AutoX',
        loadComponent: () => import('./features/account/decision-page').then((m) => m.DecisionPage),
      },
      {
        // A copy of the account's data, and deleting the account.
        path: 'donnees',
        title: 'Mes données · AutoX',
        loadComponent: () => import('./features/account/my-data-page').then((m) => m.MyDataPage),
      },
      {
        // ADMIN is included because an administrator has to be able to see a dealer's own
        // screens to support them, and excluding the role here would be a guard that says
        // "no" to the one account that is allowed everything.
        path: 'entreprise',
        canActivate: [roleGuard(UserRole.PROFESSIONNEL, UserRole.ADMIN)],
        title: 'Informations de l’entreprise · AutoX',
        loadComponent: () =>
          import('./features/account/company-page').then((m) => m.CompanyPage),
      },
    ],
  },

  // ---- selling ------------------------------------------------------------
  //
  // Create and edit are one component: the editor takes the listing's id from the route
  // when there is one, and the step from `?etape=`. Saving the draft on the create route
  // navigates to the edit route, so a reload continues with the draft.

  {
    path: 'vendre',
    canActivate: [authGuard],
    title: 'Déposer une annonce · AutoX',
    loadComponent: () =>
      import('./features/seller/listing-editor-page').then((m) => m.ListingEditorPage),
  },
  {
    // Alert e-mails link here: SavedSearchLinks on the backend.
    path: 'mes-recherches',
    canActivate: [authGuard],
    title: 'Mes recherches · AutoX',
    loadComponent: () =>
      import('./features/saved-searches/my-searches-page').then((m) => m.MySearchesPage),
  },
  {
    path: 'mes-annonces',
    canActivate: [authGuard],
    title: 'Mes annonces · AutoX',
    loadComponent: () =>
      import('./features/seller/my-listings-page').then((m) => m.MyListingsPage),
  },
  {
    // No static title: the editor sets its own once it knows which listing it is.
    path: 'mes-annonces/:id/modifier',
    canActivate: [authGuard],
    loadComponent: () =>
      import('./features/seller/listing-editor-page').then((m) => m.ListingEditorPage),
  },

  // ---- messages -----------------------------------------------------------
  //
  // The list is the parent and the open conversation a child, so going from one
  // conversation to the next swaps only the right-hand side and the list keeps its place.

  {
    path: 'messages',
    canActivate: [authGuard],
    title: 'Messages · AutoX',
    loadComponent: () => import('./features/messages/messages-page').then((m) => m.MessagesPage),
    children: [
      {
        path: '',
        loadComponent: () => import('./features/messages/no-conversation').then((m) => m.NoConversation),
      },
      {
        // The id reaches the component as an input through `withComponentInputBinding()`.
        path: ':id',
        loadComponent: () =>
          import('./features/messages/conversation-view').then((m) => m.ConversationView),
      },
    ],
  },

  // ---- administration -----------------------------------------------------
  //
  // `roleGuard` also turns away a visitor with no session, so it is the only guard needed —
  // and it is a courtesy: the API refuses every call these screens make to anyone who is not
  // an administrator.

  {
    // One frame, the sidebar, and every page of the back office inside it. The guard on the
    // parent covers them all, so a page added here cannot be left out of it.
    path: 'admin',
    canActivate: [roleGuard(UserRole.ADMIN)],
    title: 'Administration · AutoX',
    loadComponent: () => import('./features/admin/admin-layout').then((m) => m.AdminLayout),
    children: [
      {
        // The landing page: what is happening on the site, with a way into the queue.
        path: '',
        pathMatch: 'full',
        title: 'Tableau de bord · AutoX',
        loadComponent: () =>
          import('./features/admin/admin-dashboard-page').then((m) => m.AdminDashboardPage),
      },
      {
        // « Modération »: one queue for reviews, reports, flags, messages and appeals.
        // The filters are in the query string: `?source=`, `?motif=`, `?vendeur=`, `?page=`.
        path: 'moderation',
        title: 'Modération · AutoX',
        loadComponent: () =>
          import('./features/admin/moderation-queue-page').then((m) => m.ModerationQueuePage),
      },
      {
        // The listings online and those taken down. `?vue=`, `?page=` and the search.
        path: 'moderation/annonces',
        title: 'Annonces · Modération · AutoX',
        loadComponent: () => import('./features/admin/moderation-page').then((m) => m.ModerationPage),
      },
      // The pages the queue replaced: an old link opens the queue on what that page showed.
      { path: 'moderation/messages', redirectTo: () => inject(Router).parseUrl('/admin/moderation?source=messages') },
      { path: 'contestations', redirectTo: () => inject(Router).parseUrl('/admin/moderation?source=contestations') },
      {
        // « Pro vérifié par AutoX »: the queue, and the decided. `?statut=` and `?page=`.
        path: 'professionnels',
        title: 'Professionnels · AutoX',
        loadComponent: () => import('./features/admin/admin-pros-page').then((m) => m.AdminProsPage),
      },
      {
        // The filters and the page number are in the query string.
        path: 'utilisateurs',
        title: 'Utilisateurs · AutoX',
        loadComponent: () => import('./features/admin/admin-users-page').then((m) => m.AdminUsersPage),
      },
      {
        path: 'utilisateurs/:id',
        title: 'Utilisateur · AutoX',
        loadComponent: () =>
          import('./features/admin/admin-user-detail-page').then((m) => m.AdminUserDetailPage),
      },
    ],
  },

  // ---- the footer's pages -------------------------------------------------
  //
  // Public, short and text only. The legal ones are written from the code: what the server
  // stores and for how long, what the browser keeps. See features/info.

  {
    path: 'a-propos',
    title: 'Qui sommes-nous · AutoX',
    loadComponent: () => import('./features/info/about-page').then((m) => m.AboutPage),
  },
  {
    path: 'comment-ca-marche',
    title: 'Comment ça marche · AutoX',
    loadComponent: () => import('./features/info/how-it-works-page').then((m) => m.HowItWorksPage),
  },
  {
    path: 'pro',
    title: 'Espace professionnel · AutoX',
    loadComponent: () => import('./features/info/pro-page').then((m) => m.ProPage),
  },
  {
    path: 'aide',
    title: 'Centre d’aide · AutoX',
    loadComponent: () => import('./features/info/help-page').then((m) => m.HelpPage),
  },
  {
    path: 'conseils-achat',
    title: 'Conseils pour acheter · AutoX',
    loadComponent: () => import('./features/info/buying-tips-page').then((m) => m.BuyingTipsPage),
  },
  {
    path: 'conseils-vente',
    title: 'Conseils pour vendre · AutoX',
    loadComponent: () => import('./features/info/selling-tips-page').then((m) => m.SellingTipsPage),
  },
  {
    path: 'mentions-legales',
    title: 'Mentions légales · AutoX',
    loadComponent: () => import('./features/info/legal-notice-page').then((m) => m.LegalNoticePage),
  },
  {
    path: 'conditions-generales',
    title: 'Conditions générales d’utilisation · AutoX',
    loadComponent: () => import('./features/info/terms-page').then((m) => m.TermsPage),
  },
  {
    path: 'confidentialite',
    title: 'Politique de confidentialité · AutoX',
    loadComponent: () => import('./features/info/privacy-page').then((m) => m.PrivacyPage),
  },
  {
    path: 'transparence',
    title: 'Transparence · AutoX',
    loadComponent: () => import('./features/info/transparency-page').then((m) => m.TransparencyPage),
  },
  {
    path: 'cookies',
    title: 'Cookies · AutoX',
    loadComponent: () => import('./features/info/cookies-page').then((m) => m.CookiesPage),
  },
  {
    path: 'signalement',
    title: 'Signaler une annonce · AutoX',
    loadComponent: () => import('./features/info/report-page').then((m) => m.ReportPage),
  },
  {
    // Where deleting an account leads: the session has gone with it.
    path: 'compte-supprime',
    title: 'Compte supprimé · AutoX',
    loadComponent: () => import('./features/info/account-deleted-page').then((m) => m.AccountDeletedPage),
  },

  // ---- internal -----------------------------------------------------------

  {
    // The design reference: every token and shared component, rendered. Public and
    // harmless — it shows nothing but the look of the site — and lazy, so it costs a
    // visitor nothing. Not linked from anywhere.
    path: 'guide-de-style',
    title: 'Guide de style · AutoX',
    loadComponent: () =>
      import('./features/styleguide/styleguide-page').then((m) => m.StyleguidePage),
  },

  // ---- outcomes -----------------------------------------------------------

  {
    path: 'acces-refuse',
    title: 'Accès refusé · AutoX',
    loadComponent: () => import('./features/errors/forbidden-page').then((m) => m.ForbiddenPage),
  },

  // An address that matches nothing gets a page that says so. Not a redirect to the home
  // page, which was the previous behaviour: that showed the visitor something other than
  // what they asked for with nothing explaining why, and made a mistyped link look as
  // though it worked.
  {
    path: '**',
    title: 'Page introuvable · AutoX',
    loadComponent: () => import('./features/errors/not-found-page').then((m) => m.NotFoundPage),
  },
];
