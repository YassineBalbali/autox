import { describe, expect, it } from 'vitest';

import { CritAir, FuelType, Gearbox, PriceLevel, PublicListingDetail } from '../../core/api';
import { ComparedColumn, comparisonRows, monthlyEstimate } from './comparison-rows';

function listing(overrides: Partial<PublicListingDetail> = {}): PublicListingDetail {
  return {
    id: 'a',
    priceAmount: 1_500_000,
    currencyCode: 'EUR',
    mileageKm: 60_000,
    vehicle: { firstRegistrationYear: 2020, fuelType: FuelType.PETROL, gearbox: Gearbox.MANUAL, powerHp: 100 },
    location: { city: 'Lyon', postalCode: '69003' },
    seller: { role: 'PARTICULIER' },
    critAir: CritAir.ONE,
    priceIndicator: { level: PriceLevel.MARKET },
    ...overrides,
  };
}

const live = (id: string, detail: PublicListingDetail): ComparedColumn => ({ id, detail, minorUnit: 2 });

function row(rows: ReturnType<typeof comparisonRows>, key: string) {
  return rows.find((candidate) => candidate.key === key)!;
}

/** The comparison's rows: what each listing says, the best of each row, and where they differ. */
describe('comparisonRows', () => {
  const rows = comparisonRows([
    live('a', listing()),
    live(
      'b',
      listing({
        id: 'b',
        priceAmount: 1_200_000,
        mileageKm: 90_000,
        vehicle: { firstRegistrationYear: 2018, fuelType: FuelType.PETROL, gearbox: Gearbox.AUTOMATIC, powerHp: 130 },
        critAir: CritAir.TWO,
        priceIndicator: { level: PriceLevel.GOOD_DEAL },
      }),
    ),
  ]);

  it('marks the lowest price and mileage, the latest year, the most power, the best Crit’Air and verdict', () => {
    const best = (key: string) => row(rows, key).cells.map((cell) => cell.best);

    expect(best('price')).toEqual([false, true]);
    expect(best('mileage')).toEqual([true, false]);
    expect(best('year')).toEqual([true, false]);
    expect(best('power')).toEqual([false, true]);
    expect(best('critAir')).toEqual([true, false]);
    expect(best('indicator')).toEqual([false, true]);
    expect(best('monthly')).toEqual([false, true]);
  });

  it('says each value in French', () => {
    const texts = (key: string) => row(rows, key).cells.map((cell) => cell.text.replace(/\s/g, ' '));

    expect(texts('price')).toEqual(['15 000 €', '12 000 €']);
    expect(texts('mileage')).toEqual(['60 000 km', '90 000 km']);
    expect(texts('gearbox')).toEqual(['Manuelle', 'Automatique']);
    expect(texts('city')).toEqual(['69003 Lyon', '69003 Lyon']);
    expect(texts('seller')).toEqual(['Particulier', 'Particulier']);
    expect(texts('indicator')).toEqual(['Prix du marché', 'Bonne affaire']);
  });

  it('knows which rows differ, and marks no best where all agree', () => {
    expect(row(rows, 'gearbox').differs).toBe(true);
    expect(row(rows, 'fuel').differs).toBe(false);
    expect(row(rows, 'city').differs).toBe(false);
    expect(row(rows, 'city').cells.some((cell) => cell.best)).toBe(false);
  });

  it('shows an unavailable listing as dashes, never best, and needs two values for a best', () => {
    const withGone = comparisonRows([live('a', listing()), { id: 'gone', detail: null }]);

    expect(row(withGone, 'price').cells.map((cell) => cell.text)).toEqual([expect.stringContaining('15'), '—']);
    expect(row(withGone, 'price').cells.some((cell) => cell.best)).toBe(false);
  });

  it('does not rank a lease against sales, and gives it no loan estimate', () => {
    const lease = listing({ id: 'l', priceAmount: 900_000, leasing: { monthlyPayment: 29_900 } });
    const withLease = comparisonRows([live('a', listing()), live('l', lease), live('c', listing({ id: 'c', priceAmount: 1_600_000 }))]);

    expect(row(withLease, 'price').cells.map((cell) => cell.best)).toEqual([true, false, false]);
    expect(row(withLease, 'price').cells[1].text).toContain('/ mois (location)');
    expect(row(withLease, 'monthly').cells[1].text).toBe('—');
    expect(monthlyEstimate(lease)).toBeNull();
  });

  it('estimates the monthly payment with the listing page’s default financing', () => {
    // 15 000 € over 48 months at 5,9 %: 351,59 € a month.
    expect(monthlyEstimate(listing())).toBe(35_159);
  });
});
