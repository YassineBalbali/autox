import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { BASE_PATH, PublicListingDetail } from '../../core/api';
import { AccountFavourites } from '../../shared/listing/account-favourites';
import { Favourites } from '../../shared/listing/favourites';
import { FAVOURITES_PAGE, FavouritesPage } from './favourites-page';

const BASE = 'http://api.test';

function kept(id: string, priceAmount: number) {
  return {
    id,
    savedAt: '2026-12-01T10:00:00Z',
    listing: { id, title: `Annonce ${id}`, make: 'Peugeot', model: '208', version: '1.2 PureTech', priceAmount, currencyCode: 'EUR' },
  };
}

function detail(id: string, priceAmount: number): PublicListingDetail {
  return { id, title: `Annonce ${id}`, priceAmount, currencyCode: 'EUR', vehicle: { make: 'Peugeot', model: '208' } };
}

/** « Mes favoris »: the hearts of this browser, as they are now. */
describe('FavouritesPage', () => {
  let fixture: ComponentFixture<FavouritesPage>;
  let backend: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    account.synced.set(false);
    account.notice.set(null);
  });
  afterEach(() => localStorage.clear());

  /** The account's side, stubbed: signed out unless a test says otherwise. */
  const account = { synced: signal(false), notice: signal<string | null>(null) };

  async function render(stored: unknown[]): Promise<HTMLElement> {
    localStorage.setItem('autox.favourites', JSON.stringify(stored));
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: BASE_PATH, useValue: BASE },
        { provide: AccountFavourites, useValue: account },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(FavouritesPage);
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  async function answer(id: string, body: PublicListingDetail | 404 | 503): Promise<void> {
    const request = backend.expectOne(`${BASE}/api/v1/listings/${id}`);
    if (typeof body === 'number') {
      request.flush(null, { status: body, statusText: 'x' });
    } else {
      request.flush(body);
    }
    await fixture.whenStable();
    fixture.detectChanges();
  }

  it('says there are none yet, with the way to the search', async () => {
    const page = await render([]);

    expect(page.querySelector('[data-empty]')?.textContent).toContain('Aucun favori pour l’instant');
    expect(page.querySelector('[data-empty] a')?.getAttribute('href')).toBe('/recherche');
    backend.expectNone(() => true);
  });

  it('shows each favourite as it is now, and « Prix en baisse » when its price went down', async () => {
    const page = await render([kept('a', 1_500_000), kept('b', 1_000_000)]);
    expect(page.querySelector('[data-count]')?.textContent).toContain('2 annonces gardées');
    // Until the API answers: as saved.
    expect(page.querySelectorAll('app-listing-card')).toHaveLength(2);

    await answer('a', detail('a', 1_390_000));
    await answer('b', detail('b', 1_000_000));

    const badges = page.querySelectorAll('[data-badge="price-drop"]');
    expect(badges).toHaveLength(1);
    expect(badges[0].closest('li')?.textContent).toContain('13');
    expect(badges[0].textContent?.replace(/\s+/g, ' ')).toContain('15 000 € quand vous l’avez gardée');
  });

  it('shows a listing that is no longer online as unavailable, with the way to remove it', async () => {
    const page = await render([kept('a', 1_500_000)]);
    await answer('a', 404);

    const gone = page.querySelector('[data-unavailable]')!;
    expect(gone.textContent).toContain('Annonce indisponible');
    expect(gone.textContent).toContain('Peugeot 208');
    (gone.querySelector('[data-remove]') as HTMLButtonElement).click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(TestBed.inject(Favourites).ids()).toEqual([]);
    expect(page.querySelector('[data-empty]')).not.toBeNull();
  });

  it('keeps the saved version when the API fails for another reason', async () => {
    const page = await render([kept('a', 1_500_000)]);
    await answer('a', 503);

    expect(page.querySelector('[data-unavailable]')).toBeNull();
    expect(page.querySelector('app-listing-card')?.textContent).toContain('Peugeot 208');
  });

  it('shows the first ones, then more on request', async () => {
    const many = Array.from({ length: FAVOURITES_PAGE + 3 }, (_, i) => kept(`l-${i}`, 1_000_000));
    const page = await render(many);

    expect(page.querySelectorAll('li')).toHaveLength(FAVOURITES_PAGE);
    expect(backend.match((request) => request.url.includes('/listings/'))).toHaveLength(FAVOURITES_PAGE);
    (page.querySelector('[data-more]') as HTMLButtonElement).click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(page.querySelectorAll('li')).toHaveLength(FAVOURITES_PAGE + 3);
    expect(page.querySelector('[data-more]')).toBeNull();
  });

  it('measures « Prix en baisse » from the account’s price for a favourite saved on another device', async () => {
    const page = await render([{ id: 'c', savedAt: '2026-12-01T10:00:00Z', listing: null, savedPrice: { amount: 1_200_000, currency: 'EUR' } }]);
    await answer('c', detail('c', 1_150_000));
    expect(page.querySelectorAll('[data-badge="price-drop"]')).toHaveLength(1);
  });

  it('says nothing of a drop under 2 % or under 100 €', async () => {
    const page = await render([kept('d', 1_500_000), kept('e', 300_000)]);
    await answer('d', detail('d', 1_480_000)); // −200 €, 1.3 %
    await answer('e', detail('e', 292_000)); // −80 €, 2.7 %
    expect(page.querySelectorAll('[data-badge="price-drop"]')).toHaveLength(0);
  });

  it('says the favourites are on the account once merged, with the e-mail switch', async () => {
    account.synced.set(true);
    account.notice.set('2 favoris de ce navigateur ont rejoint votre compte.');
    const page = await render([kept('a', 1_500_000)]);
    expect(page.querySelector('[data-count]')?.textContent).toContain('sur tous vos appareils');
    expect(page.querySelector('[data-sync-notice]')?.textContent).toContain('2 favoris de ce navigateur ont rejoint votre compte.');
    backend.expectOne(`${BASE}/api/v1/me/notifications`).flush({ messagesPush: true, priceDropPush: true, priceDropEmail: false });
    await fixture.whenStable();
    fixture.detectChanges();
    const box = page.querySelector<HTMLInputElement>('[data-price-drop-email]');
    expect(box?.checked).toBe(false);
    box?.click();
    const update = backend.expectOne(`${BASE}/api/v1/me/notifications`);
    expect(update.request.method).toBe('PUT');
    expect(update.request.body).toEqual({ priceDropEmail: true });
  });

});
