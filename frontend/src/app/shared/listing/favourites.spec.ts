import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { FAVOURITES_LIMIT, Favourites, UNKNOWN_ACCOUNT } from './favourites';

const KEY = 'autox.favourites';

/** The hearts, remembered in this browser and nowhere else. */
describe('Favourites', () => {
  beforeEach(() => localStorage.clear());
  afterEach(() => {
    vi.restoreAllMocks();
    localStorage.clear();
  });

  function create(): Favourites {
    TestBed.resetTestingModule();
    return TestBed.inject(Favourites);
  }

  it('starts empty', () => {
    expect(create().ids()).toEqual([]);
  });

  it('marks and unmarks a listing', () => {
    const favourites = create();

    favourites.toggle('a');
    expect(favourites.has('a')).toBe(true);

    favourites.toggle('a');
    expect(favourites.has('a')).toBe(false);
    expect(favourites.ids()).toEqual([]);
  });

  it('keeps the most recently marked first', () => {
    const favourites = create();
    favourites.toggle('a');
    favourites.toggle('b');

    expect(favourites.ids()).toEqual(['b', 'a']);
  });

  it('remembers them for the next visit, with the listing as it was and when', () => {
    const listing = { id: 'a', title: 'Peugeot 208', priceAmount: 1_250_000, currencyCode: 'EUR' };
    create().toggle('a', listing, new Date('2026-12-09T10:00:00Z'));

    expect(JSON.parse(localStorage.getItem(KEY)!)).toEqual([
      { id: 'a', savedAt: '2026-12-09T10:00:00.000Z', listing, owner: null },
    ]);
    const again = create();
    expect(again.has('a')).toBe(true);
    expect(again.entries()[0].listing?.priceAmount).toBe(1_250_000);
  });

  it('still reads the ids an earlier version stored, with nothing kept of the listing, and no known owner', () => {
    localStorage.setItem(KEY, '["a", "b"]');

    expect(create().entries()).toEqual([
      { id: 'a', savedAt: null, listing: null, owner: UNKNOWN_ACCOUNT },
      { id: 'b', savedAt: null, listing: null, owner: UNKNOWN_ACCOUNT },
    ]);
  });

  it('marks a heart with the account signed in, and clear forgets them all', () => {
    const favourites = create();
    favourites.account = 'u1';
    favourites.toggle('a');
    favourites.account = null;
    favourites.toggle('b');
    expect(favourites.entries().map((entry) => entry.owner)).toEqual([null, 'u1']);
    expect(
      create()
        .entries()
        .map((entry) => entry.owner),
    ).toEqual([null, 'u1']);

    favourites.clear();
    expect(favourites.ids()).toEqual([]);
    expect(create().ids()).toEqual([]);
  });

  it('forgets one with remove', () => {
    const favourites = create();
    favourites.toggle('a');
    favourites.toggle('b');

    favourites.remove('a');

    expect(favourites.ids()).toEqual(['b']);
    expect(create().ids()).toEqual(['b']);
  });

  it('ignores a stored entry that is not a list of ids or entries', () => {
    // Written by hand, or by a future version: read defensively, never trusted.
    localStorage.setItem(KEY, '{"a":1}');
    expect(create().ids()).toEqual([]);

    localStorage.setItem(KEY, '["a", 3, null, "b", {"id": 4}, {"id": "c", "listing": "x"}, "a"]');
    const favourites = create();
    expect(favourites.ids()).toEqual(['a', 'b', 'c']);
    expect(favourites.entries()[2].listing).toBeNull();

    localStorage.setItem(KEY, 'not json');
    expect(create().ids()).toEqual([]);
  });

  it('keeps no more than the limit', () => {
    const favourites = create();
    for (let i = 0; i <= FAVOURITES_LIMIT; i++) {
      favourites.toggle(`l-${i}`);
    }

    expect(favourites.ids()).toHaveLength(FAVOURITES_LIMIT);
    // The oldest is the one that goes.
    expect(favourites.has('l-0')).toBe(false);
    expect(favourites.has(`l-${FAVOURITES_LIMIT}`)).toBe(true);
  });

  it('still works for the visit when storage refuses', () => {
    // A private window, blocked site data: the heart still fills, it is only not remembered.
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new DOMException('denied', 'SecurityError');
    });
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new DOMException('denied', 'SecurityError');
    });
    const favourites = create();

    expect(() => favourites.toggle('a')).not.toThrow();
    expect(favourites.has('a')).toBe(true);
  });
});
