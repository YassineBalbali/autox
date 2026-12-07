import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { BASE_PATH, MarketModelTrend, MarketOverview } from '../../core/api';
import { MarketPage } from './market-page';

const BASE = 'http://api.test';
const MINIMUMS = { point: 5, model: 10, modelPoints: 2, histogram: 20, shares: 30 };

const OVERVIEW: MarketOverview = {
  listingCount: 176,
  demoCount: 175,
  sharesShown: true,
  fuels: [
    { code: 'PETROL', count: 100 },
    { code: 'DIESEL', count: 70 },
    { code: 'OTHER', count: 6 },
  ],
  bodyTypes: [{ code: 'HATCHBACK', count: 176 }],
  minimums: MINIMUMS,
  generatedAt: '2026-12-05T10:00:00Z',
};

const TREND: MarketModelTrend = {
  makeId: 'mk1',
  make: 'Peugeot',
  modelId: 'm208',
  model: '208',
  currencyCode: 'EUR',
  listingCount: 24,
  demoCount: 0,
  enough: true,
  years: [
    { year: 2020, count: 6, medianAmount: 1_200_000, lowAmount: 1_100_000, highAmount: 1_300_000 },
    { year: 2021, count: 8, medianAmount: 1_350_000, lowAmount: 1_250_000, highAmount: 1_450_000 },
    { year: 2023, count: 10, medianAmount: 1_600_000, lowAmount: 1_500_000, highAmount: 1_700_000 },
  ],
  histogram: [
    { toAmount: 1_100_000, count: 4 },
    { fromAmount: 1_100_000, toAmount: 1_300_000, count: 12 },
    { fromAmount: 1_300_000, count: 8 },
  ],
  fuels: [
    { code: 'PETROL', count: 20 },
    { code: 'DIESEL', count: 4 },
  ],
  minimums: MINIMUMS,
  generatedAt: '2026-12-05T10:00:00Z',
};

