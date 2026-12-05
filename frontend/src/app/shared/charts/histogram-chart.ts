import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { compactEuros } from './chart-scale';
import { hostWidth } from './chart-width';

/** One bar: from (inclusive) to (exclusive), in euros; either end absent when open. */
export interface HistogramBin {
  readonly from?: number;
  readonly to?: number;
  readonly count: number;
}

const HEIGHT = 200;
const PAD = { top: 20, right: 8, bottom: 28, left: 8 } as const;
const GAP = 4;

/**
 * The spread of prices: one bar per bin, its count above it, the inner edges under the axis.
 * `marker`, in euros, draws a line where that price falls (a listing's own price). Decorative for
 * screen readers, which get the page's table instead.
 */
@Component({
  selector: 'app-histogram-chart',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <svg
      [attr.width]="width()"
      [attr.height]="height"
      [attr.viewBox]="'0 0 ' + width() + ' ' + height"
      aria-hidden="true"
      focusable="false"
    >
      <line
        class="chart__axis"
        [attr.x1]="left"
        [attr.x2]="width() - right"
        [attr.y1]="baseline"
        [attr.y2]="baseline"
      />
      @for (bar of bars(); track $index) {
        <rect
          class="chart__bar"
          [class.chart__bar--marked]="bar.marked"
          [attr.x]="bar.x"
          [attr.y]="bar.y"
          [attr.width]="bar.width"
          [attr.height]="bar.height"
          rx="2"
        />
        <text
          class="chart__count"
          [attr.x]="bar.x + bar.width / 2"
          [attr.y]="bar.y - 6"
          text-anchor="middle"
        >
          {{ bar.count }}
        </text>
      }
      @for (edge of edges(); track edge.x) {
        <text class="chart__label" [attr.x]="edge.x" [attr.y]="height - 8" text-anchor="middle">
          {{ edge.label }}
        </text>
      }
      @if (markerX(); as x) {
        <line
          class="chart__marker"
          [attr.x1]="x"
          [attr.x2]="x"
          [attr.y1]="top - 4"
          [attr.y2]="baseline"
        />
      }
    </svg>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
      overflow: hidden;
    }
    svg {
      display: block;
      overflow: visible;
    }
    .chart__axis {
      stroke: var(--c-line-strong);
      stroke-width: 1;
    }
    .chart__bar {
      fill: var(--c-accent-soft);
      stroke: var(--c-accent);
      stroke-width: 1;
    }
    .chart__bar--marked {
      fill: var(--c-accent);
    }
    .chart__count {
      fill: var(--c-ink);
      font-size: 12px;
      font-weight: 600;
    }
    .chart__label {
      fill: var(--c-ink-soft);
      font-size: 12px;
    }
    .chart__marker {
      stroke: var(--c-ink);
      stroke-width: 2;
      stroke-dasharray: 4 3;
    }
  `,
})
export class HistogramChart {
  readonly bins = input.required<readonly HistogramBin[]>();
  readonly marker = input<number | null>(null);

  protected readonly width = hostWidth();
  protected readonly height = HEIGHT;
  protected readonly left = PAD.left;
  protected readonly right = PAD.right;
  protected readonly top = PAD.top;
  protected readonly baseline = HEIGHT - PAD.bottom;

  private readonly slot = computed(
    () => (this.width() - PAD.left - PAD.right) / Math.max(this.bins().length, 1),
  );

  private readonly markedIndex = computed(() => {
    const marker = this.marker();
    return marker === null
      ? -1
      : this.bins().findIndex(
          (bin) =>
            (bin.from === undefined || marker >= bin.from) &&
            (bin.to === undefined || marker < bin.to),
        );
  });

  protected readonly bars = computed(() => {
    const most = Math.max(...this.bins().map((bin) => bin.count), 1);
    const inner = this.baseline - PAD.top;
    return this.bins().map((bin, index) => {
      const height = (bin.count / most) * inner;
      return {
        count: bin.count,
        x: PAD.left + index * this.slot() + GAP / 2,
        width: Math.max(this.slot() - GAP, 1),
        y: this.baseline - height,
        height,
        marked: index === this.markedIndex(),
      };
    });
  });

  /** The inner edges' amounts; every other one when the bars are too narrow for all of them. */
  protected readonly edges = computed(() => {
    const every = this.slot() < 56 ? 2 : 1;
    return this.bins()
      .slice(1)
      .map((bin, i) => ({ index: i + 1, amount: bin.from }))
      .filter((edge) => edge.amount !== undefined && edge.index % every === 0)
      .map((edge) => ({
        x: PAD.left + edge.index * this.slot(),
        label: compactEuros(edge.amount!),
      }));
  });

  /** Where the marker falls: inside its bin by its price, or in the middle of an open bin. */
  protected readonly markerX = computed(() => {
    const index = this.markedIndex();
    const marker = this.marker();
    if (index < 0 || marker === null) {
      return null;
    }
    const bin = this.bins()[index];
    const fraction =
      bin.from !== undefined && bin.to !== undefined
        ? (marker - bin.from) / (bin.to - bin.from)
        : 0.5;
    return PAD.left + (index + fraction) * this.slot();
  });
}
