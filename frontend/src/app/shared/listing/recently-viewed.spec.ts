import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { PublicListingSummary } from '../../core/api';
import { RECENTLY_VIEWED_LIMIT, RECENTLY_VIEWED_STORAGE_KEY, RecentlyViewed } from './recently-viewed';

const card = (id: string): PublicListingSummary => ({ id, title: `Annonce ${id}`, priceAmount: 1_000_000, currencyCode: 'EUR' });

describe('RecentlyViewed', () => {
  const fresh = () => {
    TestBed.resetTestingModule();
    return TestBed.inject(RecentlyViewed);
  };

  beforeEach(() => localStorage.clear());
  afterEach(() => localStorage.clear());

  it('keeps the most recent first, once each, and remembers them across visits', () => {
    const viewed = fresh();
    viewed.record('a', card('a'));
    viewed.record('b', card('b'));
    viewed.record('a', card('a'));

    expect(viewed.ids()).toEqual(['a', 'b']);
    expect(fresh().ids()).toEqual(['a', 'b']);
    expect(fresh().entries()[0].listing?.title).toBe('Annonce a');
  });

  it(`keeps the last ${RECENTLY_VIEWED_LIMIT} only`, () => {
    const viewed = fresh();
    for (let i = 0; i < RECENTLY_VIEWED_LIMIT + 5; i++) {
      viewed.record(`l${i}`, card(`l${i}`));
    }

    expect(viewed.ids()).toHaveLength(RECENTLY_VIEWED_LIMIT);
    expect(viewed.ids()[0]).toBe(`l${RECENTLY_VIEWED_LIMIT + 4}`);
    expect(viewed.ids()).not.toContain('l0');
  });

  it('« Effacer l’historique » forgets them all, here and in the browser', () => {
    const viewed = fresh();
    viewed.record('a', card('a'));
    viewed.clear();

    expect(viewed.ids()).toEqual([]);
    expect(localStorage.getItem(RECENTLY_VIEWED_STORAGE_KEY)).toBeNull();
  });

  it('ignores what it cannot read', () => {
    localStorage.setItem(
      RECENTLY_VIEWED_STORAGE_KEY,
      JSON.stringify([{ id: 'a', viewedAt: '2026-12-01T10:00:00Z' }, { id: 7 }, 'x', { id: 'a', viewedAt: 'later' }]),
    );
    expect(fresh().ids()).toEqual(['a']);

    localStorage.setItem(RECENTLY_VIEWED_STORAGE_KEY, '{not json');
    expect(fresh().ids()).toEqual([]);
  });
});
