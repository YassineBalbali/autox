import { Type } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';

import { routes } from '../../app.routes';
import { SESSION_STORAGE_KEY } from '../../core/auth/token-store';
import { FOOTER_COLUMNS } from '../../layout/site-footer';
import { COMPARISON_STORAGE_KEY } from '../../shared/listing/comparison';
import { FAVOURITES_STORAGE_KEY } from '../../shared/listing/favourites';
import { RECENTLY_VIEWED_STORAGE_KEY } from '../../shared/listing/recently-viewed';
import { MODERATION_LAYOUT_STORAGE_KEY } from '../admin/moderation-layout';
import { RECENT_SEARCHES_STORAGE_KEY } from '../search/recent-searches';
import { SELL_DRAFT_STORAGE_KEY } from '../seller/sell-draft';
import { SEARCH_VIEW_STORAGE_KEY } from '../search/view-preference';
import { AboutPage } from './about-page';
import { BuyingTipsPage } from './buying-tips-page';
import { CookiesPage } from './cookies-page';
import { HelpPage } from './help-page';
import { HowItWorksPage } from './how-it-works-page';
import { CONTACT_EMAIL } from './info-page';
import { LegalNoticePage } from './legal-notice-page';
import { PrivacyPage } from './privacy-page';
import { ProPage } from './pro-page';
import { ReportPage } from './report-page';
import { AccountDeletedPage } from './account-deleted-page';
import { SellingTipsPage } from './selling-tips-page';
import { TermsPage } from './terms-page';

/** The footer's pages: present, public, and saying what the code does. */

const LEGAL: [string, Type<unknown>][] = [
  ['mentions-legales', LegalNoticePage],
  ['conditions-generales', TermsPage],
  ['confidentialite', PrivacyPage],
  ['cookies', CookiesPage],
];
const GUIDES: [string, Type<unknown>][] = [
  ['a-propos', AboutPage],
  ['comment-ca-marche', HowItWorksPage],
  ['pro', ProPage],
  ['aide', HelpPage],
  ['conseils-achat', BuyingTipsPage],
  ['conseils-vente', SellingTipsPage],
  ['signalement', ReportPage],
  ['compte-supprime', AccountDeletedPage],
];

async function render(page: Type<unknown>): Promise<HTMLElement> {
  TestBed.resetTestingModule();
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  const fixture = TestBed.createComponent(page);
  await fixture.whenStable();
  return fixture.nativeElement;
}

const text = (root: HTMLElement) => (root.textContent ?? '').replace(/\s+/g, ' ');

describe('the footer’s pages', () => {
  it('each has a public, lazy route, and every footer entry is one of them or a working page', () => {
    for (const [path] of [...LEGAL, ...GUIDES]) {
      const route = routes.find((candidate) => candidate.path === path);
      expect(route?.loadComponent, path).toBeTypeOf('function');
      expect(route?.canActivate, path).toBeUndefined();
      expect(route?.title, path).toBeTruthy();
    }
    const pages = new Set(routes.map((route) => route.path));
    for (const item of FOOTER_COLUMNS.flatMap((column) => column.items)) {
      expect(pages.has(item.path), item.path).toBe(true);
    }
  });

  it.each([...LEGAL, ...GUIDES])('%s has one title', async (path, page) => {
    const root = await render(page);

    expect(root.querySelectorAll('h1')).toHaveLength(1);
    expect(root.querySelector('h1')?.textContent?.trim()).toBeTruthy();
  });

  it.each(LEGAL)('%s ends with the note that it is not legal advice, and is dated', async (_path, page) => {
    const root = await render(page);

    expect(root.querySelectorAll('[data-disclaimer]')).toHaveLength(1);
    expect(root.querySelector('[data-disclaimer]')?.textContent?.trim()).toBe('Ce texte n’est pas un avis juridique.');
    expect(text(root)).toContain('Dernière mise à jour');
  });

  it.each(GUIDES)('%s is not dressed as a legal text', async (_path, page) => {
    const root = await render(page);

    expect(root.querySelector('[data-disclaimer]')).toBeNull();
  });
});

