import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';

import { BASE_PATH } from '../../core/api';
import { NBSP } from '../../shared/format/number';
import { HomeMarketCard } from './home-market-card';

const BASE = 'http://api.test';

const OVERVIEW = {
  listingCount: 326,
  demoCount: 0,
  sharesShown: true,
  fuels: [
    { code: 'PETROL', count: 165 },
    { code: 'DIESEL', count: 74 },
    { code: 'HYBRID_PETROL', count: 41 },
    { code: 'ELECTRIC', count: 30 },
    { code: 'OTHER', count: 16 },
  ],
  bodyTypes: [],
  minimums: { shares: 30, model: 10, point: 5 },
  generatedAt: '2026-12-08T06:00:00Z',
};

/** The home page's trends card: its title and link, and a glimpse of the market overview. */
describe('HomeMarketCard', () => {
  async function render(overview: object | 'error'): Promise<HTMLElement> {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: BASE_PATH, useValue: BASE },
      ],
    });
    const backend = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(HomeMarketCard);
    fixture.detectChanges();
    const request = backend.expectOne(`${BASE}/api/v1/market/overview`);
    if (overview === 'error') {
      request.flush(null, { status: 503, statusText: 'Unavailable' });
    } else {
      request.flush(overview);
    }
    await fixture.whenStable();
    fixture.detectChanges();
    backend.verify();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows how many listings it reads, the most common fuel, and the first three fuels’ shares of all', async () => {
    const card = await render(OVERVIEW);

    const figures = [...card.querySelectorAll('[data-market-figures] dd')].map((dd) =>
      dd.textContent?.trim(),
    );
    expect(figures).toEqual(['326', 'Essence']);
    const rows = [...card.querySelectorAll('.glimpse__bars li')].map((li) =>
      li.textContent?.replace(/\s+/g, ' ').trim(),
    );
    // 165 of 326, not of the three shown.
    // The non-breaking space before % is collapsed with the rest of the white space here.
    expect(rows).toEqual(['Essence 51 %', 'Diesel 23 %', 'Hybride essence 13 %']);
    expect(card.querySelector('.glimpse__bar-value')?.textContent).toBe(`51${NBSP}%`);
    expect(card.querySelector('a')?.getAttribute('href')).toBe('/tendances');
  });

  it('gives counts instead of shares when the sample is too small for them', async () => {
    const card = await render({ ...OVERVIEW, sharesShown: false });

    expect(card.querySelector('.glimpse__bars li')?.textContent).toContain('165 annonces');
    expect(card.querySelector('.glimpse__bars li')?.textContent).not.toContain('%');
  });

  it('is its title and its link alone when the overview fails or holds nothing', async () => {
    for (const overview of ['error' as const, { ...OVERVIEW, listingCount: 0, fuels: [] }]) {
      const card = await render(overview);

      expect(card.querySelector('[data-market-figures]')).toBeNull();
      expect(card.querySelector('h2')?.textContent?.trim()).toBe('Tendances du marché');
      expect(card.querySelector('a')?.getAttribute('href')).toBe('/tendances');
    }
  });
});
