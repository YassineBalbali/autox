import { Injectable, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, map, of, shareReplay } from 'rxjs';

import {
  BodyType,
  FuelType,
  MarketModelTrend,
  MarketShare,
  MarketTrendsService,
} from '../../core/api';
import { fill } from '../../shared/forms/validation';
import { formatIntegerFr } from '../../shared/format/number';
import { BODY_LABELS, FUEL_LABELS } from '../../shared/listing/labels.fr';
import { formatPrice } from '../../shared/listing/price';
import { HistogramBin } from '../../shared/charts/histogram-chart';
import { YearChartPoint } from '../../shared/charts/year-chart';
import LABELS from '../../../../labels.fr.json';

/**
 * Tendances du marché's French, from frontend/labels.fr.json, which the Android app generates
 * from too.
 */
export const MARKET_WORDS = LABELS.market;

/** The page's address. */
export const MARKET_PATH = '/tendances';

/**
 * Whether this server has Tendances du marché: off until it says otherwise, and off when it cannot
 * be asked, as the smart search's capability is read. Asked once per page load.
 */
@Injectable({ providedIn: 'root' })
export class MarketAvailability {
  private readonly api = inject(MarketTrendsService);

  readonly available = toSignal(
    this.api.marketCapabilities().pipe(
      map((capabilities) => capabilities.available === true),
      catchError(() => of(false)),
      shareReplay({ bufferSize: 1, refCount: false }),
    ),
    { initialValue: false },
  );
}

/** « 5 décembre 2026 », in Paris. */
export function frenchDate(iso: string | undefined): string {
  const date = iso ? new Date(iso) : new Date();
  return new Intl.DateTimeFormat('fr-FR', {
    day: 'numeric',
    month: 'long',
    year: 'numeric',
    timeZone: 'Europe/Paris',
  }).format(date);
}

/** A fuel or body type share's label; `OTHER` is « Autres ». */
export function shareLabel(share: MarketShare, kind: 'fuel' | 'body'): string {
  if (share.code === 'OTHER') {
    return MARKET_WORDS.other;
  }
  const labels: Record<string, string> = kind === 'fuel' ? FUEL_LABELS : BODY_LABELS;
  return labels[share.code as FuelType | BodyType] ?? share.code;
}

/** The source line under a model's charts, saying how many are demo listings when any are. */
export function modelSource(trend: MarketModelTrend): string {
  const values = {
    count: formatIntegerFr(trend.listingCount),
    date: frenchDate(trend.generatedAt),
    demo: formatIntegerFr(trend.demoCount),
  };
  return fill(trend.demoCount > 0 ? MARKET_WORDS.sourceDemo : MARKET_WORDS.source, values);
}

/** The year points in euros, for the chart. */
export function yearPoints(trend: MarketModelTrend): YearChartPoint[] {
  return trend.years.map((point) => ({
    year: point.year,
    median: point.medianAmount / 100,
    low: point.lowAmount / 100,
    high: point.highAmount / 100,
  }));
}

/** The bins in euros, for the chart. */
export function histogramBins(trend: MarketModelTrend): HistogramBin[] {
  return (trend.histogram ?? []).map((bin) => ({
    from:
      bin.fromAmount === undefined || bin.fromAmount === null ? undefined : bin.fromAmount / 100,
    to: bin.toAmount === undefined || bin.toAmount === null ? undefined : bin.toAmount / 100,
    count: bin.count,
  }));
}

/** A bin in words: « Moins de 9 000 € », « 9 000 € à 10 500 € », « 19 500 € et plus ». */
export function binLabel(bin: HistogramBin): string {
  const euros = (amount: number) => formatPrice(amount * 100, 'EUR');
  if (bin.from === undefined && bin.to === undefined) {
    return MARKET_WORDS.colPrices;
  }
  if (bin.from === undefined) {
    return fill(MARKET_WORDS.binUnder, { amount: euros(bin.to!) });
  }
  if (bin.to === undefined) {
    return fill(MARKET_WORDS.binOver, { amount: euros(bin.from) });
  }
  return fill(MARKET_WORDS.binBetween, { from: euros(bin.from), to: euros(bin.to) });
}

/** The page's query: which model, which fuel, and the price of the listing it was opened from. */
export function marketParams(modelId: string, price?: number | null): Record<string, string> {
  return price ? { modele: modelId, prix: String(Math.round(price)) } : { modele: modelId };
}

/** « 1 annonce », « 71 annonces ». */
export function listingsCount(count: number): string {
  return fill(count >= 2 ? MARKET_WORDS.listingsMany : MARKET_WORDS.listingsOne, {
    count: formatIntegerFr(count),
  });
}
