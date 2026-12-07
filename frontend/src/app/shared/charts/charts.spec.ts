import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { compactEuros, euroTicks } from './chart-scale';
import { HistogramChart } from './histogram-chart';
import { ShareBars } from './share-bars';

describe('chart scales', () => {
  it('puts an axis on round euro steps that cover the values', () => {
    expect(euroTicks(11_000, 17_000)).toEqual([10_000, 12_000, 14_000, 16_000, 18_000]);
    const ticks = euroTicks(9_250, 9_900);
    expect(ticks[0]).toBeLessThanOrEqual(9_250);
    expect(ticks.at(-1)).toBeGreaterThanOrEqual(9_900);
    expect(euroTicks(5_000, 5_000).length).toBeGreaterThanOrEqual(2);
  });

  it('writes an axis amount short', () => {
    expect(compactEuros(12_000).replace(/\s/g, ' ')).toBe('12 k€');
    expect(compactEuros(8_500).replace(/\s/g, ' ')).toBe('8,5 k€');
    expect(compactEuros(500).replace(/\s/g, ' ')).toBe('500 €');
  });
});

describe('HistogramChart', () => {
  it('marks the bin a price falls in, an open bin included', () => {
    const fixture = TestBed.createComponent(HistogramChart);
    fixture.componentRef.setInput('bins', [
      { to: 10_000, count: 2 },
      { from: 10_000, to: 12_000, count: 5 },
      { from: 12_000, count: 1 },
    ]);
    fixture.componentRef.setInput('marker', 15_000);
    fixture.detectChanges();
    const bars = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('.chart__bar'));

    expect(bars.map((bar) => bar.classList.contains('chart__bar--marked'))).toEqual([
      false,
      false,
      true,
    ]);
    expect(
      (fixture.nativeElement as HTMLElement)
        .querySelectorAll('.chart__count')[1]
        .textContent?.trim(),
    ).toBe('5');
  });
});

describe('ShareBars', () => {
  it('gives each row its count and, when asked, its share of the total', () => {
    const fixture = TestBed.createComponent(ShareBars);
    fixture.componentRef.setInput('items', [
      { label: 'Essence', count: 3 },
      { label: 'Diesel', count: 1 },
    ]);
    fixture.detectChanges();
    const values = () =>
      Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('.bars__value')).map(
        (value) => value.textContent?.replace(/\s/g, ' ').trim(),
      );

    expect(values()).toEqual(['3 · 75 %', '1 · 25 %']);
    fixture.componentRef.setInput('percent', false);
    fixture.detectChanges();
    expect(values()).toEqual(['3', '1']);
    fixture.componentRef.setInput('countLabel', (count: number) =>
      count >= 2 ? `${count} annonces` : `${count} annonce`,
    );
    fixture.detectChanges();
    expect(values()).toEqual(['3 annonces', '1 annonce']);
  });
});
