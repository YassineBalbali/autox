import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { PublicListingSummary } from '../../core/api';
import { relativeDateFr } from '../format/date';
import { Icon } from '../ui/icon';
import { CompareToggle } from './compare-toggle';
import { DamageNotice } from './damage-notice';
import { LeasingPrice } from './leasing-price';
import { ListingThumb } from './listing-thumb';
import { Price } from './price';
import { PriceBadge } from './price-badge';
import { SpecFacts } from './spec-facts';
import { headlineOf, listingLink, placeOf } from './summary';

/**
 * One vehicle as a card, shared by every list of listings, laid out as the app's card: the photo
 * inset in the card with « Comparer », « Neuf », the heart and « 1/N » on it; then the price with
 * its verdict under it, make and model, the version, the facts as small chips, and at the foot
 * where it is, since when and the kind of seller.
 *
 * <p>The alternative to {@link ListingRow} for the same result, and the same information: the
 * picture, the price, the heading, the facts, the place. Switching views changes the layout and
 * nothing about what is said.
 *
 * <p>The price comes first, as in the app: it is what the eye looks for in a grid. The verdict
 * has a line of its own under it, so it is never cut, however narrow the card.
 */
@Component({
  selector: 'app-listing-card',
  imports: [
    DamageNotice,
    LeasingPrice,
    Price,
    PriceBadge,
    SpecFacts,
    ListingThumb,
    Icon,
    RouterLink,
    CompareToggle,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <article class="card">
      <app-listing-thumb
        class="card__thumb"
        [listing]="listing()"
        [alt]="listing().title ?? headline().title"
        [eager]="eager()"
        counter="fraction"
      >
        @if (listing().id; as id) {
          <app-compare-toggle
            [listingId]="id"
            [name]="listing().title ?? headline().title"
            [listing]="listing()"
          />
        }
        @if (listing().soldNew) {
          <span class="card__badge card__badge--new" data-badge="new">Neuf</span>
        }
        <!-- A page's own badge, such as « Prix en baisse » in the favourites. -->
        <ng-content select="[cardBadge]" />
      </app-listing-thumb>

      <div class="card__body">
        @if (listing().damage) {
          <app-damage-notice [damage]="listing().damage" [compact]="true" />
        }

        <div class="card__price">
          @if (listing().leasing; as leasing) {
            <app-leasing-price
              [leasing]="leasing"
              [currency]="listing().currencyCode ?? 'EUR'"
              [minorUnit]="minorUnit()"
            />
          } @else if (listing().priceAmount !== undefined) {
            <app-price
              size="result"
              [amountMinor]="listing().priceAmount!"
              [currency]="listing().currencyCode ?? 'EUR'"
              [minorUnit]="minorUnit()"
            />
          }
          <app-price-badge [indicator]="listing().priceIndicator" />
        </div>

        <!-- A heading of the page's outline: level 2 under the results' title, 3 under a
             section's own heading such as "Annonces similaires". -->
        <h2 class="card__title" [attr.aria-level]="headingLevel() === 2 ? null : headingLevel()">
          @if (link(); as target) {
            <a class="card__link" [routerLink]="target">{{ headline().title }}</a>
          } @else {
            {{ headline().title }}
          }
          <!-- Always present, empty or not, so the facts start at the same height on every card. -->
          <span class="card__version">{{ headline().subtitle }}</span>
        </h2>

        <app-spec-facts
          class="card__facts"
          layout="chips"
          [year]="listing().firstRegistrationYear"
          [mileage]="listing().mileageKm"
          [isNew]="!!listing().soldNew"
          [fuel]="fuelLabel()"
          [electric]="electric()"
          [gearbox]="gearboxLabel()"
        />

        <div class="card__foot">
          <span class="card__where">
            @if (place()) {
              <span class="card__place">
                <app-icon name="map-pin" [size]="14" />
                {{ place() }}
              </span>
            }
            @if (published(); as when) {
              <span class="card__date">{{ when }}</span>
            }
          </span>
          @if (seller(); as kind) {
            <span
              class="card__badge card__seller"
              [attr.data-badge]="kind.key"
              [attr.data-verified]="kind.verified ? '' : null"
            >
              @if (kind.verified) {
                <app-icon name="badge-check" [size]="13" [strokeWidth]="2" />
                Pro vérifié<span class="visually-hidden"> par AutoX</span>
              } @else {
                @if (kind.key === 'pro') {
                  <app-icon name="store" [size]="13" [strokeWidth]="2" />
                }
                {{ kind.label }}
              }
            </span>
          }
        </div>
      </div>
    </article>
  `,
  styles: `
    :host {
      display: block;
      // Lets every card in a grid row stretch to the height of the tallest.
      height: 100%;
    }

    // The app's card: white, a hairline, 20px corners, the photo inset by 12px with its own
    // corners. No shadow at rest; a soft lift under the pointer.
    .card {
      // The positioning context for the title link's stretched hit area.
      position: relative;
      display: flex;
      flex-direction: column;
      height: 100%;
      padding: var(--s-3);
      background: var(--c-surface);
      border: var(--divider);
      border-radius: var(--r-xl);
      transition:
        box-shadow 150ms ease,
        transform 150ms ease;

      &:hover {
        box-shadow: var(--shadow-card-hover);
        transform: translateY(-2px);
      }

      @media (prefers-reduced-motion: reduce) {
        transition: none;

        &:hover {
          transform: none;
        }
      }
    }

    .card__thumb {
      --thumb-ratio: 16 / 10;

      overflow: hidden;
      border-radius: var(--r-md);
    }

    // Small pills: « Neuf » on the photo, the kind of seller at the foot.
    .card__badge {
      display: inline-flex;
      align-items: center;
      gap: var(--s-1);
      padding: var(--s-0) var(--s-2);
      border-radius: var(--r-pill);
      background: var(--c-surface);
      color: var(--c-ink);
      font-size: var(--t-xs);
      font-weight: var(--fw-semibold);
      line-height: 1.6;
      white-space: nowrap;
    }

    .card__badge--new {
      align-self: center;
      background: var(--c-dark);
      color: var(--c-on-dark);
    }

    .card__seller {
      flex: none;
      background: var(--c-surface-sunk);
      color: var(--c-ink-soft);

      &[data-badge='pro'] {
        background: var(--c-accent-soft);
        color: var(--c-accent-strong);
      }

      &[data-verified] {
        background: var(--c-success-soft);
        color: var(--c-success);
      }
    }

    .card__body {
      display: flex;
      flex: 1;
      flex-direction: column;
      gap: var(--s-2);
      padding: var(--s-3) var(--s-1) var(--s-1);
    }

    // The price, then its verdict on a line of its own.
    .card__price {
      display: flex;
      flex-direction: column;
      align-items: flex-start;
      gap: var(--s-1);

      app-price-badge:empty {
        display: none;
      }
    }

    .card__title {
      display: flex;
      flex-direction: column;
      gap: var(--s-0);
      margin: 0;
      font-size: var(--t-md);
      font-weight: var(--fw-bold);
      line-height: var(--lh-snug);
    }

    .card__version {
      min-height: 1lh;
      overflow: hidden;
      color: var(--c-ink-soft);
      font-family: var(--font-sans);
      font-size: var(--t-sm);
      font-weight: var(--fw-regular);
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    // The title is the link; its ::after covers the card, so the card is the target.
    .card__link {
      color: inherit;
      text-decoration: none;

      .card:hover & {
        color: var(--c-accent-strong);
      }

      &::after {
        content: '';
        position: absolute;
        inset: 0;
      }

      &:focus-visible {
        outline: none;

        &::after {
          outline: 2px solid var(--c-focus);
          outline-offset: -2px;
          border-radius: var(--r-xl);
        }
      }
    }

    // Pinned to the foot of the card, whatever is above it: where it is and since when on the
    // left, the kind of seller on the right.
    .card__foot {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--s-2);
      margin-top: auto;
      padding-top: var(--s-1);
      color: var(--c-ink-soft);
      font-size: var(--t-sm);
    }

    .card__where {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0 var(--s-2);
      min-width: 0;
    }

    .card__place {
      display: inline-flex;
      align-items: center;
      gap: var(--s-1);
      min-width: 0;
      font-weight: var(--fw-semibold);
    }

    // One piece: on a narrow card it goes under the place whole, never split.
    .card__date {
      color: var(--c-ink-faint);
      font-size: var(--t-xs);
      white-space: nowrap;
    }
  `,
})
export class ListingCard {
  readonly listing = input.required<PublicListingSummary>();
  readonly minorUnit = input(2);
  readonly fuelLabel = input<string | null>(null);
  readonly gearboxLabel = input<string | null>(null);
  readonly eager = input(false);
  /** Where the title sits in the page's outline; the element stays an h2 for its styles. */
  readonly headingLevel = input(2);

  protected readonly headline = computed(() => headlineOf(this.listing()));
  protected readonly electric = computed(() => this.listing().fuelType === 'ELECTRIC');
  protected readonly place = computed(() => placeOf(this.listing()));
  protected readonly link = computed(() => listingLink(this.listing().id));
  protected readonly published = computed(() => relativeDateFr(this.listing().publishedAt));

  /**
   * Both kinds of seller, not only « Pro »: a buyer weighs a dealer's warranty against a private
   * sale's price, and an absent badge says nothing either way (as {@link SellerBadge}). A dealer
   * an administrator has verified shows « Pro vérifié » instead of « Pro ».
   */
  protected readonly seller = computed(() => {
    const seller = this.listing().seller;
    switch (seller?.role) {
      case 'PROFESSIONNEL':
        return { key: 'pro', label: 'Pro', verified: seller.verified === true };
      case 'PARTICULIER':
        return { key: 'private', label: 'Particulier', verified: false };
      default:
        return null;
    }
  });
}
