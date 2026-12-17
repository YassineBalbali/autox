import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { describe, expect, it } from 'vitest';

import {
  AdminAppeal,
  AppealKind,
  BASE_PATH,
  ErrorCode,
  ListingStatus,
  ModerationAccountStep,
  ModerationActionType,
  ModerationQueueAccount,
  ModerationQueueItem,
  ModerationQueueKind,
  ModerationQueueListing,
  ModerationQueueMessage,
  ModerationQueueWhy,
  ModerationStatus,
  Restriction,
  UserRole,
  UserStatus,
} from '../../core/api';
import { ModerationQueuePage, QUEUE_PAGE_SIZE } from './moderation-queue-page';
import { late, waited } from './queue-labels';

const BASE = 'http://api.test';
const QUEUE = `${BASE}/api/v1/admin/queue`;

const { APPROVE, REJECT, REMOVE } = ModerationActionType;

const row = (kind: ModerationQueueKind, id: string, over: Partial<ModerationQueueItem> = {}): ModerationQueueItem => ({
  kind,
  id,
  why: [],
  priority: 0,
  waitingSince: new Date(Date.now() - 3 * 3_600_000).toISOString(),
  title: `Annonce ${id}`,
  openReports: 0,
  reportReasons: [],
  personName: 'Garage du Port',
  personRole: UserRole.PROFESSIONNEL,
  ...over,
});

const listingRow = (id: string, over: Partial<ModerationQueueItem> = {}) =>
  row(ModerationQueueKind.LISTING, id, { listingId: id, priceAmount: 1_290_000, currencyCode: 'EUR', ...over });

const page = (items: ModerationQueueItem[], over: object = {}) => ({
  items,
  page: 0,
  size: QUEUE_PAGE_SIZE,
  totalElements: items.length,
  hasNext: false,
  all: items.length,
  bySource: { HELD: 0, REVIEW: 1, REPORTS: 1, FLAGGED: 1, MESSAGES: 0, APPEALS: 0 },
  ...over,
});

const seller = {
  id: 'u1',
  displayName: 'Garage du Port',
  role: UserRole.PROFESSIONNEL,
  status: UserStatus.ACTIVE,
  memberSince: '2026-01-10T10:00:00Z',
  proVerification: 'APPROVED',
  listingsPublished: 12,
  listingsOnline: 9,
  removals: [{ reason: 'SUSPECTED_FRAUD', count: 1 }],
  reportsUpheld: 2,
  reportsDismissed: 1,
  suspensions: 0,
};

const listingDetail = (id: string, actions: ModerationActionType[], reports = 1): ModerationQueueListing => ({
  listing: {
    listing: {
      id,
      status: ListingStatus.ACTIVE,
      moderationStatus: ModerationStatus.NOT_REVIEWED,
      title: `Annonce ${id}`,
      description: 'Véhicule en Espagne, paiement par Western Union avant livraison.',
      priceAmount: 1_290_000,
      currencyCode: 'EUR',
      images: [],
    },
    seller: { id: 'u1', displayName: 'Garage du Port', email: 'garage@autox.test' },
    allowedActions: actions as unknown as Set<ModerationActionType>,
    trail: [],
    editedSinceReview: false,
    demo: false,
    risk: {
      score: 65,
      flagged: true,
      computedAt: '2026-12-14T09:00:00Z',
      reasons: [{ signal: 'SCAM_PHRASE' as never, code: 'S3', weight: 40, text: 'Formule d’arnaque : « western union »', phrase: 'Western Union', accounts: [] }],
    },
  },
  reports: Array.from({ length: reports }, (_, index) => ({
    reportId: `r${index}`,
    reason: 'SCAM',
    note: 'Demande un virement.',
    reportedAt: '2026-12-13T10:00:00Z',
    reporterName: 'Camille Martin',
    account: true,
    goodFaith: true,
    trustedFlagger: false,
    record: { total: 4, upheld: 3, dismissed: 1 },
  })),
  seller,
});

