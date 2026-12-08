import { ChangeDetectionStrategy, Component, ElementRef, computed, inject, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { catchError, map, of } from 'rxjs';

import { ListingsPublicService, PublicListingSummary, SearchSort } from '../../core/api';
import { DEFAULT_MINOR_UNIT, ReferenceStore } from '../../core/reference/reference.store';
import { FUEL_LABELS, GEARBOX_LABELS, labelOf } from '../../shared/listing/labels.fr';
import { ListingCard } from '../../shared/listing/listing-card';
import { Icon } from '../../shared/ui/icon';
import { SEARCH_PATH } from '../search/legacy-search-redirect';
import { EMPTY_QUERY, toCriteria } from '../search/search-query';

/** How many of the newest listings the home page shows. */
const LATEST = 8;

/**
 * « Dernières annonces »: the newest listings as a row of cards that scrolls sideways, with
 * arrows on a pointer screen. Nothing at all when there are none, or when they cannot be read:
 * the search is a click away either way.
 */
@Component({
  selector: 'app-latest-listings',
  imports: [ListingCard, RouterLink, Icon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (listings().length) {
      <section class="latest" aria-labelledby="latest-title">
        <header class="section-head">
          <div>
            <p class="eyebrow">À la une</p>
            <h2 id="latest-title" class="section-head__title">Dernières annonces</h2>
          </div>
          <div class="latest__tools">
            <button class="latest__arrow" type="button" aria-label="Annonces précédentes" (click)="scroll(-1)">
              <app-icon name="chevron-left" [size]="20" />
            </button>
            <button class="latest__arrow" type="button" aria-label="Annonces suivantes" (click)="scroll(1)">
              <app-icon name="chevron-right" [size]="20" />
            </button>
            <a class="section-head__more" [routerLink]="searchPath">Voir tout <app-icon name="arrow-right" [size]="16" /></a>
          </div>
        </header>
        <ul class="latest__track" #track role="list">
          @for (listing of listings(); track listing.id; let index = $index) {
            <li class="latest__item">
              <app-listing-card
                [listing]="listing"
                [minorUnit]="minorUnitOf(listing)"
                [fuelLabel]="fuelLabel(listing)"
                [gearboxLabel]="gearboxLabel(listing)"
                [eager]="index < 2"
                [headingLevel]="3"
              />
            </li>
          }
        </ul>
      </section>
    }
  `,
  styles: `
    @use '../../../styles/tokens' as t;

    .latest__tools {
      display: flex;
      align-items: center;
      gap: var(--s-2);
    }

    // On a pointer screen only: a finger swipes.
    .latest__arrow {
      display: none;
      align-items: center;
      justify-content: center;
      width: 44px;
      height: 44px;
      border: var(--divider);
      border-radius: var(--r-pill);
      background: var(--c-surface);
      color: var(--c-ink);
      cursor: pointer;

      &:hover {
        border-color: var(--c-line-strong);
      }

      @media (pointer: fine) and (min-width: t.$bp-md) {
        display: inline-flex;
      }
    }

    // One card and a peek on a phone, two on a tablet, four on a desktop; snapping to a card.
    .latest__track {
      display: grid;
      grid-auto-columns: 82%;
      grid-auto-flow: column;
      gap: var(--s-4);
      margin: 0;
      padding: var(--s-1) 0 var(--s-2);
      overflow-x: auto;
      list-style: none;
      scroll-snap-type: x mandatory;
      // No scrollbar: the arrows, a swipe, and the keyboard (a card's link scrolls into view when
      // it takes the focus) move the row.
      scrollbar-width: none;

      &::-webkit-scrollbar {
        display: none;
      }

      @media (min-width: t.$bp-md) {
        grid-auto-columns: calc((100% - var(--s-4)) / 2);
      }

      @media (min-width: t.$bp-lg) {
        grid-auto-columns: calc((100% - 3 * var(--s-4)) / 4);
      }
    }

    .latest__item {
      scroll-snap-align: start;
    }
  `,
})
export class LatestListings {
  private readonly api = inject(ListingsPublicService);
  private readonly reference = inject(ReferenceStore);
  private readonly track = viewChild<ElementRef<HTMLElement>>('track');

  protected readonly searchPath = SEARCH_PATH;

  protected readonly listings = toSignal(
    this.api.search({ criteria: toCriteria(EMPTY_QUERY, {}, 'EUR', DEFAULT_MINOR_UNIT), sort: SearchSort.NEWEST, size: LATEST }).pipe(
      map((page) => page.items ?? []),
      catchError(() => of([] as PublicListingSummary[])),
    ),
    { initialValue: [] as PublicListingSummary[] },
  );

  private readonly minorUnits = toSignal(this.reference.minorUnits(), {
    initialValue: {} as Readonly<Record<string, number>>,
  });

  protected readonly count = computed(() => this.listings().length);

  protected minorUnitOf(listing: PublicListingSummary): number {
    return this.minorUnits()[listing.currencyCode ?? ''] ?? DEFAULT_MINOR_UNIT;
  }

  protected fuelLabel(listing: PublicListingSummary): string {
    return labelOf(FUEL_LABELS, listing.fuelType);
  }

  protected gearboxLabel(listing: PublicListingSummary): string {
    return labelOf(GEARBOX_LABELS, listing.gearbox);
  }

  /** One card's width along, either way. */
  protected scroll(direction: 1 | -1): void {
    const track = this.track()?.nativeElement;
    const card = track?.querySelector('li');
    if (track && card) {
      track.scrollBy({ left: direction * (card.getBoundingClientRect().width + 16), behavior: 'smooth' });
    }
  }
}
