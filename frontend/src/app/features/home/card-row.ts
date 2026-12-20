import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';

import { PublicListingSummary } from '../../core/api';
import { DEFAULT_MINOR_UNIT, ReferenceStore } from '../../core/reference/reference.store';
import { FUEL_LABELS, GEARBOX_LABELS, labelOf } from '../../shared/listing/labels.fr';
import { ListingCard } from '../../shared/listing/listing-card';

/** One card of a row, and the line under it (« Comme la Peugeot 208 que vous avez aimée »). */
export interface RowCard {
  readonly listing: PublicListingSummary;
  readonly note?: string | null;
}

/**
 * A row of result cards that scrolls sideways, as « Dernières annonces »: one card and a peek on a
 * phone, two on a tablet, four on a desktop. Each card may carry a line under it.
 */
@Component({
  selector: 'app-home-card-row',
  imports: [ListingCard],
  changeDetection: ChangeDetectionStrategy.OnPush,
  // A click that lands on a card's link: the link opens the listing as usual, this only reports it.
  host: { '(click)': 'clicked($event)' },
  template: `
    <ul class="row__track" role="list">
      @for (card of cards(); track card.listing.id) {
        <li class="row__item" [attr.data-listing]="card.listing.id">
          <app-listing-card
            [listing]="card.listing"
            [minorUnit]="minorUnitOf(card.listing)"
            [fuelLabel]="fuelLabel(card.listing)"
            [gearboxLabel]="gearboxLabel(card.listing)"
            [headingLevel]="3"
          />
          @if (card.note) {
            <p class="row__note" data-row-note>{{ card.note }}</p>
          }
        </li>
      }
    </ul>
  `,
  styles: `
    @use '../../../styles/tokens' as t;

    .row__track {
      display: grid;
      grid-auto-columns: 82%;
      grid-auto-flow: column;
      gap: var(--s-4);
      margin: 0;
      padding: var(--s-1) 0 var(--s-2);
      overflow-x: auto;
      list-style: none;
      scroll-snap-type: x mandatory;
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

    .row__item {
      display: flex;
      flex-direction: column;
      gap: var(--s-2);
      scroll-snap-align: start;
    }

    .row__note {
      margin: 0;
      color: var(--c-ink-soft);
      font-size: var(--t-sm);
    }
  `,
})
export class HomeCardRow {
  private readonly reference = inject(ReferenceStore);

  readonly cards = input.required<readonly RowCard[]>();
  /** A card's link was clicked (it opens the listing as usual). */
  readonly opened = output<PublicListingSummary>();

  protected clicked(event: Event): void {
    const target = event.target instanceof Element ? event.target : null;
    if (!target?.closest('a')) {
      return;
    }
    const id = target.closest('[data-listing]')?.getAttribute('data-listing');
    const card = this.cards().find((candidate) => candidate.listing.id === id);
    if (card) {
      this.opened.emit(card.listing);
    }
  }

  private readonly minorUnits = toSignal(this.reference.minorUnits(), {
    initialValue: {} as Readonly<Record<string, number>>,
  });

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
