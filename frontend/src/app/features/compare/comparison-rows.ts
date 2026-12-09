import { PublicListingDetail } from '../../core/api';
import { NBSP, formatIntegerFr } from '../../shared/format/number';
import { CRIT_AIR_LABELS, CRIT_AIR_NUMBER } from '../../shared/listing/crit-air';
import { simulateCredit } from '../../shared/listing/financing';
import {
  BODY_LABELS,
  FUEL_LABELS,
  GEARBOX_LABELS,
  PRICE_LEVEL_LABELS,
  SELLER_ROLE_LABELS,
  labelOf,
} from '../../shared/listing/labels.fr';
import { formatPrice } from '../../shared/listing/price';
import { DURATIONS, EXAMPLE_RATE_PERCENT } from '../listing/financing-simulator';

/**
 * The financing the monthly estimate assumes: the listing page's simulator as it opens — no down
 * payment, 48 months, its example rate. Said under the table, with the legal warning.
 */
export const DEFAULT_FINANCING = {
  months: 48 as (typeof DURATIONS)[number],
  annualRatePercent: EXAMPLE_RATE_PERCENT,
} as const;

/** One column: a listing as it is now, or one that is no longer online. */
export type ComparedColumn =
  | { readonly id: string; readonly detail: PublicListingDetail; readonly minorUnit: number }
  | { readonly id: string; readonly detail: null };

export interface ComparedCell {
  /** What the cell says; « — » when the listing does not say. */
  readonly text: string;
  /** The best of the row, when the row has a best and the values are not all the same. */
  readonly best: boolean;
}

export interface ComparedRow {
  readonly key: string;
  readonly label: string;
  readonly cells: readonly ComparedCell[];
  /** Whether the listings that say something disagree: the rows « Seulement les différences » keeps. */
  readonly differs: boolean;
}

const NONE = '—';

/** Which way a row's best goes, for the rows that have one. */
type Best = 'lowest' | 'highest' | null;

interface RowSpec {
  readonly key: string;
  readonly label: string;
  readonly best: Best;
  /** The number the best is taken from, or null for none. */
  readonly score?: (listing: PublicListingDetail) => number | null;
  readonly text: (listing: PublicListingDetail, minorUnit: number) => string | null;
}

/** The price indicator's levels, best first. */
const LEVEL_RANK: Record<string, number> = { GOOD_DEAL: 0, MARKET: 1, ABOVE_MARKET: 2 };

/** The monthly payment of {@link DEFAULT_FINANCING} on a sale's price; null for a lease. */
export function monthlyEstimate(listing: PublicListingDetail): number | null {
  if (listing.leasing || listing.priceAmount === undefined) {
    return null;
  }
  return (
    simulateCredit({
      principal: listing.priceAmount,
      annualRatePercent: DEFAULT_FINANCING.annualRatePercent,
      months: DEFAULT_FINANCING.months,
    })?.monthly ?? null
  );
}