describe('the contact address', () => {
  it('is a marked placeholder until it is filled in, never a made-up address', async () => {
    expect(CONTACT_EMAIL).toBeNull();
    for (const page of [LegalNoticePage, PrivacyPage, TermsPage, HelpPage]) {
      const root = await render(page);
      const placeholder = root.querySelector('[data-placeholder=contact]');
      expect(placeholder?.tagName).toBe('MARK');
      expect(placeholder?.textContent).toContain('à compléter');
      expect(root.querySelector('a[href^="mailto:"]')).toBeNull();
    }
  });
});

describe('Mentions légales', () => {
  it('names the publisher, the project’s nature, and the four hosts', async () => {
    const page = text(await render(LegalNoticePage));

    expect(page).toContain('Yassine Balbali');
    expect(page).toContain('non commercial');
    for (const host of ['Vercel Inc.', 'Render, Inc., 525 Brannan St #300, San Francisco, CA 94107', 'Neon, LLC', 'Supabase Pte. Ltd.']) {
      expect(page).toContain(host);
    }
  });
});

describe('Politique de confidentialité', () => {
  it('gives the retention rules the server applies', async () => {
    const page = text(await render(PrivacyPage));

    // AuthMaintenanceSweeper: outbox 90 days, dead credentials 30 days; refresh tokens 90 days;
    // throttle counters 24 hours; listings 60 days; search filter counts 200 days.
    expect(page).toContain('90 jours après l’envoi');
    expect(page).toContain('effacée 30 jours après son expiration');
    expect(page).toContain('Effacés 24 heures après la dernière tentative');
    expect(page).toContain('En ligne 60 jours');
    expect(page).toContain('200 jours');
  });

  it('names every processor, and says what goes to Groq and that Brevo tracks clicks', async () => {
    const page = text(await render(PrivacyPage));

    for (const processor of ['Render', 'Neon', 'Supabase', 'Vercel', 'Brevo', 'Groq']) {
      expect(page).toContain(processor);
    }
    expect(page).toMatch(/texte tapé dans la recherche intelligente.*envoyé à Groq/);
    expect(page).toContain('enregistre donc les clics');
  });

  it('points to the export and the deletion, and says what deleting the account erases and what stays', async () => {
    const root = await render(PrivacyPage);
    const deletion = root.querySelector('[data-deletion]')?.textContent?.replace(/\s+/g, ' ');

    expect(root.querySelector('a[href="/mon-compte/donnees"]')).not.toBeNull();
    expect(deletion).toContain('vos annonces et leurs photos');
    expect(deletion).toContain('« Compte supprimé », sans leur texte');
    expect(deletion).toContain('signalement en cours');
    expect(root.querySelector('[data-gap]')).toBeNull();
  });

  it('gives the retention of deleted listings and of conversations the daily sweep applies', async () => {
    const page = text(await render(PrivacyPage));

    // DataRetentionSweeper: 30 days after deletion, a year after the last message.
    expect(page).toContain('effacée 30 jours plus tard');
    expect(page).toContain('un an après son dernier message');
    expect(page).not.toContain('Sans limite de durée aujourd’hui');
  });

  it('keeps the administration log a year, as the daily sweep does', async () => {
    const root = await render(PrivacyPage);
    const row = root.querySelector('[data-retention="admin-log"]')?.textContent?.replace(/\s+/g, ' ');

    // DataRetentionSweeper.ADMIN_ACTIONS, and the trigger in V27.
    expect(row).toContain('Un an après chaque action, puis effacé');
    expect(row).not.toContain('Sans limite');
  });

  it('keeps « Pro vérifié » decisions 6 months after the account, as the daily sweep does', async () => {
    const root = await render(PrivacyPage);
    const row = root.querySelector('[data-retention="pro-verification"]')?.textContent?.replace(/\s+/g, ' ');
    const kept = root.querySelector('[data-kept="pro-verification"]')?.textContent?.replace(/\s+/g, ' ');
    const erased = root.querySelector('[data-deletion] li')?.textContent?.replace(/\s+/g, ' ');

    // DataRetentionSweeper.PRO_DECISIONS_AFTER_DELETION, and the trigger in V34.
    expect(row).toContain('puis 6 mois après sa suppression');
    expect(row).toContain('article 30');
    expect(kept).toContain('conservées 6 mois après la suppression, puis effacées automatiquement');
    expect(erased).not.toContain('décisions de vérification');
  });

  it('keeps statements of reasons a year after the decision, as the daily sweep does', async () => {
    const root = await render(PrivacyPage);
    const row = root.querySelector('[data-retention="statements"]')?.textContent?.replace(/\s+/g, ' ');

    // DataRetentionSweeper.STATEMENTS; AccountDeletionService erases them with the account.
    expect(row).toContain('Un an après la décision, puis effacées');
    expect(row).toContain('avec votre compte');
    expect(row).toContain('article 17');
  });

  it('keeps notices without an account and appeals a year after the decision, as the daily sweep does', async () => {
    const root = await render(PrivacyPage);
    const notices = root.querySelector('[data-retention="notices"]')?.textContent?.replace(/\s+/g, ' ');
    const appeals = root.querySelector('[data-retention="appeals"]')?.textContent?.replace(/\s+/g, ' ');

    // DataRetentionSweeper.NOTICES, .APPEALS, and the unconfirmed notices past their 24 hours.
    expect(notices).toContain('24 heures, puis effacé');
    expect(notices).toContain('un an après la décision');
    expect(notices).toContain('déclaration de bonne foi');
    expect(appeals).toContain('Un an après la réponse, puis effacées');
    expect(appeals).toContain('article 20');
  });

  it('says what detection reads, that a person decides, and that its score goes with the listing', async () => {
    const root = await render(PrivacyPage);
    const checks = Array.from(root.querySelectorAll('[data-detection] li strong')).map((item) => item.textContent?.trim());
    const human = root.querySelector('[data-detection-human]')?.textContent?.replace(/\s+/g, ' ');
    const row = root.querySelector('[data-retention="detection"]')?.textContent?.replace(/\s+/g, ' ');

    // The eight signals of ListingRiskScorer: S1, S3, S4, S2, S6, S5, S7, S8.
    expect(checks).toEqual([
      'Le prix',
      'Le texte',
      'Des coordonnées écrites dans l’annonce',
      'Les photos',
      'Les coordonnées du compte',
      'Le rythme de publication',
      'Des valeurs impossibles',
      'L’historique du vendeur sur AutoX',
    ]);
    // M5: the strongest cases are held, never published nor refused automatically (D3).
    expect(human).toContain('Une personne décide toujours.');
    expect(human).toContain('ne retire et ne refuse aucune annonce');
    expect(human).toContain('jamais publiée ni refusée automatiquement');
    expect(human).toContain('24 heures');
    expect(root.querySelector('[data-retention="photo-hashes"]')?.textContent).toContain('90 jours');
    expect(root.querySelector('[data-retention="contact-digests"]')?.textContent).toContain('12 mois');
    expect(human).toContain('intérêt légitime');
    // listing_risk: replaced at each scoring, deleted with the listing (ON DELETE CASCADE).
    expect(row).toContain('effacé avec elle');
    expect(root.querySelector('#detection')).not.toBeNull();
  });

  it('says what the app’s notifications keep, how long, and that Google delivers them without the text', async () => {
    const root = await render(PrivacyPage);
    const row = root.querySelector('[data-retention="push-devices"]')?.textContent?.replace(/\s+/g, ' ');
    // DataRetentionSweeper: devices unused 60 days, sent notifications after 7 days.
    expect(row).toContain('60 jours');
    expect(row).toContain('7 jours');
    expect(row).toContain('ni le texte des messages ni le nom');
    const processor = root.querySelector('[data-processor="firebase"]')?.textContent?.replace(/\s+/g, ' ');
    expect(processor).toContain('Google Ireland Limited');
    expect(processor).toContain('ni statistiques ni rapports d’erreurs');
  });

  it('says what favourites on the account keep, and that the price-drop e-mail is asked for', async () => {
    const root = await render(PrivacyPage);
    const row = root.querySelector('[data-retention="favourites"]')?.textContent?.replace(/\s+/g, ' ');
    // PriceDrops: at least 2 % and 100 €; the e-mail is off unless asked for (D11).
    expect(row).toContain('au moins 2 % et 100 €');
    expect(row).toContain('si vous l’avez demandé');
    expect(row).toContain('avec votre compte');
  });

  it('says « Pour vous » keeps nothing but a daily count of clicks', async () => {
    const root = await render(PrivacyPage);
    const row = root.querySelector('[data-retention="for-you"]')?.textContent?.replace(/\s+/g, ' ');
    expect(row).toContain('rien n’est gardé');
    expect(row).toContain('13 mois');
  });

  it('points to the CNIL', async () => {
    const root = await render(PrivacyPage);

    expect(root.querySelector('a[href^="https://www.cnil.fr"]')).not.toBeNull();
  });
});

