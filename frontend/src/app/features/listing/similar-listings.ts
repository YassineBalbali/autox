import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { catchError, of, startWith, switchMap } from 'rxjs';

import { ListingsPublicService, PublicListingSummary, RecommendationSurface } from '../../core/api';
import { DEFAULT_MINOR_UNIT, ReferenceStore } from '../../core/reference/reference.store';
import { PHONE, mediaQuery } from '../../core/ui/media';
import { FUEL_LABELS, GEARBOX_LABELS, labelOf } from '../../shared/listing/labels.fr';
import { ListingCard } from '../../shared/listing/listing-card';
import { ListingRow } from '../../shared/listing/listing-row';
import { RecommendationClicks } from '../../shared/listing/recommendation-clicks';

/**
 * "Annonces similaires", at the foot of a listing: three to six other live listings, as the
 * same cards as the search results.
 *
 * <p>Which ones, and when there are none, is the API's decision (`GET
 * /listings/{id}/similar`): the same model first, then the same kind of car for the money,
 * and nothing at all rather than one or two weak matches. So this shows what it is given,
 * and an empty answer leaves no trace on the page, no heading over an empty space.
 *
 * <p>Fetched after the listing, not with it: it is the last thing on the page, and the
 * listing should not wait for it. A failure is silent for the same reason. The visitor came
 * for the listing, and an error about the suggestions under it would be noise.
 */
@Component({
  selector: 'app-similar-listings',
  imports: [ListingCard, ListingRow],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (listings().length) {
      <section class="similar" aria-labelledby="titre-similaires">
        <div class="section-head similar__head">
          <div>
            <p class="eyebrow" i18n="@@similarEyebrow">À comparer</p>
            <h2 id="titre-similaires" class="section-head__title" i18n="@@similarTitle">Annonces similaires</h2>
          </div>
        </div>
        @if (phone()) {
          <!-- A phone: the search's compact row, four or five to a screen, where a card
               is one per screen and nobody scrolls that far. -->
          <ul class="similar__list" role="list">
            @for (listing of listings(); track listing.id) {
              <li class="similar__item">
                <app-listing-row
                  [listing]="listing"
                  [headingLevel]="3"
                  [minorUnit]="minorUnitOf(listing)"
                  [fuelLabel]="fuelLabel(listing)"
                  [gearboxLabel]="gearboxLabel(listing)"
                />
              </li>
            }
          </ul>
        } @else {
          <ul class="similar__grid" role="list">
            @for (listing of listings(); track listing.id) {
              <li>
                <app-listing-card
                  [listing]="listing"
                  [headingLevel]="3"
                  [minorUnit]="minorUnitOf(listing)"
                  [fuelLabel]="fuelLabel(listing)"
                  [gearboxLabel]="gearboxLabel(listing)"
                />
              </li>
            }
          </ul>
        }
      </section>
    }
  `,
  styleUrl: './similar-listings.scss',
  // A click that lands on a card's link is counted; the link opens the listing as usual.
  host: { '(click)': 'counted($event)' },
})
export class SimilarListings {
  private readonly api = inject(ListingsPublicService);
  private readonly reference = inject(ReferenceStore);
  private readonly clicks = inject(RecommendationClicks);

  /** The search's compact row on a phone; the cards otherwise, and without matchMedia. */
  protected readonly phone = mediaQuery(PHONE, false);

  /** The listing on the page. */
  readonly listingId = input.required<string>();

  protected readonly listings = toSignal(
    toObservable(this.listingId).pipe(
      // Cleared at once when the page moves to another listing, so the last one's
      // suggestions are not shown under the next.
      switchMap((id) =>
        this.api.similar({ id }).pipe(
          catchError(() => of([] as PublicListingSummary[])),
          startWith([] as PublicListingSummary[]),
        ),
      ),
    ),
    { initialValue: [] as PublicListingSummary[] },
  );

  private readonly minorUnits = toSignal(this.reference.minorUnits(), {
    initialValue: {} as Readonly<Record<string, number>>,
  });

  /** A card was opened: one more in the day's count of « Annonces similaires » clicks (D13). */
  protected counted(event: Event): void {
    if (event.target instanceof Element && event.target.closest('a')) {
      this.clicks.count(RecommendationSurface.SIMILAR);
    }
  }

  protected minorUnitOf(listing: PublicListingSummary): number {
    return this.minorUnits()[listing.currencyCode ?? ''] ?? DEFAULT_MINOR_UNIT;
  }

  protected fuelLabel(listing: PublicListingSummary): string {
    return labelOf(FUEL_LABELS, listing.fuelType);
  }

  protected gearboxLabel(listing: PublicListingSummary): string {
    return labelOf(GEARBOX_LABELS, listing.gearbox);
  }
}
