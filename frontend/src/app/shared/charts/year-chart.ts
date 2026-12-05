import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { compactEuros, euroTicks } from './chart-scale';
import { hostWidth } from './chart-width';

/** One year: amounts in euros. */
export interface YearChartPoint {
  readonly year: number;
  readonly median: number;
  readonly low: number;
  readonly high: number;
}

const HEIGHT = 240;
const PAD = { top: 12, right: 16, bottom: 28, left: 56 } as const;

/**
 * The median by year as points joined by a line, over a band from the lower to the upper
 * quartile. A missing year breaks the line and the band: nothing is drawn where there is no
 * figure. Decorative for screen readers, which get the page's table instead.
 */
@Component({
  selector: 'app-year-chart',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <svg
      [attr.width]="width()"
      [attr.height]="height"
      [attr.viewBox]="'0 0 ' + width() + ' ' + height"
      aria-hidden="true"
      focusable="false"
    >
      @for (tick of yTicks(); track tick.value) {
        <line
          class="chart__grid"
          [attr.x1]="left"
          [attr.x2]="width() - right"
          [attr.y1]="tick.y"
          [attr.y2]="tick.y"
        />
        <text
          class="chart__label"
          [attr.x]="left - 8"
          [attr.y]="tick.y"
          text-anchor="end"
          dominant-baseline="middle"
        >
          {{ tick.label }}
        </text>
      }
      @for (run of runs(); track run.key) {
        <path class="chart__band" [attr.d]="run.band" />
        <path class="chart__line" [attr.d]="run.line" />
      }
      @for (point of placed(); track point.year) {
        <circle class="chart__point" [attr.cx]="point.x" [attr.cy]="point.y" r="4" />
        <text class="chart__label" [attr.x]="point.x" [attr.y]="height - 8" text-anchor="middle">
          {{ point.year }}
        </text>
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
    .chart__grid {
      stroke: var(--c-line);
      stroke-width: 1;
    }
    .chart__label {
      fill: var(--c-ink-soft);
      font-size: 12px;
    }
    .chart__band {
      fill: var(--c-accent-soft);
      stroke: none;
    }
    .chart__line {
      fill: none;
      stroke: var(--c-accent);
      stroke-width: 2;
    }
    .chart__point {
      fill: var(--c-surface);
      stroke: var(--c-accent);
      stroke-width: 2;
    }
  `,
})
export class YearChart {
  readonly points = input.required<readonly YearChartPoint[]>();

  protected readonly width = hostWidth();
  protected readonly height = HEIGHT;
  protected readonly left = PAD.left;
  protected readonly right = PAD.right;

  private readonly sorted = computed(() => [...this.points()].sort((a, b) => a.year - b.year));

  private readonly ticks = computed(() => {
    const points = this.sorted();
    return euroTicks(Math.min(...points.map((p) => p.low)), Math.max(...points.map((p) => p.high)));
  });

  private readonly scale = computed(() => {
    const points = this.sorted();
    const ticks = this.ticks();
    const first = points[0]?.year ?? 0;
    const last = points[points.length - 1]?.year ?? first;
    const innerWidth = Math.max(this.width() - PAD.left - PAD.right, 1);
    const innerHeight = HEIGHT - PAD.top - PAD.bottom;
    const bottom = ticks[0];
    const top = ticks[ticks.length - 1];
    // One year alone sits in the middle.
    const x = (year: number) =>
      last === first
        ? PAD.left + innerWidth / 2
        : PAD.left + ((year - first) / (last - first)) * innerWidth;
    const y = (euros: number) =>
      PAD.top + (1 - (euros - bottom) / (top - bottom || 1)) * innerHeight;
    return { x, y };
  });

  protected readonly yTicks = computed(() =>
    this.ticks().map((value) => ({ value, y: this.scale().y(value), label: compactEuros(value) })),
  );

  protected readonly placed = computed(() =>
    this.sorted().map((point) => ({
      year: point.year,
      x: this.scale().x(point.year),
      y: this.scale().y(point.median),
    })),
  );

  /** Consecutive years, each run with its band and line. */
  protected readonly runs = computed(() => {
    const { x, y } = this.scale();
    const runs: YearChartPoint[][] = [];
    for (const point of this.sorted()) {
      const current = runs[runs.length - 1];
      if (current && point.year === current[current.length - 1].year + 1) {
        current.push(point);
      } else {
        runs.push([point]);
      }
    }
    return runs.map((run) => {
      // A lone year: a narrow band so its spread still shows.
      const half = run.length === 1 ? 6 : 0;
      const upper = run
        .map((p, i) => `${i === 0 ? 'M' : 'L'}${x(p.year) - half},${y(p.high)}`)
        .join(' ');
      const upperEnd = half ? ` L${x(run[0].year) + half},${y(run[0].high)}` : '';
      const lower = [...run]
        .reverse()
        .map((p) => `L${x(p.year) + half},${y(p.low)}`)
        .join(' ');
      const lowerEnd = half ? ` L${x(run[0].year) - half},${y(run[0].low)}` : '';
      return {
        key: run[0].year,
        band: `${upper}${upperEnd} ${lower}${lowerEnd} Z`,
        line: run.map((p, i) => `${i === 0 ? 'M' : 'L'}${x(p.year)},${y(p.median)}`).join(' '),
      };
    });
  });
}
