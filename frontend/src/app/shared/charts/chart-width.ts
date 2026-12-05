import { DestroyRef, ElementRef, Signal, afterNextRender, inject, signal } from '@angular/core';

/** The width charts are drawn at before the page has been measured, and where it cannot be. */
export const DEFAULT_CHART_WIDTH = 640;

/**
 * The host element's width in CSS pixels, kept current. The charts draw at their real size rather
 * than scaling one drawing, so their text stays legible from 320 px to a wide screen.
 */
export function hostWidth(): Signal<number> {
  const host = inject<ElementRef<HTMLElement>>(ElementRef);
  const width = signal(DEFAULT_CHART_WIDTH);
  const destroy = inject(DestroyRef);
  afterNextRender(() => {
    const measured = host.nativeElement.getBoundingClientRect().width;
    if (measured > 0) {
      width.set(Math.round(measured));
    }
    if (typeof ResizeObserver === 'undefined') {
      return;
    }
    const observer = new ResizeObserver((entries) => {
      const next = Math.round(entries[0]?.contentRect.width ?? 0);
      if (next > 0 && next !== width()) {
        width.set(next);
      }
    });
    observer.observe(host.nativeElement);
    destroy.onDestroy(() => observer.disconnect());
  });
  return width.asReadonly();
}
