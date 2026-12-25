import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { BASE_PATH } from '../../core/api';
import { AuthService } from '../../core/auth/auth.service';
import { AccountFavourites, mergeItem } from './account-favourites';
import { Favourites } from './favourites';

const BASE = 'http://api.test';

/** Favourites on the account: the merge at sign-in, then each heart following. */
describe('AccountFavourites', () => {
  let backend: HttpTestingController;
  const signedIn = signal(false);
  const user = signal<{ id: string } | null>(null);

  /** A sign-in as the account `id`: tokens, then the summary, as the header reads it. */
  function signInAs(id: string): void {
    signedIn.set(true);
    user.set({ id });
    TestBed.tick();
  }

  function signOut(): void {
    signedIn.set(false);
    user.set(null);
    TestBed.tick();
  }

  beforeEach(() => {
    localStorage.clear();
    signedIn.set(false);
    user.set(null);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: BASE_PATH, useValue: BASE },
        { provide: AuthService, useValue: { isAuthenticated: signedIn, user } },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
    localStorage.clear();
  });

  function start(available: boolean): AccountFavourites {
    const service = TestBed.inject(AccountFavourites);
    TestBed.tick();
    backend.expectOne(`${BASE}/api/v1/favourites/capabilities`).flush({ available, limit: 200 });
    TestBed.tick();
    return service;
  }

  it('does nothing while the server keeps favourites on the device only', () => {
    signedIn.set(true);
    const service = start(false);
    TestBed.tick();
    expect(service.synced()).toBe(false);
    expect(service.notice()).toBeNull();
  });

  it('merges this browser’s favourites at sign-in, adopts the account’s, and says how many joined', () => {
    const favourites = TestBed.inject(Favourites);
    favourites.toggle(
      'a',
      { id: 'a', priceAmount: 1_500_000, currencyCode: 'EUR' },
      new Date('2026-12-01T10:00:00Z'),
    );
    favourites.toggle('b', null, new Date('2026-12-02T10:00:00Z'));
    const service = start(true);

    signInAs('u1');
    backend
      .expectOne(`${BASE}/api/v1/me/favourites`)
      .flush([
        {
          listingId: 'a',
          savedAt: '2026-11-20T10:00:00Z',
          savedPriceAmount: 1_600_000,
          savedCurrencyCode: 'EUR',
        },
      ]);
    const merge = backend.expectOne(`${BASE}/api/v1/me/favourites/merge`);
    expect(merge.request.body.items).toEqual([
      { listingId: 'b', savedAt: '2026-12-02T10:00:00.000Z' },
      {
        listingId: 'a',
        savedAt: '2026-12-01T10:00:00.000Z',
        savedPriceAmount: 1_500_000,
        savedCurrencyCode: 'EUR',
      },
    ]);
    merge.flush([
      {
        listingId: 'c',
        savedAt: '2026-12-03T10:00:00Z',
        savedPriceAmount: 900_000,
        savedCurrencyCode: 'EUR',
      },
      {
        listingId: 'b',
        savedAt: '2026-12-02T10:00:00Z',
        savedPriceAmount: 1_000_000,
        savedCurrencyCode: 'EUR',
      },
      {
        listingId: 'a',
        savedAt: '2026-11-20T10:00:00Z',
        savedPriceAmount: 1_600_000,
        savedCurrencyCode: 'EUR',
      },
    ]);

    expect(favourites.ids()).toEqual(['c', 'b', 'a']);
    expect(favourites.entries()[2].listing?.priceAmount).toBe(1_500_000);
    expect(favourites.entries()[0].savedPrice).toEqual({ amount: 900_000, currency: 'EUR' });
    expect(service.synced()).toBe(true);
    expect(service.notice()).toBe('Le favori de ce navigateur a rejoint votre compte.');
  });

  it('then each heart follows to the account, and nothing once signed out', () => {
    const favourites = TestBed.inject(Favourites);
    const service = start(true);
    signInAs('u1');
    backend.expectOne(`${BASE}/api/v1/me/favourites`).flush([]);
    backend.expectOne(`${BASE}/api/v1/me/favourites/merge`).flush([]);
    expect(service.notice()).toBe('Vos favoris sont enregistrés sur votre compte.');

    favourites.toggle('x');
    expect(backend.expectOne(`${BASE}/api/v1/me/favourites/x`).request.method).toBe('PUT');
    favourites.toggle('x');
    expect(backend.expectOne(`${BASE}/api/v1/me/favourites/x`).request.method).toBe('DELETE');

    signOut();
    expect(favourites.ids()).toEqual([]);
    favourites.toggle('y');
    backend.expectNone(`${BASE}/api/v1/me/favourites/y`);
    expect(favourites.ids()).toEqual(['y']);
  });

  it('sends no price for a lease, whose cash price is not what « Prix en baisse » watches', () => {
    expect(
      mergeItem({
        id: 'l',
        savedAt: null,
        listing: {
          id: 'l',
          priceAmount: 3_000_000,
          currencyCode: 'EUR',
          leasing: { monthlyPayment: 29_900 },
        } as never,
      }),
    ).toEqual({ listingId: 'l' });
  });
  describe('two accounts in one browser', () => {
    function mergeAs(id: string, account: { listingId: string; savedAt: string }[] = []): string[] {
      signInAs(id);
      backend.expectOne(`${BASE}/api/v1/me/favourites`).flush([]);
      const merge = backend.expectOne(`${BASE}/api/v1/me/favourites/merge`);
      const sent = (merge.request.body.items as { listingId: string }[]).map(
        (item) => item.listingId,
      );
      merge.flush(account);
      return sent;
    }

    it('sign out of A, sign in as B: B is not given A’s favourites, and the browser keeps none', () => {
      const favourites = TestBed.inject(Favourites);
      start(true);
      mergeAs('u1', [{ listingId: 'a', savedAt: '2026-12-01T10:00:00Z' }]);
      favourites.toggle('x');
      backend.expectOne(`${BASE}/api/v1/me/favourites/x`).flush({});
      expect(favourites.ids()).toEqual(['x', 'a']);

      signOut();
      expect(favourites.ids()).toEqual([]);
      expect(JSON.parse(localStorage.getItem('autox.favourites')!)).toEqual([]);

      expect(mergeAs('u2')).toEqual([]);
    });

    it('a favourite saved after A signed out is the one B’s account receives', () => {
      const favourites = TestBed.inject(Favourites);
      start(true);
      mergeAs('u1', [{ listingId: 'a', savedAt: '2026-12-01T10:00:00Z' }]);
      signOut();
      favourites.toggle('g');

      expect(mergeAs('u2')).toEqual(['g']);
    });

    it('when A’s list never became the account’s, B still gets only the favourites nobody owned', () => {
      const favourites = TestBed.inject(Favourites);
      favourites.toggle('g', null, new Date('2026-12-01T10:00:00Z'));
      start(true);
      signInAs('u1');
      backend
        .expectOne(`${BASE}/api/v1/me/favourites`)
        .flush('down', { status: 503, statusText: 'Unavailable' });
      favourites.toggle('a1', null, new Date('2026-12-02T10:00:00Z'));
      expect(favourites.entries().map((entry) => entry.owner)).toEqual(['u1', null]);

      signOut();
      expect(favourites.ids()).toEqual(['a1', 'g']);

      expect(mergeAs('u2')).toEqual(['g']);
    });

    it('an entry stored before favourites had owners is never merged: it may be an earlier account’s', () => {
      localStorage.setItem(
        'autox.favourites',
        JSON.stringify(['old', { id: 'older', savedAt: '2026-11-01T10:00:00Z', listing: null }]),
      );
      TestBed.inject(Favourites);
      start(true);

      expect(mergeAs('u2')).toEqual([]);
    });
  });
});
