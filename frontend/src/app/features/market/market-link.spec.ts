import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';

import { BASE_PATH } from '../../core/api';
import { MarketLink } from './market-link';

const BASE = 'http://api.test';

/** The way to a model's trends: only where it leads to a page with figures. */
describe('MarketLink', () => {
  async function render(
    available: boolean,
    modelId: string,
    priceAmount?: number,
  ): Promise<HTMLElement> {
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
    const fixture = TestBed.createComponent(MarketLink);
    fixture.componentRef.setInput('modelId', modelId);
    fixture.componentRef.setInput('priceAmount', priceAmount);
    fixture.detectChanges();
    backend.expectOne(`${BASE}/api/v1/market/capabilities`).flush({ available });
    await new Promise((resolve) => setTimeout(resolve));
    fixture.detectChanges();
    if (available) {
      backend
        .expectOne(`${BASE}/api/v1/market/models`)
        .flush([
          { makeId: 'mk1', make: 'Peugeot', modelId: 'm208', model: '208', listingCount: 24 },
        ]);
      await new Promise((resolve) => setTimeout(resolve));
      fixture.detectChanges();
    }
    backend.verify();
    return fixture.nativeElement as HTMLElement;
  }

  it('links a model with a page to it, with the listing’s price for the spread', async () => {
    const link = (await render(true, 'm208', 1_250_000)).querySelector('a[data-market-link]')!;

    expect(link.textContent?.trim()).toBe('Les prix des Peugeot 208 sur AutoX');
    expect(link.getAttribute('href')).toBe('/tendances?modele=m208&prix=12500');
  });

  it('shows nothing for a model without a page', async () => {
    expect((await render(true, 'm3008')).querySelector('a')).toBeNull();
  });

  it('shows nothing, and asks for no models, while the server has the feature off', async () => {
    expect((await render(false, 'm208')).querySelector('a')).toBeNull();
  });
});