const messageDetail: ModerationQueueMessage = {
  message: {
    reportId: 'mr1',
    reason: 'SCAM' as never,
    sender: { id: 'u1', displayName: 'Garage du Port', role: UserRole.PROFESSIONNEL },
    reporter: { id: 'u2', displayName: 'Camille Martin', role: UserRole.PARTICULIER },
    listing: { id: 'l9', title: 'Peugeot 308' },
    messageId: 'm1',
    context: [
      { id: 'm0', senderId: 'u2', body: 'Toujours disponible ?', reported: false, sentAt: '2026-12-13T09:00:00Z' },
      { id: 'm1', senderId: 'u1', body: 'Payez par coupon PCS.', reported: true, sentAt: '2026-12-13T09:05:00Z' },
    ],
  },
  reports: [
    {
      reportId: 'mr1',
      reason: 'SCAM',
      reportedAt: '2026-12-13T10:00:00Z',
      reporterName: 'Camille Martin',
      account: true,
      goodFaith: true,
      trustedFlagger: false,
      record: { total: 1, upheld: 0, dismissed: 0 },
    },
  ],
  author: seller,
};

const accountDetail: ModerationQueueAccount = {
  account: { ...seller, id: 'u7', displayName: 'Auto Express', removals: [{ reason: 'SUSPECTED_FRAUD', count: 2 }] },
  suggestions: [{ step: ModerationAccountStep.WARN, since: '2026-12-12T10:00:00Z' }],
  countedRemovals: [
    { statementId: 's1', refused: true, listingId: 'l1', title: 'Golf 7 GTI', reason: 'SUSPECTED_FRAUD', decidedAt: '2026-11-02T10:00:00Z' },
    { statementId: 's2', refused: false, listingId: 'l2', title: 'Clio 5', reason: 'SUSPECTED_FRAUD', decidedAt: '2026-12-12T10:00:00Z' },
  ],
  reportsDecided: { decided: 0, upheld: 0 },
  steps: [],
  trustedFlagger: false,
};

const appeal: AdminAppeal = {
  id: 'a1',
  kind: AppealKind.DECISION,
  submittedAt: '2026-12-12T10:00:00Z',
  appellantName: 'Garage du Port',
  text: 'Deux véhicules distincts.',
  contested: 'Annonce refusée',
  decidedByYou: false,
  anotherModeratorMustDecide: false,
};

/**
 * « Modération »: one list, the detail beside it, and each decision to its endpoint — never
 * several at once.
 */
