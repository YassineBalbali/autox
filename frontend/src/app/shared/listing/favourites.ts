import { Injectable, computed, signal } from '@angular/core';
import { Subject } from 'rxjs';

import { AccountFavourite, PublicListingSummary } from '../../core/api';

/** The `localStorage` key. Listed on the cookies page, whose spec reads it from here. */
export const FAVOURITES_STORAGE_KEY = 'autox.favourites';

/**
 * Most favourites one browser keeps. Far above what anyone saves by hand; it exists so a
 * script or a stuck button cannot grow the stored entry without bound.
 */
export const FAVOURITES_LIMIT = 200;

/**
 * One saved listing: when, and the listing as it was then — what « Mes favoris » shows while it
 * asks for the listing as it is now, what it still shows of a listing that went offline, and the
 * price a « Prix en baisse » is measured from. The app's `Favourite`, in the same shape.
 *
 * <p>`savedAt` and `listing` are null for an entry kept by an earlier version, which stored the
 * id alone: such a listing is shown as it is now, and is never « en baisse » (nothing to compare).
 */
export interface Favourite {
  readonly id: string;
  readonly savedAt: string | null;
  readonly listing: PublicListingSummary | null;
  /**
   * The price when saved, as the account keeps it: for a favourite saved on another device, whose
   * listing this browser never saw. Absent otherwise.
   */
  readonly savedPrice?: SavedPrice | null;
  /**
   * The account this favourite belongs to: the one signed in when it was saved, or whose list it
   * came from. Null or absent for one saved while nobody was signed in. The merge at sign-in gives
   * an account only its own and the ownerless ones ({@link mergeableBy}), never another account's.
   */
  readonly owner?: string | null;
}

/**
 * The owner of a favourite no account may receive at a merge: a heart pressed while signed in but
 * before the account's id is known (a session restored from storage, before the header has read
 * `/me`), or an entry stored before favourites had owners, which may be an earlier account's list.
 * Entries written now always carry `owner`, null for one saved signed out.
 */
export const UNKNOWN_ACCOUNT = '?';

/** Whether the merge at sign-in may give this favourite to `account`. */
export function mergeableBy(entry: Favourite, account: string): boolean {
  return !entry.owner || entry.owner === account;
}

/** A price in minor units, with its currency. */
export interface SavedPrice {
  readonly amount: number;
  readonly currency: string;
}

/** A heart pressed or released, for the account's copy to follow. */
export interface FavouriteChange {
  readonly kind: 'add' | 'remove';
  readonly id: string;
}

/**
 * The listings a visitor has marked with the heart, in this browser.
 *
 * <p>Per browser. When the server keeps favourites on the account and someone is signed in,
 * {@link AccountFavourites} merges this list into the account's and makes each change follow;
 * this class knows nothing of that, it only reports {@link Favourites.changes} and takes
 * {@link Favourites.adopt}.
 *
 * <p>Storage may be missing or refuse writes (a private window, blocked site data). The
 * hearts then still work for the visit; they are only not remembered.
 */
@Injectable({ providedIn: 'root' })
export class Favourites {
  private readonly saved = signal<readonly Favourite[]>(read());

  /** Most recently marked first. */
  readonly entries = this.saved.asReadonly();

  /** Most recently marked first. */
  readonly ids = computed(() => this.saved().map((entry) => entry.id));

  private readonly lookup = computed(() => new Set(this.ids()));

  /** Each heart pressed or released here (not {@link adopt}): what the account's copy follows. */
  readonly changes = new Subject<FavouriteChange>();

  /**
   * The id of the account signed in, kept up to date by {@link AccountFavourites}: the
   * {@link Favourite.owner} of a heart pressed now. Null while nobody is.
   */
  account: string | null = null;

  has(id: string): boolean {
    return this.lookup().has(id);
  }

  /** Marks the listing, with what it looks like now when known, or unmarks it. */
  toggle(id: string, listing?: PublicListingSummary | null, now: Date = new Date()): void {
    if (this.has(id)) {
      this.remove(id);
      return;
    }
    const entry: Favourite = {
      id,
      savedAt: now.toISOString(),
      listing: listing ?? null,
      owner: this.account,
    };
    this.store([entry, ...this.saved()].slice(0, FAVOURITES_LIMIT));
    this.changes.next({ kind: 'add', id });
  }

  remove(id: string): void {
    this.store(this.saved().filter((entry) => entry.id !== id));
    this.changes.next({ kind: 'remove', id });
  }

  /**
   * The account's favourites become this browser's, after a merge at sign-in. What this browser
   * kept of a listing stays with it; one saved elsewhere keeps the account's price.
   */
  adopt(account: readonly AccountFavourite[], owner: string): void {
    const kept = new Map(this.saved().map((entry) => [entry.id, entry]));
    this.store(
      account.slice(0, FAVOURITES_LIMIT).map((favourite) => ({
        id: favourite.listingId,
        savedAt: favourite.savedAt,
        listing: kept.get(favourite.listingId)?.listing ?? null,
        savedPrice: { amount: favourite.savedPriceAmount, currency: favourite.savedCurrencyCode },
        owner,
      })),
    );
  }

  /**
   * Forgets every favourite in this browser, at the sign-out of an account whose list they were:
   * the account keeps them, and the next person to use the browser starts with none.
   */
  clear(): void {
    this.store([]);
  }

  private store(next: readonly Favourite[]): void {
    this.saved.set(next);
    write(next);
  }
}

function read(): readonly Favourite[] {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(FAVOURITES_STORAGE_KEY) ?? '[]');
    if (!Array.isArray(parsed)) {
      return [];
    }
    // Whatever is stored was written by an earlier version of this code, or by hand:
    // anything that is not an id or an entry is ignored rather than trusted.
    const seen = new Set<string>();
    const entries: Favourite[] = [];
    for (const item of parsed) {
      const entry = entryOf(item);
      if (entry && !seen.has(entry.id)) {
        seen.add(entry.id);
        entries.push(entry);
      }
    }
    return entries.slice(0, FAVOURITES_LIMIT);
  } catch {
    return [];
  }
}

/** An id alone (as stored before « Mes favoris »), or an entry; null for anything else. */
function entryOf(item: unknown): Favourite | null {
  if (typeof item === 'string') {
    return item ? { id: item, savedAt: null, listing: null, owner: UNKNOWN_ACCOUNT } : null;
  }
  if (typeof item !== 'object' || item === null) {
    return null;
  }
  const { id, savedAt, listing, savedPrice, owner } = item as Record<string, unknown>;
  if (typeof id !== 'string' || !id) {
    return null;
  }
  return {
    id,
    savedAt: typeof savedAt === 'string' ? savedAt : null,
    listing:
      typeof listing === 'object' && listing !== null && !Array.isArray(listing)
        ? (listing as PublicListingSummary)
        : null,
    savedPrice: savedPriceOf(savedPrice),
    owner: !('owner' in item) ? UNKNOWN_ACCOUNT : typeof owner === 'string' && owner ? owner : null,
  };
}

function savedPriceOf(value: unknown): SavedPrice | null {
  if (typeof value !== 'object' || value === null) {
    return null;
  }
  const { amount, currency } = value as Record<string, unknown>;
  return typeof amount === 'number' && typeof currency === 'string' ? { amount, currency } : null;
}

function write(entries: readonly Favourite[]): void {
  try {
    localStorage.setItem(FAVOURITES_STORAGE_KEY, JSON.stringify(entries));
  } catch {
    // Not remembered, still marked. See the class comment.
  }
}
