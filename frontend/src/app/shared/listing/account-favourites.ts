import { DestroyRef, Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, map, of, shareReplay, switchMap } from 'rxjs';

import { FavouriteMergeItem, FavouritesService } from '../../core/api';
import { AuthService } from '../../core/auth/auth.service';
import { Favourite, Favourites, UNKNOWN_ACCOUNT, mergeableBy } from './favourites';

/**
 * Favourites on the account (features M3), when the server has them and someone is signed in.
 *
 * <p>At sign-in this browser's favourites that are the account's own or nobody's (saved signed
 * out) join the account's (a union, the newest 200 kept) and the result becomes this browser's
 * list, so the hearts show the same thing on every device. While signed in, each heart pressed or
 * released follows to the account; a failure is not retried, the next sign-in's merge catches it
 * up.
 *
 * <p>At sign-out, or when the session ends on its own, a list that was the account's is cleared
 * from the browser: the account keeps it, and whoever signs in next must not receive it. Each
 * favourite carries its owner and the merge never gives one to another account, so even a list
 * that could not be cleared (its merge never succeeded) does not reach them. While the server keeps
 * favourites on devices only, nothing is merged and nothing is cleared.
 *
 * <p>Started once by the app's root, so it listens for the whole visit.
 */
@Injectable({ providedIn: 'root' })
export class AccountFavourites {
  private readonly api = inject(FavouritesService);
  private readonly auth = inject(AuthService);
  private readonly favourites = inject(Favourites);

  /** Whether this server keeps favourites on the account: off until it says so, and off when it cannot be asked. */
  readonly available = toSignal(
    this.api.favouritesCapabilities().pipe(
      map((capabilities) => capabilities.available === true),
      catchError(() => of(false)),
      shareReplay({ bufferSize: 1, refCount: false }),
    ),
    { initialValue: false },
  );

  private readonly merged = signal(false);
  private readonly added = signal(0);

  /** Whether the hearts are, right now, the account's. */
  readonly synced = computed(() => this.merged() && this.auth.isAuthenticated());

  /**
   * The one line « Mes favoris » shows about it: how many of this browser's joined the account at
   * this sign-in, or that the list is the account's. Null when it is not.
   */
  readonly notice = computed(() => {
    if (!this.synced()) {
      return null;
    }
    const added = this.added();
    if (added === 1) {
      return 'Le favori de ce navigateur a rejoint votre compte.';
    }
    return added > 1
      ? `${added} favoris de ce navigateur ont rejoint votre compte.`
      : 'Vos favoris sont enregistrés sur votre compte.';
  });

  private merging = false;

  constructor() {
    effect(() => {
      const signedIn = this.auth.isAuthenticated();
      const account = this.auth.user()?.id ?? null;
      const available = this.available();
      untracked(() => {
        this.favourites.account = signedIn ? (account ?? UNKNOWN_ACCOUNT) : null;
        if (signedIn && account && available) {
          this.merge(account);
        } else if (!signedIn) {
          if (this.merged()) {
            this.favourites.clear();
          }
          this.merged.set(false);
          this.added.set(0);
        }
      });
    });
    const changes = this.favourites.changes.subscribe((change) => {
      if (!this.synced()) {
        return;
      }
      const request =
        change.kind === 'add'
          ? this.api.addMyFavourite({ listingId: change.id })
          : this.api.removeMyFavourite({ listingId: change.id });
      // A listing gone offline cannot be added: the account simply does not follow it.
      request.subscribe({ error: () => undefined });
    });
    inject(DestroyRef).onDestroy(() => changes.unsubscribe());
  }

  /** The merge at sign-in, of this browser's favourites that are the account's or nobody's. */
  private merge(account: string): void {
    if (this.merging || this.merged()) {
      return;
    }
    this.merging = true;
    const device = this.favourites.entries().filter((entry) => mergeableBy(entry, account));
    const items = device.map(mergeItem);
    // The account's list first, to say how many of this browser's are new to it.
    this.api
      .listMyFavourites()
      .pipe(
        switchMap((before) =>
          this.api
            .mergeMyFavourites({ favouriteMergeRequest: { items } })
            .pipe(
              map((after) => ({
                before: new Set(before.map((favourite) => favourite.listingId)),
                after,
              })),
            ),
        ),
      )
      .subscribe({
        next: ({ before, after }) => {
          this.merging = false;
          if (!this.auth.isAuthenticated() || this.auth.user()?.id !== account) {
            return;
          }
          const kept = new Set(after.map((favourite) => favourite.listingId));
          this.favourites.adopt(after, account);
          this.added.set(
            device.filter((entry) => kept.has(entry.id) && !before.has(entry.id)).length,
          );
          this.merged.set(true);
        },
        error: () => {
          this.merging = false;
        },
      });
  }
}

/** A device favourite as the merge takes it: its date, and the price it was saved at when known. */
export function mergeItem(entry: Favourite): FavouriteMergeItem {
  const listing = entry.listing && !entry.listing.leasing ? entry.listing : null;
  const price =
    listing?.priceAmount !== undefined && listing.currencyCode
      ? { savedPriceAmount: listing.priceAmount, savedCurrencyCode: listing.currencyCode }
      : entry.savedPrice
        ? {
            savedPriceAmount: entry.savedPrice.amount,
            savedCurrencyCode: entry.savedPrice.currency,
          }
        : {};
  return { listingId: entry.id, ...(entry.savedAt ? { savedAt: entry.savedAt } : {}), ...price };
}
