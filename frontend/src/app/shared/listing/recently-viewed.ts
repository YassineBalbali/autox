import { Injectable, computed, signal } from '@angular/core';

import { PublicListingSummary } from '../../core/api';

/** The `localStorage` key. Listed on the cookies page, whose spec reads it from here. */
export const RECENTLY_VIEWED_STORAGE_KEY = 'autox.recent.viewed';

/** How many listings are remembered: the last 20 opened (docs/features-plan.md, 6.1). */
export const RECENTLY_VIEWED_LIMIT = 20;

/** One listing opened: when, and the card as it was then, to show « Vus récemment » at once. */
export interface RecentlyViewedEntry {
  readonly id: string;
  readonly viewedAt: string;
  readonly listing: PublicListingSummary | null;
}

/**
 * « Vus récemment »: the last {@link RECENTLY_VIEWED_LIMIT} listings opened in this browser, most
 * recent first. On the device only: nothing is sent, except as the ids « Pour vous » asks with,
 * which the server does not keep. « Effacer l'historique » forgets them all.
 */
@Injectable({ providedIn: 'root' })
export class RecentlyViewed {
  private readonly saved = signal<readonly RecentlyViewedEntry[]>(read());

  /** Most recent first. */
  readonly entries = this.saved.asReadonly();
  readonly ids = computed(() => this.saved().map((entry) => entry.id));

  /** A listing page was opened: it goes to the front. */
  record(id: string, listing: PublicListingSummary | null = null, now: Date = new Date()): void {
    if (!id) {
      return;
    }
    const entry: RecentlyViewedEntry = { id, viewedAt: now.toISOString(), listing };
    this.store([entry, ...this.saved().filter((kept) => kept.id !== id)].slice(0, RECENTLY_VIEWED_LIMIT));
  }

  /** « Effacer l'historique ». */
  clear(): void {
    this.store([]);
  }

  private store(next: readonly RecentlyViewedEntry[]): void {
    this.saved.set(next);
    try {
      if (next.length === 0) {
        localStorage.removeItem(RECENTLY_VIEWED_STORAGE_KEY);
      } else {
        localStorage.setItem(RECENTLY_VIEWED_STORAGE_KEY, JSON.stringify(next));
      }
    } catch {
      // Not remembered, still shown for this visit.
    }
  }
}

function read(): readonly RecentlyViewedEntry[] {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(RECENTLY_VIEWED_STORAGE_KEY) ?? '[]');
    if (!Array.isArray(parsed)) {
      return [];
    }
    const seen = new Set<string>();
    const entries: RecentlyViewedEntry[] = [];
    for (const item of parsed) {
      if (typeof item !== 'object' || item === null) {
        continue;
      }
      const { id, viewedAt, listing } = item as Record<string, unknown>;
      if (typeof id !== 'string' || !id || typeof viewedAt !== 'string' || seen.has(id)) {
        continue;
      }
      seen.add(id);
      entries.push({
        id,
        viewedAt,
        listing: typeof listing === 'object' && listing !== null && !Array.isArray(listing) ? (listing as PublicListingSummary) : null,
      });
    }
    return entries.slice(0, RECENTLY_VIEWED_LIMIT);
  } catch {
    return [];
  }
}