describe('Cookies', () => {
  it('lists every key the site keeps in the browser, and only those', async () => {
    const root = await render(CookiesPage);
    const listed = Array.from(root.querySelectorAll('[data-key]')).map((row) => row.getAttribute('data-key'));

    expect(listed.sort()).toEqual(
      [
        SESSION_STORAGE_KEY,
        FAVOURITES_STORAGE_KEY,
        COMPARISON_STORAGE_KEY,
        RECENT_SEARCHES_STORAGE_KEY,
        SELL_DRAFT_STORAGE_KEY,
        SEARCH_VIEW_STORAGE_KEY,
        MODERATION_LAYOUT_STORAGE_KEY,
        RECENTLY_VIEWED_STORAGE_KEY,
      ].sort(),
    );
  });

  it('says there is no cookie and no tracking', async () => {
    const page = text(await render(CookiesPage));

    expect(page).toContain('ne dépose aucun cookie');
    expect(page).toContain('ni mesure d’audience');
  });
});

describe('Conditions d’utilisation', () => {
  it('says every restriction is explained, by a person, and that reports are acknowledged', async () => {
    const root = await render(TermsPage);
    const text = root.querySelector('[data-terms="statements"]')?.textContent?.replace(/\s+/g, ' ');

    expect(text).toContain('rubrique « Décisions »');
    expect(text).toContain('comment la contester');
    expect(text).toContain('Une personne de l’équipe de modération prend chaque décision');
    expect(text).toContain('nous vous confirmons la réception');
  });

  it('says a held listing waits for a person, is never published automatically, and is explained at 24 hours', async () => {
    const root = await render(TermsPage);
    const text = root.querySelector('[data-terms="hold"]')?.textContent?.replace(/\s+/g, ' ');

    expect(text).toContain('« en cours de vérification »');
    expect(text).toContain('jamais publiée automatiquement');
    expect(text).toContain('24 heures');
    expect(text).toContain('supprimer');
  });

  it('says how to contest a decision, once, within 6 months, before someone else, and what undoing it does', async () => {
    const root = await render(TermsPage);
    const text = root.querySelector('[data-terms="appeals"]')?.textContent?.replace(/\s+/g, ' ');

    expect(text).toContain('pendant 6 mois, une fois');
    expect(text).toContain('Un autre membre de l’équipe que celui qui a décidé');
    expect(text).toContain('l’annonce revient en ligne');
    expect(text).toContain('article 21');
  });

  it('says a listing can be reported without an account, confirmed by e-mail, in good faith', async () => {
    const root = await render(TermsPage);
    const text = root.querySelector('#moderation')?.nextElementSibling?.nextElementSibling?.textContent?.replace(/\s+/g, ' ');

    expect(text).toContain('même sans compte');
    expect(text).toContain('déclaration de bonne foi');
  });

  it('has the anchors the e-mails and decision pages link to', async () => {
    const root = await render(TermsPage);

    expect(root.querySelector('h2#interdits')).not.toBeNull();
    expect(root.querySelector('h2#moderation')).not.toBeNull();
  });
});
