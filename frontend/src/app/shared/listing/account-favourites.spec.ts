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

  beforeEach(() => {
    localStorage.clear();
    signedIn.set(false);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: BASE_PATH, useValue: BASE },
        { provide: AuthService, useValue: { isAuthenticated: signedIn } },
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
    favourites.toggle('a', { id: 'a', priceAmount: 1_500_000, currencyCode: 'EUR' }, new Date('2026-12-01T10:00:00Z'));
    favourites.toggle('b', null, new Date('2026-12-02T10:00:00Z'));
    const service = start(true);

    signedIn.set(true);
    TestBed.tick();
    backend.expectOne(`${BASE}/api/v1/me/favourites`).flush([
      { listingId: 'a', savedAt: '2026-11-20T10:00:00Z', savedPriceAmount: 1_600_000, savedCurrencyCode: 'EUR' },
    ]);
    const merge = backend.expectOne(`${BASE}/api/v1/me/favourites/merge`);
    expect(merge.request.body.items).toEqual([
      { listingId: 'b', savedAt: '2026-12-02T10:00:00.000Z' },
      { listingId: 'a', savedAt: '2026-12-01T10:00:00.000Z', savedPriceAmount: 1_500_000, savedCurrencyCode: 'EUR' },
    ]);
    merge.flush([
      { listingId: 'c', savedAt: '2026-12-03T10:00:00Z', savedPriceAmount: 900_000, savedCurrencyCode: 'EUR' },
      { listingId: 'b', savedAt: '2026-12-02T10:00:00Z', savedPriceAmount: 1_000_000, savedCurrencyCode: 'EUR' },
      { listingId: 'a', savedAt: '2026-11-20T10:00:00Z', savedPriceAmount: 1_600_000, savedCurrencyCode: 'EUR' },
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
    signedIn.set(true);
    TestBed.tick();
    backend.expectOne(`${BASE}/api/v1/me/favourites`).flush([]);
    backend.expectOne(`${BASE}/api/v1/me/favourites/merge`).flush([]);
    expect(service.notice()).toBe('Vos favoris sont enregistrés sur votre compte.');

    favourites.toggle('x');
    expect(backend.expectOne(`${BASE}/api/v1/me/favourites/x`).request.method).toBe('PUT');
    favourites.toggle('x');
    expect(backend.expectOne(`${BASE}/api/v1/me/favourites/x`).request.method).toBe('DELETE');

    signedIn.set(false);
    TestBed.tick();
    favourites.toggle('y');
    backend.expectNone(`${BASE}/api/v1/me/favourites/y`);
    expect(favourites.ids()).toEqual(['y']);
  });

  it('sends no price for a lease, whose cash price is not what « Prix en baisse » watches', () => {
    expect(
      mergeItem({ id: 'l', savedAt: null, listing: { id: 'l', priceAmount: 3_000_000, currencyCode: 'EUR', leasing: { monthlyPayment: 29_900 } } as never }),
    ).toEqual({ listingId: 'l' });
  });
});
