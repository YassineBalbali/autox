import { ChangeDetectionStrategy, Component, computed, effect, inject, signal, untracked } from '@angular/core';

import { Recommendation, RecommendationSurface, RecommendationsService } from '../../core/api';
import { Favourites } from '../../shared/listing/favourites';
import { RecentlyViewed } from '../../shared/listing/recently-viewed';
import { RecommendationClicks } from '../../shared/listing/recommendation-clicks';
import { HomeCardRow, RowCard } from './card-row';

/** Fewer good matches than this and the row is not shown: the server's rule, kept here too. */
export const FOR_YOU_MIN = 3;

/**
 * « Pour vous » on the home page (docs/features-plan.md, section 6): listings close to this
 * browser's favourites and recent views, each saying why. The ids are sent, the server answers
 * and keeps nothing. Nothing at all while the server has it off, with neither list, or with fewer
 * than {@link FOR_YOU_MIN} good matches: nothing generic is ever called « pour vous ».
 */
@Component({
  selector: 'app-for-you-row',
  imports: [HomeCardRow],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (cards().length >= min) {
      <section aria-labelledby="for-you-title" data-for-you>
        <header class="section-head">
          <div>
            <p class="eyebrow">D’après vos favoris et vos visites</p>
            <h2 id="for-you-title" class="section-head__title">Pour vous</h2>
          </div>
        </header>
        <app-home-card-row [cards]="cards()" (opened)="clicks.count(surface)" />
      </section>
    }
  `,
})
export class ForYouRow {
  private readonly api = inject(RecommendationsService);
  private readonly favourites = inject(Favourites);
  private readonly viewed = inject(RecentlyViewed);
  protected readonly clicks = inject(RecommendationClicks);

  protected readonly min = FOR_YOU_MIN;
  protected readonly surface = RecommendationSurface.FOR_YOU;

  private readonly answer = signal<readonly Recommendation[]>([]);

  protected readonly cards = computed<RowCard[]>(() =>
    this.answer().map((recommendation) => ({ listing: recommendation.listing, note: recommendation.reason })),
  );

  constructor() {
    effect(() => {
      const favourites = this.favourites.ids().slice(0, 50);
      const viewed = this.viewed.ids();
      if (!this.clicks.available()) {
        return;
      }
      untracked(() => this.ask(favourites, viewed));
    });
  }

  private ask(favourites: string[], viewed: string[]): void {
    if (favourites.length === 0 && viewed.length === 0) {
      this.answer.set([]);
      return;
    }
    this.api.recommendations({ recommendationRequest: { favourites, viewed } }).subscribe({
      next: (response) => this.answer.set(response.listings ?? []),
      error: () => this.answer.set([]),
    });
  }
}
