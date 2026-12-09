import { Injectable, computed, signal } from '@angular/core';

import { PublicListingSummary } from '../../core/api';

/** The `localStorage` key. Listed on the cookies page, whose spec reads it from here. */
export const COMPARISON_STORAGE_KEY = 'autox.compare';

/**
 * Most listings compared at once. Four columns still fit a desktop screen side by side, and the
 * app keeps the same limit (`comparisonLimit`, which its test reads from here).
 */
export const COMPARISON_LIMIT = 4;

/** One listing in the comparison: the listing as it was when added, shown until the API answers. */
export interface Compared {
  readonly id: string;
  readonly listing: PublicListingSummary | null;
}

/**
 * The listings a visitor has put side by side, in this browser only — like the favourites, no
 * account and nothing sent to the API. Kept in the order they were added: the comparison's
 * columns stay where the visitor put them.
 *
 * <p>Storage may be missing or refuse writes; the comparison then lasts the visit.
 */
@Injectable({ providedIn: 'root' })
export class Comparison {
  private readonly saved = signal<readonly Compared[]>(read());

  readonly entries = this.saved.asReadonly();
  readonly count = computed(() => this.saved().length);
  readonly full = computed(() => this.saved().length >= COMPARISON_LIMIT);
  private readonly lookup = computed(() => new Set(this.saved().map((entry) => entry.id)));

  has(id: string): boolean {
    return this.lookup().has(id);
  }

  /** Adds or removes the listing. Returns false, changing nothing, when adding to a full comparison. */
  toggle(id: string, listing?: PublicListingSummary | null): boolean {
    if (this.has(id)) {
      this.remove(id);
      return true;
    }
    if (this.full()) {
      return false;
    }
    this.store([...this.saved(), { id, listing: listing ?? null }]);
    return true;
  }

  remove(id: string): void {
    this.store(this.saved().filter((entry) => entry.id !== id));
  }

  clear(): void {
    this.store([]);
  }

  private store(next: readonly Compared[]): void {
    this.saved.set(next);
    try {
      localStorage.setItem(COMPARISON_STORAGE_KEY, JSON.stringify(next));
    } catch {
      // Not remembered, still compared, for this visit.
    }
  }
}

function read(): readonly Compared[] {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(COMPARISON_STORAGE_KEY) ?? '[]');
    if (!Array.isArray(parsed)) {
      return [];
    }
    // Validated, not trusted: written by an earlier version, or by hand.
    const seen = new Set<string>();
    const entries: Compared[] = [];
    for (const item of parsed) {
      if (typeof item !== 'object' || item === null) {
        continue;
      }
      const { id, listing } = item as Record<string, unknown>;
      if (typeof id === 'string' && id && !seen.has(id)) {
        seen.add(id);
        entries.push({
          id,
          listing: typeof listing === 'object' && listing !== null && !Array.isArray(listing) ? (listing as PublicListingSummary) : null,
        });
      }
    }
    return entries.slice(0, COMPARISON_LIMIT);
  } catch {
    return [];
  }
}
