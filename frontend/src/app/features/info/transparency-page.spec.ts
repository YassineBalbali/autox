import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { describe, expect, it } from 'vitest';

import { routes } from '../../app.routes';
import { BASE_PATH, TransparencyFigures, TransparencyPage as Page } from '../../core/api';
import { FOOTER_COLUMNS } from '../../layout/site-footer';
import { TransparencyPage } from './transparency-page';
import { durationFr, shareFr, transparencyCsv, transparencyCsvName, transparencyRows } from './transparency';

const BASE = 'http://api.test';
const URL = `${BASE}/api/v1/transparency`;

const figures = (over: Partial<TransparencyFigures> = {}): TransparencyFigures => ({
  year: 2026,
  from: '2026-01-01',
  to: '2026-12-17',
  yearInProgress: true,
  demoPeriod: true,
  computedAt: '2026-12-17T10:00:00Z',
  notices: {
    total: 7,
    listingReasons: [
      { code: 'SCAM', count: 3 },
      { code: 'MISLEADING', count: 2 },
    ],
    messageReasons: [{ code: 'SCAM', count: 2 }],
    fromAccounts: 5,
    fromPeopleWithoutAccount: 1,
    fromTrustedFlaggers: 1,
    upheld: 3,
    dismissed: 2,
    open: 2,
    medianHoursToDecision: 5.25,
  },
  actions: {
    total: 4,
    byRestriction: [
      { code: 'LISTING_REMOVED', count: 3 },
      { code: 'ACCOUNT_WARNED', count: 1 },
    ],
    bySource: [
      { code: 'USER_NOTICE', count: 3 },
      { code: 'AUTOMATED_DETECTION', count: 1 },
    ],
    automatedDecisions: 0,
    reversed: 1,
  },
  appeals: { received: 2, upheld: 1, reversed: 1, open: 0, medianHoursToDecision: 50 },
  detection: { listingsFlagged: 4, flaggedThenRemoved: 3, listingsHeld: 1, heldThenRemoved: 1 },
  accounts: { warnings: 1, suspensionsFor30Days: 0, suspensionsWithoutEnd: 1, reporterWarnings: 0, reportersDeprioritised: 0 },
  ...over,
});

describe('the transparency figures', () => {
  it('say a median and a share as a reader does', () => {
    expect(durationFr(null)).toBe('—');
    expect(durationFr(0.25)).toBe('15 min');
    expect(durationFr(5.25)).toBe('5,3 h');
    expect(durationFr(50)).toBe('2,1 jours');
    expect(shareFr(3, 4)).toBe('3 sur 4 (75 %)');
    expect(shareFr(0, 0)).toBe('0');
  });

  it('name every code in words', () => {
    const labels = transparencyRows(figures()).map((row) => row.label);
    expect(labels).toContain('Arnaque');
    expect(labels).toContain('Annonce retirée');
    expect(labels).toContain('Avertissement');
    expect(labels).toContain('Détection automatique, décision humaine');
    expect(labels.some((label) => /^[A-Z_]+$/.test(label))).toBe(false);
  });

  it('write the same rows as a CSV that says what period it covers and that it is the demo’s', () => {
    const csv = transparencyCsv(figures());
    expect(csv.startsWith('﻿Rubrique;Indicateur;Valeur\r\n')).toBe(true);
    expect(csv).toContain('Période;Année 2026;du 1 janvier 2026 au 17 décembre 2026');
    expect(csv).toContain('Période;Nature des chiffres;Période de démonstration : pas une activité réelle');
    expect(csv).toContain('Signalements reçus;Signalements reçus;7');
    expect(csv).toContain('Détection automatique;  Dont refusées ou retirées ensuite par une personne;3 sur 4 (75 %)');
    expect(transparencyCsvName(figures())).toBe('autox-transparence-2026.csv');
    expect(transparencyCsv(figures({ demoPeriod: false }))).toContain('Nature des chiffres;Activité réelle');
  });
});

describe('TransparencyPage', () => {
  let harness: RouterTestingHarness;
  let backend: HttpTestingController;
  let root: HTMLElement;

  const text = () => (root.textContent ?? '').replace(/\s+/g, ' ');

  async function visit(url: string, page: Page | null): Promise<void> {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([{ path: 'transparence', component: TransparencyPage }], withComponentInputBinding()),
        { provide: BASE_PATH, useValue: BASE },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    harness = await RouterTestingHarness.create(url);
    root = harness.routeNativeElement as HTMLElement;
    const request = backend.expectOne((candidate) => candidate.url === URL);
    if (page) {
      request.flush(page);
    } else {
      request.flush({ code: 'INTERNAL_ERROR' }, { status: 500, statusText: 'Server Error' });
    }
    await harness.fixture.whenStable();
  }

  it('is public, lazy, and in the footer', () => {
    const route = routes.find((candidate) => candidate.path === 'transparence');
    expect(route?.loadComponent).toBeTypeOf('function');
    expect(route?.canActivate).toBeUndefined();
    expect(FOOTER_COLUMNS.flatMap((column) => column.items).some((item) => item.path === 'transparence')).toBe(true);
  });

  it('shows the year’s figures by section, labelled as the demo period', async () => {
    await visit('/transparence', { years: [2025, 2026], figures: figures() });

    expect(root.querySelectorAll('h1')).toHaveLength(1);
    expect(root.querySelector('[data-demo]')?.textContent).toContain('Période de démonstration');
    expect(text()).toContain('du 1 janvier 2026 au 17 décembre 2026, année en cours');
    expect(Array.from(root.querySelectorAll('table')).map((table) => table.getAttribute('data-section'))).toEqual([
      'notices',
      'actions',
      'appeals',
      'detection',
      'accounts',
    ]);
    const median = Array.from(root.querySelectorAll('[data-section=notices] tr')).find((tr) =>
      tr.querySelector('th')?.textContent?.includes('Délai médian'),
    );
    expect(median?.querySelector('td')?.textContent?.trim()).toBe('5,3 h');
    const options = Array.from(root.querySelectorAll('[data-year] option')).map((option) => option.textContent?.trim());
    expect(options).toEqual(['2026', '2025']);
  });

  it('says nothing of a demo once launched, and asks for the year in the address', async () => {
    await visit('/transparence?annee=2025', {
      years: [2025, 2026],
      figures: figures({ year: 2025, demoPeriod: false, yearInProgress: false, to: '2025-12-31' }),
    });
    expect(backend.match(() => true)).toHaveLength(0);
    expect(root.querySelector('[data-demo]')).toBeNull();
    expect(root.querySelector('[data-period]')?.textContent).not.toContain('année en cours');
  });

  it('changes the year through the address', async () => {
    await visit('/transparence', { years: [2025, 2026], figures: figures() });
    const select = root.querySelector('[data-year]') as HTMLSelectElement;
    select.value = '2025';
    select.dispatchEvent(new Event('change'));
    await harness.fixture.whenStable();

    expect(TestBed.inject(Router).url).toBe('/transparence?annee=2025');
    const request = backend.expectOne((candidate) => candidate.url === URL);
    expect(request.request.params.get('year')).toBe('2025');
  });

  it('explains a failure with a way to retry', async () => {
    await visit('/transparence', null);
    expect(root.querySelector('.alert--error')).not.toBeNull();
  });
});
