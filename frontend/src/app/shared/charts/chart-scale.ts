import { NBSP } from '../format/number';

/** Steps an axis may use, in euros: round numbers a reader can add up. */
const STEPS = [
  100, 200, 250, 500, 1_000, 2_000, 2_500, 5_000, 10_000, 20_000, 25_000, 50_000, 100_000,
];

/**
 * Ticks for an axis of euro amounts covering `low` to `high` (euros), about `count` of them,
 * on a round step, the first at or below `low` and the last at or above `high`.
 */
export function euroTicks(low: number, high: number, count = 4): number[] {
  const span = Math.max(high - low, 1);
  const step = STEPS.find((candidate) => span / candidate <= count) ?? STEPS[STEPS.length - 1];
  const first = Math.floor(low / step) * step;
  const last = Math.ceil(high / step) * step;
  const ticks: number[] = [];
  for (let tick = first; tick <= last + step / 2; tick += step) {
    ticks.push(tick);
  }
  return ticks.length >= 2 ? ticks : [first, first + step];
}

/** « 12 k€ », « 8,5 k€ »: an amount short enough for an axis. */
export function compactEuros(euros: number): string {
  if (Math.abs(euros) < 1_000) {
    return `${euros.toLocaleString('fr-FR')}${NBSP}€`;
  }
  return `${(euros / 1_000).toLocaleString('fr-FR', { maximumFractionDigits: 1 })}${NBSP}k€`;
}
