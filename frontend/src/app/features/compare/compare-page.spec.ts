import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { BASE_PATH, Gearbox, PublicListingDetail } from '../../core/api';
import { Comparison } from '../../shared/listing/comparison';
import { ComparePage } from './compare-page';

const BASE = 'http://api.test';

function detail(id: string, overrides: Partial<PublicListingDetail> = {}): PublicListingDetail {
  return {
    id,
    priceAmount: 1_500_000,
    currencyCode: 'EUR',
    mileageKm: 50_000,
    vehicle: { make: 'Renault', model: 'Clio', firstRegistrationYear: 2021, gearbox: Gearbox.MANUAL },
    ...overrides,
  };
}

/** « Comparer »: the listings side by side, as they are now. */
describe('ComparePage', () => {
  let fixture: ComponentFixture<ComparePage>;
  let backend: HttpTestingController;

  beforeEach(() => localStorage.clear());
  afterEach(() => localStorage.clear());

  async function render(ids: string[]): Promise<HTMLElement> {
    localStorage.setItem('autox.compare', JSON.stringify(ids.map((id) => ({ id, listing: { id, make: 'Renault', model: 'Clio' } }))));
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: BASE_PATH, useValue: BASE }],
    });
    backend = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ComparePage);
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  async function answer(id: string, body: PublicListingDetail | 404): Promise<void> {
    const request = backend.expectOne(`${BASE}/api/v1/listings/${id}`);
    if (body === 404) {
      request.flush(null, { status: 404, statusText: 'Not Found' });
    } else {
      request.flush(body);
    }
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function cells(page: HTMLElement, row: string): string[] {
    return [...page.querySelectorAll(`[data-row="${row}"] td`)].map((cell) => cell.textContent!.replace(/\s+/g, ' ').trim());
  }

  it('says there is nothing to compare yet, with the way to the search', async () => {
    const page = await render([]);

    expect(page.querySelector('[data-empty]')?.textContent).toContain('Rien à comparer');
    expect(page.querySelector('table')).toBeNull();
  });

  it('is a table with a column per listing, the best of each row marked in words', async () => {
    const page = await render(['a', 'b']);
    await answer('a', detail('a'));
    await answer('b', detail('b', { priceAmount: 1_300_000, mileageKm: 80_000 }));

    const heads = [...page.querySelectorAll('th[scope="col"]')];
    expect(heads).toHaveLength(2);
    expect(heads[0].querySelector('[data-open]')?.getAttribute('href')).toBe('/annonces/a');
    expect(page.querySelectorAll('th[scope="row"]').length).toBeGreaterThan(10);
    expect(cells(page, 'price')).toEqual([expect.stringMatching(/^15\s?000 €$/), expect.stringMatching(/13\s?000 € Le meilleur$/)]);
    expect(cells(page, 'mileage')[0]).toContain('Le meilleur');
    // The default financing and the legal warning, with any monthly figure.
    expect(page.querySelector('[data-financing-note]')?.textContent).toContain('Un crédit vous engage');
  });

  it('keeps only the rows that differ on request', async () => {
    const page = await render(['a', 'b']);
    await answer('a', detail('a'));
    await answer('b', detail('b', { priceAmount: 1_300_000 }));

    const checkbox = page.querySelector('[data-differences]') as HTMLInputElement;
    checkbox.checked = true;
    checkbox.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    const rows = [...page.querySelectorAll('tbody tr')].map((row) => row.getAttribute('data-row'));
    expect(rows).toEqual(['price', 'monthly']);
  });

  it('shows a listing no longer online as unavailable, and removes a column', async () => {
    const page = await render(['a', 'gone']);
    await answer('a', detail('a'));
    await answer('gone', 404);

    const goneHead = page.querySelector('[data-column="gone"]')!;
    expect(goneHead.querySelector('[data-unavailable]')?.textContent).toContain('Annonce indisponible');
    expect(goneHead.querySelector('[data-open]')).toBeNull();
    expect(cells(page, 'price')[1]).toBe('—');

    (goneHead.querySelector('[data-remove]') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(TestBed.inject(Comparison).entries().map((entry) => entry.id)).toEqual(['a']);
    expect(page.querySelectorAll('th[scope="col"]')).toHaveLength(1);
  });
});
