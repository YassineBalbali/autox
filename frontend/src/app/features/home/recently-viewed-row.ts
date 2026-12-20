import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';

import { RecentlyViewed } from '../../shared/listing/recently-viewed';
import { HomeCardRow, RowCard } from './card-row';

/**
 * « Vus récemment » on the home page: the last listings opened in this browser, as they were
 * then, and « Effacer l'historique ». Nothing when there are none.
 */
@Component({
  selector: 'app-recently-viewed-row',
  imports: [HomeCardRow],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (cards().length) {
      <section aria-labelledby="viewed-title" data-recently-viewed>
        <header class="section-head">
          <div>
            <p class="eyebrow">Sur ce navigateur</p>
            <h2 id="viewed-title" class="section-head__title">Vus récemment</h2>
          </div>
          <button class="btn btn--quiet btn--sm" type="button" data-clear-history (click)="viewed.clear()">
            Effacer l’historique
          </button>
        </header>
        <app-home-card-row [cards]="cards()" />
      </section>
    }
  `,
})
export class RecentlyViewedRow {
  protected readonly viewed = inject(RecentlyViewed);

  protected readonly cards = computed<RowCard[]>(() =>
    this.viewed
      .entries()
      .filter((entry) => entry.listing !== null)
      .map((entry) => ({ listing: entry.listing! })),
  );
}