const ROWS: readonly RowSpec[] = [
  {
    key: 'price',
    label: 'Prix',
    best: 'lowest',
    // A lease's cash price is not what its customer pays: not ranked against sales.
    score: (listing) => (listing.leasing ? null : (listing.priceAmount ?? null)),
    text: (listing, minorUnit) => {
      const currency = listing.currencyCode ?? 'EUR';
      if (listing.leasing?.monthlyPayment !== undefined) {
        return `${formatPrice(listing.leasing.monthlyPayment, currency, minorUnit)} / mois (location)`;
      }
      return listing.priceAmount === undefined ? null : formatPrice(listing.priceAmount, currency, minorUnit);
    },
  },
  {
    key: 'indicator',
    label: 'Indicateur de prix',
    best: 'lowest',
    score: (listing) => LEVEL_RANK[listing.priceIndicator?.level ?? ''] ?? null,
    text: (listing) => (listing.priceIndicator?.level ? labelOf(PRICE_LEVEL_LABELS, listing.priceIndicator.level) : null),
  },
  {
    key: 'year',
    label: 'Année',
    best: 'highest',
    score: (listing) => listing.vehicle?.firstRegistrationYear ?? null,
    text: (listing) => (listing.vehicle?.firstRegistrationYear ? String(listing.vehicle.firstRegistrationYear) : null),
  },
  {
    key: 'mileage',
    label: 'Kilométrage',
    best: 'lowest',
    score: (listing) => listing.mileageKm ?? null,
    text: (listing) => (listing.mileageKm === undefined ? null : `${formatIntegerFr(listing.mileageKm)}${NBSP}km`),
  },
  {
    key: 'fuel',
    label: 'Énergie',
    best: null,
    text: (listing) => (listing.vehicle?.fuelType ? labelOf(FUEL_LABELS, listing.vehicle.fuelType) : null),
  },
  {
    key: 'gearbox',
    label: 'Boîte',
    best: null,
    text: (listing) => (listing.vehicle?.gearbox ? labelOf(GEARBOX_LABELS, listing.vehicle.gearbox) : null),
  },
  {
    key: 'power',
    label: 'Puissance',
    best: 'highest',
    score: (listing) => listing.vehicle?.powerHp ?? null,
    text: (listing) => (listing.vehicle?.powerHp ? `${formatIntegerFr(listing.vehicle.powerHp)}${NBSP}ch` : null),
  },
  {
    key: 'critAir',
    label: 'Crit’Air (estimé)',
    best: 'lowest',
    score: (listing) => (listing.critAir ? CRIT_AIR_NUMBER[listing.critAir] : null),
    text: (listing) => (listing.critAir ? CRIT_AIR_LABELS[listing.critAir] : null),
  },
  {
    key: 'body',
    label: 'Carrosserie',
    best: null,
    text: (listing) => (listing.vehicle?.bodyType ? labelOf(BODY_LABELS, listing.vehicle.bodyType) : null),
  },
  {
    key: 'city',
    label: 'Ville',
    best: null,
    text: (listing) =>
      listing.location?.city ? [listing.location.postalCode, listing.location.city].filter(Boolean).join(' ') : null,
  },
  {
    key: 'seller',
    label: 'Vendeur',
    best: null,
    text: (listing) => (listing.seller?.role ? labelOf(SELLER_ROLE_LABELS, listing.seller.role) : null),
  },
  {
    key: 'monthly',
    label: 'Mensualité estimée',
    best: 'lowest',
    score: (listing) => monthlyEstimate(listing),
    text: (listing, minorUnit) => {
      const monthly = monthlyEstimate(listing);
      return monthly === null ? null : `${formatPrice(monthly, listing.currencyCode ?? 'EUR', minorUnit)} / mois`;
    },
  },
];

/**
 * The comparison's rows, one per thing compared, a cell per column, in the columns' order.
 *
 * <p>A row's best is marked only where it means something: two listings at least that say, and
 * not all saying the same. A listing no longer online has « — » everywhere and is never best.
 */
export function comparisonRows(columns: readonly ComparedColumn[]): ComparedRow[] {
  return ROWS.map((row) => {
    const texts = columns.map((column) => (column.detail ? row.text(column.detail, column.minorUnit) : null));
    const scores = columns.map((column) => (column.detail && row.score ? row.score(column.detail) : null));
    const known = scores.filter((score): score is number => score !== null);
    let winner: number | null = null;
    if (row.best && known.length >= 2 && new Set(known).size > 1) {
      winner = row.best === 'lowest' ? Math.min(...known) : Math.max(...known);
    }
    const said = texts.filter((text): text is string => text !== null);
    return {
      key: row.key,
      label: row.label,
      cells: texts.map((text, index) => ({ text: text ?? NONE, best: winner !== null && scores[index] === winner })),
      differs: new Set(said).size > 1,
    };
  });
}
