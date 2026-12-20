import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import { PublicListingSummary } from '../../core/api';
import { DEFAULT_MINOR_UNIT, ReferenceStore } from '../../core/reference/reference.store';
import { FUEL_LABELS, GEARBOX_LABELS, labelOf } from '../../shared/listing/labels.fr';
import { ListingCard } from '../../shared/listing/listing-card';
import { RecentlyViewed } from '../../shared/listing/recently-viewed';
import { Icon } from '../../shared/ui/icon';

/**
 * « Vus récemment »: the last twenty listings opened in this browser, as they were when opened,
 * most recent first, and « Effacer l'historique ». Kept on this device only; reached from the
 * account menu and the menu on a phone.
 */
@Component({
  selector: 'app-recently-viewed-page',
  imports: [ListingCard, RouterLink, Icon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack viewed">
      <header class="viewed__head">
        <div>
          <p class="eyebrow">Gardés dans ce navigateur</p>
          <h1 class="page-title">Vus récemment</h1>
          @if (cards().length) {
            <p class="lede">
              Les {{ cards().length }} dernières annonces ouvertes ici, sur cet appareil seulement.
            </p>
          }
        </div>
        @if (cards().length) {
          <button
            class="btn btn--quiet btn--sm"
            type="button"
            data-clear-history
            (click)="viewed.clear()"
          >
            <app-icon name="trash-2" [size]="16" />
            <span>Effacer l’historique</span>
          </button>
        }
      </header>

      @if (cards().length === 0) {
        <section class="empty" data-empty>
          <span class="empty__icon" aria-hidden="true"
            ><app-icon name="history" [size]="28" [strokeWidth]="2"
          /></span>
          <h2 class="empty__title">Aucune annonce vue récemment</h2>
          <p class="empty__text">
            Les annonces que vous ouvrez apparaissent ici. Rien n’est envoyé : elles restent sur cet
            appareil.
          </p>
          <a class="btn btn--primary" routerLink="/recherche">
            <app-icon name="search" [size]="18" />
            <span>Rechercher une voiture</span>
          </a>
        </section>
      } @else {
        <ul class="viewed__grid" role="list">
          @for (listing of cards(); track listing.id) {
            <li>
              <app-listing-card
                [listing]="listing"
                [headingLevel]="2"
                [minorUnit]="minorUnitOf(listing)"
                [fuelLabel]="fuelLabel(listing)"
                [gearboxLabel]="gearboxLabel(listing)"
              />
            </li>
          }
        </ul>
      }
    </div>
  `,
  styles: `
    @use '../../../styles/tokens' as t;

    .viewed__head {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-end;
      justify-content: space-between;
      gap: var(--s-3);

      .lede {
        margin: var(--s-1) 0 0;
      }

      .btn {
        gap: var(--s-2);
      }
    }

    .viewed__grid {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(min(100%, 16.5rem), 1fr));
      gap: var(--s-4);
      margin: 0;
      padding: 0;
      list-style: none;

      @media (min-width: t.$bp-md) {
        gap: var(--s-5);
      }
    }

    .empty {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: var(--s-3);
      padding: var(--s-7) var(--s-5);
      border: var(--divider);
      border-radius: var(--r-2xl);
      background: var(--c-surface);
      text-align: center;
    }

    .empty__icon {
      display: grid;
      place-items: center;
      width: 4rem;
      height: 4rem;
      border-radius: 50%;
      background: var(--c-accent-soft);
      color: var(--c-accent-strong);
    }

    .empty__title {
      margin: 0;
      font-size: var(--t-xl);
      font-family: var(--font-display);
      font-weight: var(--fw-heavy);
    }

    .empty__text {
      max-width: 32rem;
      margin: 0;
      color: var(--c-ink-soft);
    }

    .empty .btn {
      gap: var(--s-2);
    }
  `,
})
export class RecentlyViewedPage {
  protected readonly viewed = inject(RecentlyViewed);
  private readonly reference = inject(ReferenceStore);

  protected readonly cards = computed<PublicListingSummary[]>(() =>
    this.viewed
      .entries()
      .map((entry) => entry.listing)
      .filter((listing): listing is PublicListingSummary => listing !== null),
  );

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