/** Tendances du marché: what the server says, under its minimum sizes, in the site's words. */
describe('MarketPage', () => {
  let backend: HttpTestingController;
  let root: HTMLElement;
  let harness: RouterTestingHarness;
  let answers: Record<string, unknown>;

  beforeEach(() => {
    answers = {
      '/api/v1/market/capabilities': { available: true },
      '/api/v1/market/overview': OVERVIEW,
      '/api/v1/market/models': [
        { makeId: 'mk1', make: 'Peugeot', modelId: 'm208', model: '208', listingCount: 24 },
      ],
      '/api/v1/market/models/m208': TREND,
    };
  });

  /** Answers every request the page has made, as often as it makes new ones. */
  async function settle(): Promise<void> {
    for (let round = 0; round < 8; round++) {
      harness.fixture.detectChanges();
      await new Promise((resolve) => setTimeout(resolve));
      const open = backend.match(() => true).filter((request) => !request.cancelled);
      if (!open.length) break;
      for (const request of open) {
        const path = request.request.url.replace(BASE, '');
        if (path in answers) {
          request.flush(answers[path] as object);
        } else {
          request.flush({ code: 'NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
        }
      }
      await new Promise((resolve) => setTimeout(resolve));
    }
    harness.fixture.detectChanges();
  }

  async function visit(url: string): Promise<void> {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([{ path: 'tendances', component: MarketPage }], withComponentInputBinding()),
        { provide: BASE_PATH, useValue: BASE },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    harness = await RouterTestingHarness.create();
    const navigation = harness.navigateByUrl(url);
    await settle();
    await navigation;
    await settle();
    root = harness.routeNativeElement as HTMLElement;
  }

  const text = (selector: string) =>
    root.querySelector(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  it('says so when the server has it off, and asks for nothing else', async () => {
    answers['/api/v1/market/capabilities'] = { available: false };
    await visit('/tendances');

    expect(text('.market__notice')).toBe(
      'Les tendances du marché ne sont pas disponibles pour le moment.',
    );
    expect(root.querySelector('[data-model-picker]')).toBeNull();
    expect(backend.match((request) => request.url.includes('/overview'))).toHaveLength(0);
  });

  it('shows what is on sale by fuel and body type, with the demo banner and the count behind it', async () => {
    await visit('/tendances');

    expect(text('[data-demo]')).toContain('Données de démonstration.');
    expect(text('[data-fuels]')).toContain('Essence');
    expect(text('[data-fuels]')).toContain('100 annonces · 57 %');
    expect(text('[data-pick-note]')).toBe(
      'Seuls les modèles qui ont assez d’annonces en ligne pour leurs tendances sont proposés.',
    );
    expect(text('[data-fuels]')).toContain('Autres');
    expect(text('[data-overview-source]')).toBe(
      'D’après 176 annonces en vente le 5 décembre 2026, dont 175 de démonstration.',
    );
    // No model chosen yet: the picker, by make.
    const options = Array.from(root.querySelectorAll('[data-model-picker] option')).map((o) =>
      o.textContent?.trim(),
    );
    expect(options).toEqual(['Choisissez un modèle', 'Peugeot 208']);
    expect(root.querySelector('[data-years]')).toBeNull();
  });

  it('gives counts without percentages under the minimum for shares', async () => {
    answers['/api/v1/market/overview'] = {
      ...OVERVIEW,
      listingCount: 12,
      demoCount: 0,
      sharesShown: false,
    };
    await visit('/tendances');

    expect(text('[data-fuels]')).not.toContain('%');
    expect(text('.market__section:last-of-type')).toContain(
      'Pas assez d’annonces pour des pourcentages (12 sur 30)',
    );
    expect(text('[data-overview-source]')).toBe('D’après 12 annonces en vente le 5 décembre 2026.');
  });

  it('draws a model’s medians by year and its spread, with their tables and the listing’s price marked', async () => {
    await visit('/tendances?modele=m208&prix=12500');

    expect(text('[data-years] figcaption')).toBe(
      'Prix médian par année de mise en circulation · Peugeot 208',
    );
    expect(root.querySelector('app-year-chart svg')).not.toBeNull();
    // 2022 is missing: two runs, so two lines.
    expect(root.querySelectorAll('app-year-chart .chart__line')).toHaveLength(2);
    expect(root.querySelectorAll('app-year-chart .chart__point')).toHaveLength(3);
    const cells = Array.from(root.querySelectorAll('[data-years] tbody tr:first-child > *')).map(
      (cell) => cell.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(cells).toEqual(['2020', '12 000 €', '11 000 €', '13 000 €', '6']);

    expect(root.querySelectorAll('app-histogram-chart .chart__bar')).toHaveLength(3);
    expect(root.querySelector('app-histogram-chart .chart__bar--marked')).not.toBeNull();
    expect(root.querySelector('app-histogram-chart .chart__marker')).not.toBeNull();
    expect(text('[data-marker]')).toBe('Le prix de cette annonce : 12 500 €');
    const bins = Array.from(root.querySelectorAll('[data-histogram] tbody th')).map((cell) =>
      cell.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(bins).toEqual(['Moins de 11 000 €', '11 000 € à 13 000 €', '13 000 € et plus']);

    expect(text('[data-source]')).toBe(
      'D’après les prix demandés de 24 annonces en ligne le 5 décembre 2026. Ce sont des prix demandés par les vendeurs, pas des prix de vente.',
    );
    // The model has two fuels: a choice of one.
    const fuels = Array.from(root.querySelectorAll('[data-fuel-picker] option')).map((o) =>
      o.textContent?.trim(),
    );
    expect(fuels).toEqual(['Toutes énergies', 'Essence', 'Diesel']);
  });

  it('opens and closes a chart’s data table, which screen readers always have', async () => {
    await visit('/tendances?modele=m208');
    const table = root.querySelector('[data-years] table')!;
    const toggle = root.querySelector<HTMLButtonElement>('[data-years] .market__toggle')!;

    expect(table.classList.contains('visually-hidden')).toBe(true);
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    toggle.click();
    harness.fixture.detectChanges();
    expect(table.classList.contains('visually-hidden')).toBe(false);
    expect(toggle.textContent?.trim()).toBe('Masquer les données');
  });

  it('says how far a model is from a page, and from a spread, instead of drawing them', async () => {
    answers['/api/v1/market/models/m208'] = {
      ...TREND,
      listingCount: 7,
      enough: false,
      years: [],
      histogram: undefined,
      demoCount: 7,
    };
    await visit('/tendances?modele=m208');

    expect(text('[data-not-enough]')).toBe(
      'Pas assez d’annonces pour les tendances de ce modèle : 7 sur 10, et il faut deux années d’au moins 5 annonces.',
    );
    expect(text('[data-too-few]')).toBe(
      'Pas assez d’annonces pour une répartition des prix (7 sur 20).',
    );
    expect(root.querySelector('app-year-chart')).toBeNull();
    expect(text('[data-source]')).toContain('dont 7 de démonstration');
  });

  it('says when no model has enough listings yet', async () => {
    answers['/api/v1/market/models'] = [];
    await visit('/tendances');

    expect(text('.market__empty')).toBe(
      'Aucun modèle n’a encore assez d’annonces pour ses tendances : il en faut au moins 10, avec 5 annonces la même année sur deux années.',
    );
  });

  it('asks for one fuel when the address names one', async () => {
    answers['/api/v1/market/models/m208'] = { ...TREND, fuel: 'DIESEL' };
    await visit('/tendances?modele=m208&energie=DIESEL');

    const asked = backend.match(() => true);
    expect(asked).toHaveLength(0);
    expect(root.querySelector<HTMLSelectElement>('[data-fuel-picker]')?.value).toBe('DIESEL');
  });
});
