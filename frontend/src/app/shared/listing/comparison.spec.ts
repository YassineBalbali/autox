import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { COMPARISON_LIMIT, COMPARISON_STORAGE_KEY, Comparison } from './comparison';

/** The listings put side by side, in this browser, four at most. */
describe('Comparison', () => {
  beforeEach(() => localStorage.clear());
  afterEach(() => {
    vi.restoreAllMocks();
    localStorage.clear();
  });

  function create(): Comparison {
    TestBed.resetTestingModule();
    return TestBed.inject(Comparison);
  }

  it('adds and removes a listing, in the order they were added', () => {
    const comparison = create();
    comparison.toggle('a');
    comparison.toggle('b');
    expect(comparison.entries().map((entry) => entry.id)).toEqual(['a', 'b']);

    comparison.toggle('a');
    expect(comparison.has('a')).toBe(false);
    expect(comparison.count()).toBe(1);
  });

  it('refuses a fifth, changing nothing', () => {
    const comparison = create();
    for (let i = 0; i < COMPARISON_LIMIT; i++) {
      expect(comparison.toggle(`l-${i}`)).toBe(true);
    }

    expect(comparison.full()).toBe(true);
    expect(comparison.toggle('one-more')).toBe(false);
    expect(comparison.has('one-more')).toBe(false);
    expect(comparison.count()).toBe(COMPARISON_LIMIT);
  });

  it('remembers them, with the listing as it was, for the next visit', () => {
    create().toggle('a', { id: 'a', title: 'Clio' });

    expect(JSON.parse(localStorage.getItem(COMPARISON_STORAGE_KEY)!)).toEqual([
      { id: 'a', listing: { id: 'a', title: 'Clio' } },
    ]);
    expect(create().entries()[0].listing?.title).toBe('Clio');
  });

  it('empties with clear', () => {
    const comparison = create();
    comparison.toggle('a');
    comparison.clear();

    expect(comparison.count()).toBe(0);
    expect(create().count()).toBe(0);
  });

  it('reads what is stored defensively, and keeps no more than the limit', () => {
    localStorage.setItem(
      COMPARISON_STORAGE_KEY,
      '[{"id":"a"}, "b", null, {"id":"a"}, {"id":"c","listing":[1]}, {"id":"d"}, {"id":"e"}, {"id":"f"}]',
    );
    const comparison = create();

    expect(comparison.entries().map((entry) => entry.id)).toEqual(['a', 'c', 'd', 'e']);
    expect(comparison.entries()[1].listing).toBeNull();

    localStorage.setItem(COMPARISON_STORAGE_KEY, 'not json');
    expect(create().count()).toBe(0);
  });

  it('still works for the visit when storage refuses', () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new DOMException('denied', 'SecurityError');
    });
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new DOMException('denied', 'SecurityError');
    });
    const comparison = create();

    expect(() => comparison.toggle('a')).not.toThrow();
    expect(comparison.has('a')).toBe(true);
  });
});
