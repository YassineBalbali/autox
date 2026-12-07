import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { NBSP, formatIntegerFr } from '../format/number';

export interface ShareRow {
  readonly label: string;
  readonly count: number;
}

/**
 * Counts as horizontal bars, longest first as given, each with its number and, when `percent` is
 * on, its share of the total. A list, so a screen reader reads each row whole.
 */
@Component({
  selector: 'app-share-bars',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="bars">
      @for (row of rows(); track row.label) {
        <li class="bars__row">
          <span class="bars__label">{{ row.label }}</span>
          <span class="bars__track" aria-hidden="true"
            ><span class="bars__fill" [style.width.%]="row.width"></span
          ></span>
          <span class="bars__value">{{ row.value }}</span>
        </li>
      }
    </ul>
  `,
  styles: `
    :host {
      display: block;
    }
    .bars {
      display: grid;
      gap: var(--s-2);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .bars__row {
      display: grid;
      grid-template-columns: minmax(7rem, 11rem) minmax(0, 1fr) auto;
      gap: var(--s-2);
      align-items: center;
      font-size: var(--t-sm);
    }
    .bars__label {
      color: var(--c-ink);
    }
    .bars__track {
      height: 0.75rem;
      background: var(--c-surface-sunk);
      border-radius: var(--r-sm);
      overflow: hidden;
    }
    .bars__fill {
      display: block;
      height: 100%;
      background: var(--c-accent);
      border-radius: var(--r-sm);
    }
    .bars__value {
      min-width: 5.5rem;
      color: var(--c-ink-soft);
      text-align: right;
      font-variant-numeric: tabular-nums;
    }
  `,
})
export class ShareBars {
  readonly items = input.required<readonly ShareRow[]>();
  readonly percent = input(true);
  /** How a count is written: the bare figure by default, « 71 annonces » where the page says so. */
  readonly countLabel = input<(count: number) => string>(formatIntegerFr);

  protected readonly rows = computed(() => {
    const total = this.items().reduce((sum, item) => sum + item.count, 0);
    const most = Math.max(...this.items().map((item) => item.count), 1);
    return this.items().map((item) => ({
      label: item.label,
      width: (item.count / most) * 100,
      value:
        this.percent() && total > 0
          ? `${this.countLabel()(item.count)} · ${Math.round((item.count / total) * 100)}${NBSP}%`
          : this.countLabel()(item.count),
    }));
  });
}
