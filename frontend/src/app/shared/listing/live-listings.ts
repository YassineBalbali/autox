import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, Signal, WritableSignal, inject, signal } from '@angular/core';

import { ListingsPublicService, PublicListingDetail, PublicListingSummary } from '../../core/api';
import { summaryOfDetail } from './summary';

/**
 * A listing kept on this device, as it is now:
 * - `loading`: the API has not answered yet;
 * - `live`: online, with its page and its card;
 * - `gone`: 404, the listing is no longer online (sold, withdrawn, expired, removed — the API
 *   does not say which, so neither do we);
 * - `failed`: any other failure. The listing may well still be online: the page shows what was
 *   kept of it rather than calling it gone.
 */
export type LiveListing =
  | { readonly kind: 'loading' }
  | { readonly kind: 'live'; readonly detail: PublicListingDetail; readonly summary: PublicListingSummary }
  | { readonly kind: 'gone' }
  | { readonly kind: 'failed' };

/**
 * Asks the API for listings kept in the browser — the favourites, the comparison — one at a
 * time, each once per page. There is no endpoint for several listings at once, and a new one
 * would be a new way of calling the backend; one listing's page is the call the site already
 * makes for every listing it shows.
 *
 * <p>Provided by the page that uses it, so leaving the page forgets the answers and coming back
 * asks again: a price that changed meanwhile is shown as it is.
 */
@Injectable()
export class LiveListings {
  private readonly api = inject(ListingsPublicService);
  private readonly states = new Map<string, WritableSignal<LiveListing>>();

  of(id: string): Signal<LiveListing> {
    let state = this.states.get(id);
    if (!state) {
      const created = signal<LiveListing>({ kind: 'loading' });
      state = created;
      this.states.set(id, created);
      this.api.detail({ id }).subscribe({
        next: (detail) => created.set({ kind: 'live', detail, summary: summaryOfDetail(detail) }),
        error: (error: unknown) =>
          created.set({ kind: error instanceof HttpErrorResponse && error.status === 404 ? 'gone' : 'failed' }),
      });
    }
    return state.asReadonly();
  }
}

/**
 * The price kept with a listing and its price now, when it has gone down: what « Prix en baisse »
 * says. A sale's price only — a lease is read by its monthly payment, which this does not keep.
 */
export function priceDrop(
  kept: PublicListingSummary | null | undefined,
  now: PublicListingSummary | null | undefined,
): { readonly was: number; readonly now: number } | null {
  if (!kept || !now || kept.leasing || now.leasing) {
    return null;
  }
  const was = kept.priceAmount;
  const current = now.priceAmount;
  if (was === undefined || current === undefined || kept.currencyCode !== now.currencyCode) {
    return null;
  }
  return current < was ? { was, now: current } : null;
}
