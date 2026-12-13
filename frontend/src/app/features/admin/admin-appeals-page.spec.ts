import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';

import { AdminAppeal, AppealKind, BASE_PATH, Restriction } from '../../core/api';
import { AdminAppealsPage } from './admin-appeals-page';

const BASE = 'http://api.test';
const LIST = `${BASE}/api/v1/admin/appeals`;
const DAY = 24 * 60 * 60 * 1000;

function appeal(id: string, overrides: Partial<AdminAppeal> = {}): AdminAppeal {
  return {
    id,
    kind: AppealKind.DECISION,
    restriction: Restriction.LISTING_REMOVED,
    submittedAt: new Date(Date.now() - 2 * DAY).toISOString(),
    appellantName: 'Garage Bellevue',
    text: 'La voiture a de la grêle, d’où le prix.',
    contested: 'Votre annonce « Peugeot 308 » a été retirée du site.',
    reason: 'Suspicion de fraude',
    details: 'Prix très inférieur au marché.',
    decidedAt: '2026-12-01T10:00:00Z',
    listingId: 'l1',
    originalModeratorName: 'Alex Admin',
    decidedByYou: false,
    anotherModeratorMustDecide: false,
    ...overrides,
  };
}

/** « Contestations »: what a moderator reads, who may decide, and the two answers. */
describe('AdminAppealsPage', () => {
  let backend: HttpTestingController;
  let fixture: ComponentFixture<AdminAppealsPage>;
  let root: HTMLElement;

  const open = (url: string): TestRequest[] =>
    backend.match((request) => request.url === url).filter((request) => !request.cancelled);
  const page = (items: AdminAppeal[]) => ({
    items,
    page: 0,
    size: 10,
    totalElements: items.length,
    totalPages: items.length ? 1 : 0,
    hasNext: false,
  });
  const text = (element: Element | null) => element?.textContent?.replace(/\s+/g, ' ').trim();

  async function show(items: AdminAppeal[]): Promise<void> {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: BASE_PATH, useValue: BASE }],
    });
    backend = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AdminAppealsPage);
    root = fixture.nativeElement;
    await fixture.whenStable();
    open(LIST)[0].flush(page(items));
    await fixture.whenStable();
  }

  async function writeReasons(value: string): Promise<void> {
    const box = root.querySelector('textarea') as HTMLTextAreaElement;
    box.value = value;
    box.dispatchEvent(new Event('input'));
    await fixture.whenStable();
  }

  const button = (action: string) => root.querySelector(`[data-action="${action}"]`) as HTMLButtonElement;

  it('shows how long it has waited, what was decided, by whom, and what the person says', async () => {
    await show([appeal('a1')]);

    const card = root.querySelector('[data-appeal]')!;
    expect(text(card.querySelector('[data-age]'))).toBe('En attente depuis 2 jours');
    expect(text(card.querySelector('h2'))).toBe('Décision contestée · Annonce retirée');
    expect(text(card)).toContain('Contestée par Garage Bellevue');
    expect(text(card)).toContain('Votre annonce « Peugeot 308 » a été retirée du site.');
    expect(text(card)).toContain('par Alex Admin');
    expect(text(card.querySelector('blockquote'))).toContain('La voiture a de la grêle, d’où le prix.');
    expect(card.querySelector('a[href="/annonces/l1"]')).not.toBeNull();
    expect(text(root.querySelector('[data-count]'))).toBe('1 en attente');
  });

  it('marks an appeal that has waited a week', async () => {
    await show([appeal('a1', { submittedAt: new Date(Date.now() - 8 * DAY).toISOString() })]);

    expect(root.querySelector('.appeal-card__age--late')).not.toBeNull();
  });

  it('needs reasons, then reverses the decision through the API and fetches the list again', async () => {
    await show([appeal('a1')]);

    expect(button('reverse').disabled).toBe(true);
    await writeReasons('Les photos montrent la grêle.');
    expect(button('reverse').disabled).toBe(false);
    button('reverse').click();
    await fixture.whenStable();

    const call = open(`${LIST}/a1/decision`);
    expect(call).toHaveLength(1);
    expect(call[0].request.body).toEqual({ decision: 'REVERSE', reasons: 'Les photos montrent la grêle.' });
    call[0].flush(null, { status: 204, statusText: 'No Content' });
    await fixture.whenStable();
    open(LIST)[0].flush(page([]));
    await fixture.whenStable();

    expect(text(root)).toContain('Décision annulée. La personne est prévenue par e-mail');
    expect(root.querySelector('[data-empty]')).not.toBeNull();
  });

  it('upholds the decision', async () => {
    await show([appeal('a1')]);
    await writeReasons('Le paiement par mandat est interdit.');
    button('uphold').click();
    await fixture.whenStable();

    expect(open(`${LIST}/a1/decision`)[0].request.body).toEqual({ decision: 'UPHOLD', reasons: 'Le paiement par mandat est interdit.' });
  });

  it('leaves the decision to another moderator when the caller took it', async () => {
    await show([appeal('a1', { decidedByYou: true, anotherModeratorMustDecide: true })]);

    expect(root.querySelector('[data-other-moderator]')).not.toBeNull();
    expect(root.querySelector('[data-action="reverse"]')).toBeNull();
    expect(root.querySelector('textarea')).toBeNull();
  });

  it('warns the only administrator that they are reviewing their own decision', async () => {
    await show([appeal('a1', { decidedByYou: true })]);

    expect(root.querySelector('[data-same-moderator]')).not.toBeNull();
    expect(text(root.querySelector('[data-appeal]'))).toContain('par vous');
    expect(root.querySelector('[data-action="reverse"]')).not.toBeNull();
  });

  it('names a dismissed report contested by someone without an account', async () => {
    await show([appeal('a1', { kind: AppealKind.LISTING_REPORT, restriction: undefined, appellantName: undefined })]);

    expect(text(root.querySelector('h2'))).toBe('Signalement d’annonce classé');
    expect(text(root.querySelector('[data-appeal]'))).toContain('Contestée par une personne sans compte');
  });
});
