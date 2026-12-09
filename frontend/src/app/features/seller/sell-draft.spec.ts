import { beforeEach, describe, expect, it } from 'vitest';

import { SELL_DRAFT_STORAGE_KEY, clearSellDraft, hasContent, readSellDraft, writeSellDraft } from './sell-draft';

describe('the « Vendre » draft kept in the browser', () => {
  beforeEach(() => localStorage.clear());

  it('is read back by the account that wrote it, and by no other', () => {
    writeSellDraft({ owner: 'u1', savedAt: '2026-12-09T10:00:00Z', vehicle: { year: '2021' }, offer: { city: 'Lyon' } });

    expect(readSellDraft('u1')).toEqual({
      owner: 'u1',
      savedAt: '2026-12-09T10:00:00Z',
      vehicle: { year: '2021' },
      offer: { city: 'Lyon' },
    });
    expect(readSellDraft('u2')).toBeNull();
    expect(readSellDraft(null)).toBeNull();
  });

  it('keeps only the forms’ fields, of the forms’ types', () => {
    localStorage.setItem(
      SELL_DRAFT_STORAGE_KEY,
      JSON.stringify({
        owner: null,
        vehicle: { year: 2021, mileage: '42500', damaged: 'yes', damageTypes: ['BODYWORK', 3], unknown: 'x' },
        offer: { negotiable: true, price: { amount: 1 } },
      }),
    );

    expect(readSellDraft(null)).toMatchObject({ vehicle: { mileage: '42500' }, offer: { negotiable: true } });
    expect(readSellDraft(null)?.vehicle).not.toHaveProperty('year');
    expect(readSellDraft(null)?.vehicle).not.toHaveProperty('damageTypes');
    expect(readSellDraft(null)?.vehicle).not.toHaveProperty('unknown');
  });

  it('reads nothing from what is not a draft', () => {
    for (const raw of ['not json', '[]', '"text"', 'null']) {
      localStorage.setItem(SELL_DRAFT_STORAGE_KEY, raw);
      expect(readSellDraft(null)).toBeNull();
    }
  });

  it('is cleared', () => {
    writeSellDraft({ owner: null, savedAt: '', vehicle: { year: '2021' }, offer: {} });
    clearSellDraft();

    expect(localStorage.getItem(SELL_DRAFT_STORAGE_KEY)).toBeNull();
  });

  it('counts what was typed, not the defaults', () => {
    expect(hasContent({ make: '', damaged: false, damageTypes: [] }, { offerType: 'SALE' as never, negotiable: false })).toBe(false);
    expect(hasContent({ year: '2021' }, {})).toBe(true);
    expect(hasContent({}, { negotiable: true })).toBe(true);
  });
});
