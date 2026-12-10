import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { describe, expect, it } from 'vitest';

import { AdminProRow, BASE_PATH, ProVerificationStatus } from '../../core/api';
import { AdminProsPage, PROS_PAGE_SIZE, formatSiret, registerLink } from './admin-pros-page';

const BASE = 'http://api.test';
const LIST = `${BASE}/api/v1/admin/pros`;

const row = (over: Partial<AdminProRow> = {}): AdminProRow => ({
  userId: 'p1',
  displayName: 'Garage Bellevue',
  email: 'contact@garage-bellevue.example',
  companyName: 'Garage Bellevue SARL',
  registrationNumber: '73282932000074',
  countryCode: 'FR',
  city: 'Lyon',
  postalCode: '69003',
  status: ProVerificationStatus.PENDING,
  requestedAt: '2026-12-01T10:00:00Z',
  demo: false,
  ...over,
});

const answer = (items: AdminProRow[]) => ({
  items,
  page: 0,
  size: PROS_PAGE_SIZE,
  totalElements: items.length,
  totalPages: 1,
  hasNext: false,
});

/** « Pro vérifié par AutoX »: the queue, the register link, and the two decisions. */
describe('AdminProsPage', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let root: HTMLElement;

  const words = (element: Element | null | undefined) => element?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  const settle = () => harness.fixture.whenStable();

  async function open(url = '/admin/professionnels'): Promise<void> {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter(
          [
            { path: 'admin/professionnels', component: AdminProsPage },
            { path: 'admin/utilisateurs/:id', component: AdminProsPage },
          ],
          withComponentInputBinding(),
        ),
        { provide: BASE_PATH, useValue: BASE },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    harness = await RouterTestingHarness.create(url);
    root = harness.routeNativeElement as HTMLElement;
  }

  const list = (): TestRequest => backend.expectOne((candidate) => candidate.url === LIST);

  async function flush(items: AdminProRow[]): Promise<void> {
    list().flush(answer(items));
    await settle();
  }

  it('lists the queue by default, with the SIRET, company, town and a link to the public register', async () => {
    await open();
    const request = list();
    expect(request.request.params.get('status')).toBe('PENDING');
    request.flush(answer([row()]));
    await settle();

    const card = root.querySelector('[data-pro]')!;
    expect(words(card.querySelector('h2'))).toBe('Garage Bellevue SARL');
    expect(words(card.querySelector('[data-siret]'))).toBe('732 829 320 00074');
    expect(words(card.querySelector('[data-town]'))).toBe('69003 Lyon');
    const register = card.querySelector('[data-register]') as HTMLAnchorElement;
    expect(register.getAttribute('href')).toBe('https://annuaire-entreprises.data.gouv.fr/etablissement/73282932000074');
    expect(register.getAttribute('rel')).toContain('noopener');
    expect(card.querySelector('a[href="/admin/utilisateurs/p1"]')).not.toBeNull();
    expect(root.querySelector('[data-tab="a-verifier"]')?.getAttribute('aria-current')).toBe('page');
  });

  it('asks for the decided lists from their tabs', async () => {
    await open('/admin/professionnels?statut=refuses');
    const request = list();
    expect(request.request.params.get('status')).toBe('REJECTED');
    request.flush(answer([row({ status: ProVerificationStatus.REJECTED, reason: 'SIRET introuvable.' })]));
    await settle();

    expect(words(root.querySelector('[data-reason]'))).toContain('SIRET introuvable.');
    expect(root.querySelector('[data-approve]')).not.toBeNull();
    expect(root.querySelector('[data-reject]')).toBeNull();
  });

  it('approves, says so, and reloads the queue', async () => {
    await open();
    await flush([row()]);

    (root.querySelector('[data-approve]') as HTMLButtonElement).click();
    backend.expectOne(`${LIST}/p1/approve`).flush({ user: {} });
    await settle();
    await flush([]);

    expect(words(root.querySelector('[data-done]'))).toContain('Garage Bellevue SARL est désormais « Pro vérifié par AutoX »');
    expect(words(root.querySelector('[data-empty="pros"]'))).toBe('Aucun professionnel à vérifier.');
  });

  it('rejects only with a reason, which it sends', async () => {
    await open();
    await flush([row()]);

    (root.querySelector('[data-reject]') as HTMLButtonElement).click();
    await settle();
    const form = root.querySelector('[data-rejection]') as HTMLFormElement;
    form.dispatchEvent(new Event('submit'));
    await settle();
    backend.expectNone(`${LIST}/p1/reject`);
    expect(words(root.querySelector('.field__error'))).toBe('Ce champ est obligatoire.');

    const reason = form.querySelector('textarea') as HTMLTextAreaElement;
    reason.value = '  SIRET introuvable dans l’annuaire.  ';
    reason.dispatchEvent(new Event('input'));
    form.dispatchEvent(new Event('submit'));
    const sent = backend.expectOne(`${LIST}/p1/reject`);
    expect(sent.request.body).toEqual({ reason: 'SIRET introuvable dans l’annuaire.' });
    sent.flush({ user: {} });
    await settle();
    await flush([]);
    expect(words(root.querySelector('[data-done]'))).toContain('le motif lui a été envoyé par e-mail');
  });

  it('cannot approve a professional with no SIRET', async () => {
    await open();
    await flush([row({ registrationNumber: undefined })]);

    expect((root.querySelector('[data-approve]') as HTMLButtonElement).disabled).toBe(true);
  });

  it('searches the register when the number is not 14 digits', () => {
    expect(registerLink('12345', 'Garage')).toBe('https://annuaire-entreprises.data.gouv.fr/rechercher?terme=12345');
    expect(registerLink(null, 'Garage du Port')).toBe(
      'https://annuaire-entreprises.data.gouv.fr/rechercher?terme=Garage%20du%20Port',
    );
    expect(formatSiret('12345')).toBe('12345');
  });
});
