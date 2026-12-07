import { describe, expect, it } from 'vitest';

import { relativeDateFr } from './date';

describe('relativeDateFr', () => {
  const now = new Date(2026, 11, 7, 10, 0);
  const at = (y: number, m: number, d: number, h = 12) => new Date(y, m, d, h).toISOString();

  it('counts calendar days in the viewer’s zone', () => {
    expect(relativeDateFr(at(2026, 11, 7, 8), now)).toBe('aujourd’hui');
    expect(relativeDateFr(at(2026, 11, 6, 23), now)).toBe('hier');
    expect(relativeDateFr(at(2026, 11, 4), now)).toBe('il y a 3 jours');
  });

  it('turns to weeks, then to the date', () => {
    expect(relativeDateFr(at(2026, 10, 30), now)).toBe('il y a 1 semaine');
    expect(relativeDateFr(at(2026, 10, 16), now)).toBe('il y a 3 semaines');
    expect(relativeDateFr(at(2026, 8, 3), now)?.replace(/\s/g, ' ')).toBe('le 3 septembre 2026');
  });

  it('says nothing of a missing, broken or future date', () => {
    expect(relativeDateFr(undefined, now)).toBeNull();
    expect(relativeDateFr('not a date', now)).toBeNull();
    expect(relativeDateFr(at(2026, 11, 9), now)).toBeNull();
  });
});
