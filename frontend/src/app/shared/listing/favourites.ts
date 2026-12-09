import { Injectable, computed, signal } from '@angular/core';

import { PublicListingSummary } from '../../core/api';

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
}

/**
 * The listings a visitor has marked with the heart, in this browser.
 *
 * <p>Per browser and nothing more: there is no account behind it and nothing is sent to
 * the API. It is the interface of a feature, kept honest — the heart remembers what was
 * marked, on this device, until the browser's storage is cleared — not a saved-listings
 * service, which would need the backend.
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

  has(id: string): boolean {
    return this.lookup().has(id);
  }

  /** Marks the listing, with what it looks like now when known, or unmarks it. */
  toggle(id: string, listing?: PublicListingSummary | null, now: Date = new Date()): void {
    if (this.has(id)) {
      this.remove(id);
      return;
    }
    const entry: Favourite = { id, savedAt: now.toISOString(), listing: listing ?? null };
    this.store([entry, ...this.saved()].slice(0, FAVOURITES_LIMIT));
  }

  remove(id: string): void {
    this.store(this.saved().filter((entry) => entry.id !== id));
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
    return item ? { id: item, savedAt: null, listing: null } : null;
  }
  if (typeof item !== 'object' || item === null) {
    return null;
  }
  const { id, savedAt, listing } = item as Record<string, unknown>;
  if (typeof id !== 'string' || !id) {
    return null;
  }
  return {
    id,
    savedAt: typeof savedAt === 'string' ? savedAt : null,
    listing: typeof listing === 'object' && listing !== null && !Array.isArray(listing) ? (listing as PublicListingSummary) : null,
  };
}

function write(entries: readonly Favourite[]): void {
  try {
    localStorage.setItem(FAVOURITES_STORAGE_KEY, JSON.stringify(entries));
  } catch {
    // Not remembered, still marked. See the class comment.
  }
}