describe('ModerationQueuePage', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let router: Router;
  let root: HTMLElement;

  const settle = () => harness.fixture.whenStable();
  const open = (url: string): TestRequest[] =>
    backend.match((request) => request.url === url).filter((request) => !request.cancelled);
  const text = () => (root.textContent ?? '').replace(/\s+/g, ' ');
  const key = (code: string) => document.dispatchEvent(new KeyboardEvent('keydown', { key: code, bubbles: true }));

  async function visit(url = '/admin/moderation'): Promise<void> {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([{ path: 'admin/moderation', component: ModerationQueuePage }], withComponentInputBinding()),
        { provide: BASE_PATH, useValue: BASE },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    harness = await RouterTestingHarness.create(url);
    root = harness.fixture.nativeElement;
    await settle();
    open(`${BASE}/api/v1/reference/countries`).forEach((request) =>
      request.flush([{ code: 'FR', currencyCode: 'EUR', currencyMinorUnit: 2 }]),
    );
  }

  /** The list, then the first row's detail, which opens by itself on a wide screen. */
  async function show(items: ModerationQueueItem[], first?: object, url = '/admin/moderation', over: object = {}) {
    await visit(url);
    open(QUEUE)[0].flush(page(items, over));
    await settle();
    if (first) {
      answerDetail(items[0], first);
      await settle();
    }
  }

  function answerDetail(item: ModerationQueueItem, body: object) {
    const path = { LISTING: 'listings', MESSAGE: 'messages', APPEAL: 'appeals', ACCOUNT: 'accounts' }[item.kind];
    open(`${QUEUE}/${path}/${item.id}`)[0].flush(body);
  }

  const rows = () => Array.from(root.querySelectorAll('[data-row]')).map((element) => element.getAttribute('data-row'));
  const chips = (rowKey: string) =>
    Array.from(root.querySelectorAll(`[data-row="${rowKey}"] .chip`)).map((chip) => chip.textContent?.replace(/\s+/g, ' ').trim());
  const button = (action: string) => root.querySelector(`[data-action=${action}]`) as HTMLButtonElement;

  describe('the list', () => {
    it('asks for the whole queue, and filters from the address', async () => {
      await visit();
      expect(open(QUEUE)[0].request.params.keys()).toEqual(['page', 'size']);

      await visit('/admin/moderation?source=signalees&motif=SCAM&vendeur=pro&page=2');
      const request = open(QUEUE)[0];
      expect(request.request.params.get('source')).toBe('REPORTS');
      expect(request.request.params.get('reason')).toBe('SCAM');
      expect(request.request.params.get('role')).toBe('PROFESSIONNEL');
      expect(request.request.params.get('page')).toBe('1');
    });

    it('ignores a filter it does not know', async () => {
      await visit('/admin/moderation?source=tout&motif=<b>&vendeur=robot');
      expect(open(QUEUE)[0].request.params.keys()).toEqual(['page', 'size']);
    });

    it('shows each row with why it is here, in the API’s order', async () => {
      await show([
        listingRow('a', { why: [ModerationQueueWhy.FLAGGED, ModerationQueueWhy.PENDING_REVIEW], riskScore: 65 }),
        listingRow('b', { why: [ModerationQueueWhy.REPORTED], openReports: 2, reportReasons: ['MISLEADING', 'SCAM'] }),
        row(ModerationQueueKind.APPEAL, 'c', { why: [ModerationQueueWhy.APPEAL], excerpt: 'Deux véhicules distincts.' }),
        row(ModerationQueueKind.MESSAGE, 'd', { why: [ModerationQueueWhy.MESSAGE_REPORTED], openReports: 1, reportReasons: ['SCAM'], excerpt: 'Payez par coupon PCS.' }),
        listingRow('e', { why: [ModerationQueueWhy.EDITED] }),
      ]);

      expect(rows()).toEqual(['LISTING:a', 'LISTING:b', 'APPEAL:c', 'MESSAGE:d', 'LISTING:e']);
      expect(chips('LISTING:a')).toEqual(['Score 65', 'À vérifier']);
      expect(chips('LISTING:b')).toEqual(['2 signalements', 'Annonce trompeuse', 'Arnaque']);
      expect(chips('APPEAL:c')).toEqual(['Contestation']);
      expect(chips('MESSAGE:d')).toEqual(['Message signalé', 'Arnaque']);
      expect(chips('LISTING:e')).toEqual(['Modifiée après validation']);
      expect(root.querySelector('[data-row="MESSAGE:d"]')?.textContent).toContain('« Payez par coupon PCS. »');
      expect(root.querySelector('[data-row="LISTING:a"]')?.textContent).toMatch(/12\s900/u);
      expect(root.querySelector('[data-row="LISTING:a"] .queue__age')?.textContent?.trim()).toBe('3 h');
    });

    it('offers each source as an address with its count, keeping the other filters', async () => {
      await show([listingRow('a')], undefined, '/admin/moderation?vendeur=pro');
      const links = Array.from(root.querySelectorAll('.queue__source')).map((link) => [
        link.getAttribute('data-source'),
        link.getAttribute('href'),
        link.querySelector('.queue__source-count')?.textContent,
      ]);

      expect(links[0]).toEqual(['tout', '/admin/moderation?vendeur=pro', '1']);
      expect(links[1]).toEqual(['retenues', '/admin/moderation?source=retenues&vendeur=pro', '0']);
      expect(links[2]).toEqual(['a-verifier', '/admin/moderation?source=a-verifier&vendeur=pro', '1']);
      expect(links.map((link) => link[0])).toEqual([
        'tout',
        'retenues',
        'a-verifier',
        'signalees',
        'suspectes',
        'messages',
        'contestations',
        'comptes',
      ]);
    });

    it('shows a held listing first with how long it has been held, and filters on holds', async () => {
      await show([
        listingRow('h', {
          why: [ModerationQueueWhy.HELD, ModerationQueueWhy.FLAGGED],
          riskScore: 65,
          priority: 1065,
          waitingSince: new Date(Date.now() - 5 * 3_600_000).toISOString(),
        }),
      ]);
      expect(chips('LISTING:h')).toEqual(['Retenue avant publication · 5 h', 'Score 65']);
      expect(root.querySelector('[data-row="LISTING:h"] [data-why="HELD"]')?.classList).toContain('chip--held');

      await visit('/admin/moderation?source=retenues');
      expect(open(QUEUE)[0].request.params.get('source')).toBe('HELD');
    });

    it('says when nothing waits, and when nothing matches the filters', async () => {
      await show([]);
      expect(text()).toContain('Rien n’attend de décision.');

      await show([], undefined, '/admin/moderation?source=messages');
      expect(text()).toContain('Rien n’attend de décision avec ces filtres.');
    });

    it('explains a failure with a way to retry', async () => {
      await visit();
      open(QUEUE)[0].flush({ code: ErrorCode.FORBIDDEN }, { status: 403, statusText: 'Forbidden' });
      await settle();
      expect(root.querySelector('.alert--error')).not.toBeNull();
      expect(text()).not.toContain('FORBIDDEN');
    });
  });

  describe('the detail', () => {
    it('opens the first row, with the reports and their authors’ record, and the seller’s history', async () => {
      await show([listingRow('a', { why: [ModerationQueueWhy.REPORTED], openReports: 1 })], listingDetail('a', [APPROVE, REJECT, REMOVE]));

      expect(root.querySelector('[data-row="LISTING:a"]')?.getAttribute('aria-current')).toBe('true');
      const reports = root.querySelector('[data-reports]')?.textContent?.replace(/\s+/g, ' ');
      expect(reports).toContain('Signalements ouverts (1)');
      expect(reports).toContain('Camille Martin');
      expect(reports).toContain('4 signalements : 3 retenus, 1 classé');
      const history = root.querySelector('[data-seller]')?.textContent?.replace(/\s+/g, ' ');
      expect(history).toContain('Pro vérifié');
      expect(history).toContain('12 publiées, 9 en ligne');
      expect(history).toContain('1 × ');
      expect(history).toContain('2 retenus, 1 classé');
      expect(root.querySelector('[data-risk]')).not.toBeNull();
    });

    it('marks the phrase detection found in the description', async () => {
      await show([listingRow('a')], listingDetail('a', [APPROVE, REJECT, REMOVE], 0));

      expect(Array.from(root.querySelectorAll('[data-found]')).map((mark) => mark.textContent)).toEqual(['Western Union']);
      expect(root.querySelector('.card__description')?.textContent).toBe(
        'Véhicule en Espagne, paiement par Western Union avant livraison.',
      );
    });

    it('opens another row on a click, and the next and previous with J and K', async () => {
      const items = [listingRow('a'), listingRow('b'), listingRow('c')];
      await show(items, listingDetail('a', [APPROVE, REJECT, REMOVE], 0));

      (root.querySelector('[data-row="LISTING:c"]') as HTMLElement).click();
      await settle();
      expect(open(`${QUEUE}/listings/c`)).toHaveLength(1);

      key('k');
      await settle();
      expect(open(`${QUEUE}/listings/b`)).toHaveLength(1);
      key('j');
      await settle();
      expect(open(`${QUEUE}/listings/c`)).toHaveLength(1);
    });

    it('shows a reported message in its conversation, and an appeal', async () => {
      const message = row(ModerationQueueKind.MESSAGE, 'm1', { why: [ModerationQueueWhy.MESSAGE_REPORTED] });
      await show([message, row(ModerationQueueKind.APPEAL, 'a1')], messageDetail);

      const detail = root.querySelector('[data-detail=message]')?.textContent?.replace(/\s+/g, ' ');
      expect(detail).toContain('à propos de « Peugeot 308 »');
      expect(detail).toContain('Payez par coupon PCS.');
      expect(root.querySelector('.queue__msg--reported')?.textContent).toContain('Garage du Port');

      (root.querySelector('[data-row="APPEAL:a1"]') as HTMLElement).click();
      await settle();
      open(`${QUEUE}/appeals/a1`)[0].flush(appeal);
      await settle();
      expect(root.querySelector('[data-detail=appeal]')?.textContent).toContain('Deux véhicules distincts.');
    });
  });

  describe('accounts, trusted flaggers and reporters (M6)', () => {
    it('shows a suggested step as a row: the account, the step, why', async () => {
      await show([
        row(ModerationQueueKind.ACCOUNT, 'u7', {
          title: 'Auto Express',
          personName: 'Auto Express',
          why: [ModerationQueueWhy.REPEAT_OFFENDER],
          suggestion: ModerationAccountStep.WARN,
        }),
      ]);
      expect(chips('ACCOUNT:u7')).toEqual(['Récidive']);
      expect(root.querySelector('[data-row="ACCOUNT:u7"]')?.textContent).toContain('Suggéré : Avertir le compte');

      await visit('/admin/moderation?source=comptes');
      expect(open(QUEUE)[0].request.params.get('source')).toBe('ACCOUNTS');
    });

    it('opens what the suggestion rests on, applies it with the moderator’s words, and never by itself', async () => {
      await show([row(ModerationQueueKind.ACCOUNT, 'u7', { suggestion: ModerationAccountStep.WARN })], accountDetail);
      const detail = root.querySelector('[data-detail=account]')?.textContent?.replace(/\s+/g, ' ');
      expect(detail).toContain('Suggestion : Avertir le compte.');
      expect(detail).toContain('Rien n’est appliqué sans votre décision.');
      expect(root.querySelectorAll('[data-removals] li')).toHaveLength(2);
      expect(root.querySelector('[data-removals]')?.textContent).toContain('« Golf 7 GTI », refusée le');
      expect(open(`${QUEUE}/accounts/u7/apply`)).toHaveLength(0);

      const area = root.querySelector('#step-message') as HTMLTextAreaElement;
      area.value = 'Merci de vérifier vos annonces.';
      area.dispatchEvent(new Event('input'));
      await settle();
      button('apply-step').click();
      await settle();
      expect(open(`${QUEUE}/accounts/u7/apply`)[0].request.body).toEqual({ step: 'WARN', message: 'Merci de vérifier vos annonces.' });
    });

    it('« Ne rien faire » dismisses the step; a suspension is a danger button', async () => {
      const suspension = {
        ...accountDetail,
        suggestions: [{ step: ModerationAccountStep.SUSPEND_30_DAYS, since: '2026-12-12T10:00:00Z' }],
        steps: [{ statementId: 's9', restriction: Restriction.ACCOUNT_WARNED, decidedAt: '2026-11-20T10:00:00Z' }],
      };
      await show([row(ModerationQueueKind.ACCOUNT, 'u7')], suspension);
      expect(button('apply-step').classList).toContain('btn--danger');
      expect(root.querySelector('[data-steps]')?.textContent).toContain('Avertissement');

      button('dismiss-step').click();
      await settle();
      expect(open(`${QUEUE}/accounts/u7/dismiss`)[0].request.body).toEqual({ step: 'SUSPEND_30_DAYS' });
    });

    it('a reporter’s step shows their record, not listings', async () => {
      await show([row(ModerationQueueKind.ACCOUNT, 'u7')], {
        ...accountDetail,
        suggestions: [{ step: ModerationAccountStep.WARN_REPORTER, since: '2026-12-12T10:00:00Z' }],
        countedRemovals: [],
        reportsDecided: { decided: 12, upheld: 1 },
      });
      expect(root.querySelector('[data-reports-decided]')?.textContent?.replace(/\s+/g, ' ')).toContain('Sur ses 12 signalements');
      expect(root.querySelector('[data-removals]')).toBeNull();
    });

    it('badges a trusted flagger’s report, says when a reporter’s reports come last, and flags a reporter only from ten reports', async () => {
      const detail = listingDetail('a', [REMOVE], 3);
      detail.reports[0] = { ...detail.reports[0], trustedFlagger: true };
      detail.reports[1] = { ...detail.reports[1], deprioritisedUntil: '2027-03-01T10:00:00Z', record: { total: 9, upheld: 0, dismissed: 9 } };
      detail.reports[2] = { ...detail.reports[2], record: { total: 10, upheld: 0, dismissed: 10 } };
      await show([listingRow('a', { why: [ModerationQueueWhy.REPORTED, ModerationQueueWhy.TRUSTED_FLAGGER], openReports: 3 })], detail);

      expect(chips('LISTING:a')).toContain('Signaleur de confiance');
      expect(root.querySelectorAll('[data-reports] [data-badge=trusted]')).toHaveLength(1);
      expect(root.querySelector('[data-reports] [data-badge=low]')?.textContent).toContain('Examiné après les autres jusqu’au');
      const records = Array.from(root.querySelectorAll('[data-reports] [data-record]'));
      expect(records.map((record) => record.classList.contains('queue__warn'))).toEqual([false, false, true]);
    });

    it('marks a row whose only reports come last', async () => {
      await show([listingRow('a', { why: [ModerationQueueWhy.REPORTED, ModerationQueueWhy.LOW_PRIORITY], openReports: 1 })]);
      expect(chips('LISTING:a')).toContain('Priorité basse');
    });
  });

  describe('deciding', () => {
    it('keeps a listing with A: accepted, its reports dismissed; then the next row opens in its place', async () => {
      const items = [listingRow('a', { openReports: 1 }), listingRow('b')];
      await show(items, listingDetail('a', [APPROVE, REJECT, REMOVE]));
      expect(button('keep').textContent).toContain('Approuver et classer les signalements');

      key('a');
      await settle();
      const request = open(`${QUEUE}/listings/a/keep`)[0];
      expect(request.request.method).toBe('POST');
      request.flush(null, { status: 204, statusText: 'No Content' });
      await settle();

      open(QUEUE)[0].flush(page([listingRow('b')]));
      await settle();
      expect(open(`${QUEUE}/listings/b`)).toHaveLength(1);
      expect(root.querySelector('.alert--success')?.textContent).toContain('Les signalements sont classés');
    });

    it('turns the card’s « Approuver » into the same decision', async () => {
      await show([listingRow('a')], listingDetail('a', [APPROVE, REJECT, REMOVE], 0));
      expect(button('keep').textContent).toContain('Approuver');

      (root.querySelector('app-moderation-card [data-action=approve]') as HTMLButtonElement).click();
      await settle();
      expect(open(`${QUEUE}/listings/a/keep`)).toHaveLength(1);
    });

    it('dismisses the reports on a listing already accepted', async () => {
      await show([listingRow('a', { openReports: 1 })], listingDetail('a', [REMOVE]));

      expect(button('keep').textContent).toContain('Classer les signalements');
      button('keep').click();
      await settle();
      expect(open(`${QUEUE}/listings/a/keep`)).toHaveLength(1);
    });

    it('opens the refusal form with R and sends the reason', async () => {
      await show([listingRow('a')], listingDetail('a', [APPROVE, REJECT, REMOVE], 0));

      key('r');
      await settle();
      const select = root.querySelector('app-moderation-card select') as HTMLSelectElement;
      expect(select).not.toBeNull();
      select.value = 'SUSPECTED_FRAUD';
      select.dispatchEvent(new Event('change'));
      await settle();
      (root.querySelector('[data-action=confirm-refusal]') as HTMLButtonElement).click();
      await settle();

      const request = open(`${BASE}/api/v1/admin/listings/a/reject`)[0];
      expect(request.request.body).toEqual({ reasonCode: 'SUSPECTED_FRAUD' });
    });

    it('does not take a shortcut while a field is being typed in', async () => {
      await show([listingRow('a')], listingDetail('a', [APPROVE, REJECT, REMOVE], 0));
      button('suspend').click();
      await settle();
      const area = root.querySelector('#suspend-reason') as HTMLTextAreaElement;

      area.dispatchEvent(new KeyboardEvent('keydown', { key: 'a', bubbles: true }));
      await settle();
      expect(open(`${QUEUE}/listings/a/keep`)).toHaveLength(0);
    });

    it('hides a reported message, or dismisses its reports, by its first report', async () => {
      const message = row(ModerationQueueKind.MESSAGE, 'm1');
      await show([message], messageDetail);

      button('hide').click();
      await settle();
      expect(open(`${BASE}/api/v1/admin/message-reports/mr1/hide`)).toHaveLength(1);
    });

    it('decides an appeal with the reasons written', async () => {
      await show([row(ModerationQueueKind.APPEAL, 'a1')], appeal);
      expect(button('reverse').disabled).toBe(true);

      const area = root.querySelector('#appeal-reasons') as HTMLTextAreaElement;
      area.value = 'Les VIN diffèrent.';
      area.dispatchEvent(new Event('input'));
      await settle();
      button('uphold').click();
      await settle();

      const request = open(`${BASE}/api/v1/admin/appeals/a1/decision`)[0];
      expect(request.request.body).toEqual({ decision: 'UPHOLD', reasons: 'Les VIN diffèrent.' });
    });

    it('suspends the seller only with a reason', async () => {
      await show([listingRow('a')], listingDetail('a', [REMOVE], 0));
      button('suspend').click();
      await settle();
      expect(button('confirm-suspend').disabled).toBe(true);

      const area = root.querySelector('#suspend-reason') as HTMLTextAreaElement;
      area.value = 'Escroquerie répétée.';
      area.dispatchEvent(new Event('input'));
      await settle();
      button('confirm-suspend').click();
      await settle();
      expect(open(`${BASE}/api/v1/admin/users/u1/suspend`)[0].request.body).toEqual({ reason: 'Escroquerie répétée.' });
    });

    it('says why a decision was refused, and refreshes the list', async () => {
      await show([row(ModerationQueueKind.MESSAGE, 'm1')], messageDetail);
      button('dismiss').click();
      await settle();
      open(`${BASE}/api/v1/admin/message-reports/mr1/dismiss`)[0].flush(
        { code: ErrorCode.CONFLICT },
        { status: 409, statusText: 'Conflict' },
      );
      await settle();

      expect(root.querySelector('[data-failure]')).not.toBeNull();
      expect(open(QUEUE)).toHaveLength(1);
    });

    it('has no way to act on several rows at once', async () => {
      await show([listingRow('a'), listingRow('b')]);
      expect(root.querySelector('input[type=checkbox]')).toBeNull();
      expect(router.url).toBe('/admin/moderation');
    });
  });

  it('says how long a row has waited, late past two days', () => {
    const now = Date.parse('2026-12-14T12:00:00Z');
    expect(waited('2026-12-14T11:50:00Z', now)).toBe('10 min');
    expect(waited('2026-12-14T07:00:00Z', now)).toBe('5 h');
    expect(waited('2026-12-11T12:00:00Z', now)).toBe('3 j');
    expect(late('2026-12-13T12:00:00Z', now)).toBe(false);
    expect(late('2026-12-12T11:00:00Z', now)).toBe(true);
  });
});
