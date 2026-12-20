import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { BASE_PATH, PublicListingSummary, Recommendation } from '../../core/api';
import { Favourites } from '../../shared/listing/favourites';
import { RecentlyViewed } from '../../shared/listing/recently-viewed';
import { ForYouRow } from './for-you-row';
import { RecentlyViewedRow } from './recently-viewed-row';

const BASE = 'http://api.test';
const CAPABILITIES = `${BASE}/api/v1/listings/recommendations/capabilities`;
const RECOMMEND = `${BASE}/api/v1/listings/recommendations`;
const CLICKS = `${BASE}/api/v1/listings/recommendations/clicks`;

const card = (id: string): PublicListingSummary => ({
  id,
  title: `Peugeot 208 ${id}`,
  make: 'Peugeot',
  model: '208',
  priceAmount: 1_200_000,
  currencyCode: 'EUR',
  firstRegistrationYear: 2021,
  mileageKm: 40_000,
  fuelType: 'PETROL',
  gearbox: 'MANUAL',
  city: 'Lyon',
  postalCode: '69003',
  seller: { id: 's1', displayName: 'Garage Bellevue', role: 'PROFESSIONNEL' },
  photoCount: 1,
});

const pick = (id: string): Recommendation => ({
  listing: card(id),
  becauseListingId: 'fav-1',
  reason: 'Comme la Peugeot 208 que vous avez aimée',
});

describe('ForYouRow', () => {
  let fixture: ComponentFixture<ForYouRow>;
  let backend: HttpTestingController;
  let root: HTMLElement;

  const settle = () => fixture.whenStable();

  function start(): void {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: BASE_PATH, useValue: BASE }],
    });
    backend = TestBed.inject(HttpTestingController);
  }

  async function create(): Promise<void> {
    fixture = TestBed.createComponent(ForYouRow);
    root = fixture.nativeElement;
    await settle();
  }

  beforeEach(() => {
    localStorage.clear();
    start();
  });

  afterEach(() => localStorage.clear());

  it('asks with the favourites and the recent views, and shows each card with its reason', async () => {
    TestBed.inject(Favourites).toggle('fav-1', card('fav-1'));
    TestBed.inject(RecentlyViewed).record('seen-1', card('seen-1'));
    await create();
    backend.expectOne(CAPABILITIES).flush({ available: true });
    await settle();

    const request = backend.expectOne(RECOMMEND);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ favourites: ['fav-1'], viewed: ['seen-1'] });
    request.flush({ listings: [pick('a'), pick('b'), pick('c')] });
    await settle();

    expect(root.querySelector('#for-you-title')?.textContent?.trim()).toBe('Pour vous');
    const notes = Array.from(root.querySelectorAll('[data-row-note]')).map((note) => note.textContent?.trim());
    expect(notes).toEqual(Array(3).fill('Comme la Peugeot 208 que vous avez aimée'));

    root.querySelector('li a')!.dispatchEvent(new MouseEvent('click', { bubbles: true, ctrlKey: true }));
    const click = backend.expectOne(CLICKS);
    expect(click.request.body).toEqual({ surface: 'FOR_YOU' });
  });

  it('shows nothing under three cards, and asks nothing with neither list', async () => {
    TestBed.inject(Favourites).toggle('fav-1', card('fav-1'));
    await create();
    backend.expectOne(CAPABILITIES).flush({ available: true });
    await settle();
    backend.expectOne(RECOMMEND).flush({ listings: [pick('a'), pick('b')] });
    await settle();
    expect(root.querySelector('[data-for-you]')).toBeNull();

    TestBed.inject(Favourites).toggle('fav-1', card('fav-1'));
    await settle();
    backend.expectNone(RECOMMEND);
  });

  it('asks nothing while the server has it off', async () => {
    TestBed.inject(RecentlyViewed).record('seen-1', card('seen-1'));
    await create();
    backend.expectOne(CAPABILITIES).flush({ available: false });
    await settle();

    backend.expectNone(RECOMMEND);
    expect(root.querySelector('[data-for-you]')).toBeNull();
  });
});

describe('RecentlyViewedRow', () => {
  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: BASE_PATH, useValue: BASE }],
    });
  });

  afterEach(() => localStorage.clear());

  it('shows the cards as they were, most recent first, and « Effacer l’historique » empties it', async () => {
    const viewed = TestBed.inject(RecentlyViewed);
    viewed.record('a', card('a'));
    viewed.record('b', card('b'));
    const fixture = TestBed.createComponent(RecentlyViewedRow);
    const root: HTMLElement = fixture.nativeElement;
    await fixture.whenStable();

    expect(Array.from(root.querySelectorAll('.card__link')).map((link) => link.getAttribute('href'))).toEqual([
      '/annonces/b',
      '/annonces/a',
    ]);
    (root.querySelector('[data-clear-history]') as HTMLButtonElement).click();
    await fixture.whenStable();

    expect(root.querySelector('[data-recently-viewed]')).toBeNull();
    expect(viewed.ids()).toEqual([]);
  });
});
