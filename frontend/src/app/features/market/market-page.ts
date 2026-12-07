import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';

import { FuelType, MarketModel, MarketTrendsService } from '../../core/api';
import { HistogramChart } from '../../shared/charts/histogram-chart';
import { ShareBars } from '../../shared/charts/share-bars';
import { YearChart } from '../../shared/charts/year-chart';
import { fill } from '../../shared/forms/validation';
import { formatIntegerFr } from '../../shared/format/number';
import { FUEL_LABELS } from '../../shared/listing/labels.fr';
import { formatPrice } from '../../shared/listing/price';
import {
  MARKET_WORDS,
  binLabel,
  frenchDate,
  histogramBins,
  listingsCount,
  modelSource,
  shareLabel,
  yearPoints,
} from './market';

/**
 * Tendances du marché (docs/features-plan.md, section 3): one model's asking prices by year and
 * their spread, and what is on sale by fuel and body type. Every figure says how many listings it
 * rests on; under the minimum sizes there is a sentence instead of a chart, and a banner whenever
 * demo listings are counted.
 *
 * <p>The state is the query string, so a view can be shared: `modele` (a model's id), `energie`
 * (a fuel) and `prix` (in euros: the listing the page was opened from, marked on the spread).
 */
@Component({
  selector: 'app-market-page',
  imports: [YearChart, HistogramChart, ShareBars],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './market-page.html',
  styleUrl: './market-page.scss',
})
export class MarketPage {
  private readonly api = inject(MarketTrendsService);
  private readonly router = inject(Router);

  readonly modele = input<string | undefined>();
  readonly energie = input<string | undefined>();
  readonly prix = input<string | undefined>();

  protected readonly words = MARKET_WORDS;
  protected readonly listingsCount = listingsCount;

  protected readonly capabilities = rxResource({ stream: () => this.api.marketCapabilities() });
  protected readonly available = computed(() => this.capabilities.value()?.available === true);
  protected readonly unavailable = computed(
    () => this.capabilities.value()?.available === false || this.capabilities.status() === 'error',
  );

  protected readonly overview = rxResource({
    params: () => (this.available() ? {} : undefined),
    stream: () => this.api.marketOverview(),
  });

  protected readonly models = rxResource({
    params: () => (this.available() ? {} : undefined),
    stream: () => this.api.marketModels(),
  });

  private readonly fuel = computed(() => {
    const fuel = this.energie();
    return fuel && fuel in FUEL_LABELS ? (fuel as FuelType) : undefined;
  });

  protected readonly trend = rxResource({
    params: () => {
      const modelId = this.modele();
      return this.available() && modelId ? { modelId, fuel: this.fuel() } : undefined;
    },
    stream: ({ params }) => this.api.marketModel(params),
  });

  /** The picker's choices, by make. */
  protected readonly makes = computed(() => {
    const groups = new Map<string, MarketModel[]>();
    for (const model of this.models.value() ?? []) {
      groups.set(model.make, [...(groups.get(model.make) ?? []), model]);
    }
    return [...groups.entries()].map(([make, models]) => ({ make, models }));
  });

  protected readonly demoCount = computed(() =>
    Math.max(this.overview.value()?.demoCount ?? 0, this.trend.value()?.demoCount ?? 0),
  );

  protected readonly fuels = computed(() =>
    (this.overview.value()?.fuels ?? []).map((share) => ({
      label: shareLabel(share, 'fuel'),
      count: share.count,
    })),
  );
  protected readonly bodies = computed(() =>
    (this.overview.value()?.bodyTypes ?? []).map((share) => ({
      label: shareLabel(share, 'body'),
      count: share.count,
    })),
  );

  protected readonly overviewNote = computed(() => {
    const overview = this.overview.value();
    if (!overview) {
      return null;
    }
    const values = {
      count: formatIntegerFr(overview.listingCount),
      date: frenchDate(overview.generatedAt),
      demo: formatIntegerFr(overview.demoCount),
      minimum: formatIntegerFr(overview.minimums.shares),
    };
    return {
      source: fill(
        overview.demoCount > 0 ? MARKET_WORDS.sourceOverviewDemo : MARKET_WORDS.sourceOverview,
        values,
      ),
      sharesHidden: overview.sharesShown ? null : fill(MARKET_WORDS.sharesHidden, values),
    };
  });

  protected readonly noModels = computed(() => {
    const models = this.models.value();
    if (!models || models.length > 0) {
      return null;
    }
    const minimums = this.overview.value()?.minimums;
    return fill(MARKET_WORDS.noModels, {
      model: String(minimums?.model ?? 10),
      point: String(minimums?.point ?? 5),
    });
  });

  /** The model's fuels to choose from, when it has more than one. */
  protected readonly fuelChoices = computed(() => {
    const fuels = this.trend.value()?.fuels ?? [];
    return fuels.length > 1
      ? fuels
          .filter((share) => share.code !== 'OTHER')
          .map((share) => ({ code: share.code, label: shareLabel(share, 'fuel') }))
      : [];
  });

  protected readonly chosenFuel = computed(() => this.fuel() ?? '');

  protected readonly view = computed(() => {
    const trend = this.trend.value();
    if (!trend) {
      return null;
    }
    const minimums = trend.minimums;
    const marker = Number(this.prix());
    return {
      trend,
      name: `${trend.make} ${trend.model}`,
      points: yearPoints(trend),
      rows: trend.years.map((point) => ({
        year: point.year,
        count: formatIntegerFr(point.count),
        median: formatPrice(point.medianAmount, trend.currencyCode),
        low: formatPrice(point.lowAmount, trend.currencyCode),
        high: formatPrice(point.highAmount, trend.currencyCode),
      })),
      bins: histogramBins(trend),
      binRows: histogramBins(trend).map((bin) => ({
        label: binLabel(bin),
        count: formatIntegerFr(bin.count),
      })),
      marker: Number.isFinite(marker) && marker > 0 ? marker : null,
      markerText:
        Number.isFinite(marker) && marker > 0
          ? fill(MARKET_WORDS.histogramYours, {
              amount: formatPrice(marker * 100, trend.currencyCode),
            })
          : null,
      source: modelSource(trend),
      gap: fill(MARKET_WORDS.yearsGap, { point: String(minimums.point) }),
      notEnough: fill(MARKET_WORDS.notEnoughModel, {
        count: formatIntegerFr(trend.listingCount),
        minimum: String(minimums.model),
        point: String(minimums.point),
      }),
      tooFew: fill(MARKET_WORDS.histogramTooFew, {
        count: formatIntegerFr(trend.listingCount),
        minimum: String(minimums.histogram),
      }),
    };
  });

  protected readonly showYears = signal(false);
  protected readonly showBins = signal(false);

  protected chooseModel(modelId: string): void {
    this.showYears.set(false);
    this.showBins.set(false);
    void this.router.navigate([], {
      queryParams: { modele: modelId || null, energie: null, prix: null },
    });
  }

  protected chooseFuel(fuel: string): void {
    void this.router.navigate([], {
      queryParams: { energie: fuel || null },
      queryParamsHandling: 'merge',
    });
  }
}
