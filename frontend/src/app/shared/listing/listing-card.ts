import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { PriceLevel, PublicListingSummary } from '../../core/api';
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
 * One vehicle as a card, the refreshed one shared by every list of listings: a large photo with
 * what matters at a glance on it (« Neuf », the kind of seller, « Bonne affaire », the heart and
 * « 1/N »), then make and model, the version, the facts on one line, the price large and blue
 * with its verdict, and where it is and since when.
 *
 * <p>The alternative to {@link ListingRow} for the same result, and the same information: the
 * picture, the heading, the facts, the price, the place. Switching views changes the layout and
 * nothing about what is said.
 *
 * <p>The price sits at the same height on every card in a row: the heading is clamped to its
 * lines and the facts to one, so prices line up across the row and can be compared at a glance.
 */
@Component({
  selector: 'app-listing-card',
  imports: [DamageNotice, LeasingPrice, Price, PriceBadge, SpecFacts, ListingThumb, Icon, RouterLink, CompareToggle],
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
        @if (listing().soldNew) {
          <span class="card__badge card__badge--new" data-badge="new">Neuf</span>
        }
        @if (seller(); as kind) {
          <span class="card__badge" [attr.data-badge]="kind.key" [attr.data-verified]="kind.verified ? '' : null">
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
        @if (goodDeal()) {
          <span class="card__badge card__badge--deal" data-badge="deal">Bonne affaire</span>
        }
        <!-- A page's own badge, such as « Prix en baisse » in the favourites. -->
        <ng-content select="[cardBadge]" />
      </app-listing-thumb>

      <div class="card__body">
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
          [year]="listing().firstRegistrationYear"
          [mileage]="listing().mileageKm"
          [isNew]="!!listing().soldNew"
          [fuel]="fuelLabel()"
          [electric]="electric()"
          [gearbox]="gearboxLabel()"
        />

        @if (listing().damage) {
          <app-damage-notice [damage]="listing().damage" [compact]="true" />
        }

        <div class="card__price">
          @if (listing().leasing; as leasing) {
            <app-leasing-price [leasing]="leasing" [currency]="listing().currencyCode ?? 'EUR'" [minorUnit]="minorUnit()" />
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

        <div class="card__foot">
          <span class="card__where">
            @if (place()) {
              <span class="card__place">
                <app-icon name="map-pin" [size]="15" />
                {{ place() }}
              </span>
            }
            @if (published(); as when) {
              <span class="card__date">{{ when }}</span>
            }
          </span>
          @if (listing().id; as id) {
            <app-compare-toggle [listingId]="id" [name]="listing().title ?? headline().title" [listing]="listing()" />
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

    .card {
      // The positioning context for the title link's stretched hit area.
      position: relative;
      display: flex;
      flex-direction: column;
      height: 100%;
      background: var(--c-surface);
      border: var(--divider);
      border-radius: var(--r-xl);
      overflow: hidden;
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

    // On the photo: small pills, legible on any picture.
    .card__badge {
      display: inline-flex;
      align-items: center;
      gap: var(--s-1);
      padding: var(--s-0) var(--s-2);
      border-radius: var(--r-pill);
      background: var(--c-surface);
      color: var(--c-ink);
      font-size: var(--t-xs);
      font-weight: var(--fw-bold);
      line-height: 1.6;
    }

    .card__badge--new {
      background: var(--c-dark);
      color: var(--c-on-dark);
    }

    .card__badge--deal {
      background: var(--c-success);
      color: #fff;
    }

    .card__body {
      display: flex;
      flex: 1;
      flex-direction: column;
      gap: var(--s-2);
      padding: var(--s-4) var(--s-4) var(--s-4);
    }

    .card__title {
      display: flex;
      flex-direction: column;
      gap: var(--s-0);
      margin: 0;
      font-size: var(--t-lg);
      font-weight: var(--fw-heavy);
      letter-spacing: -0.01em;
      line-height: var(--lh-tight);
    }

    .card__version {
      min-height: 1lh;
      overflow: hidden;
      color: var(--c-ink-soft);
      font-size: var(--t-sm);
      font-weight: var(--fw-regular);
      letter-spacing: 0;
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

    // Pinned to the foot of the card, whatever is above it; the verdict beside the price.
    .card__price {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--s-1) var(--s-2);
      margin-top: auto;
      padding-top: var(--s-1);
    }

    .card__foot {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--s-1) var(--s-2);
      padding-top: var(--s-3);
      border-top: var(--divider);
      color: var(--c-ink-soft);
      font-size: var(--t-sm);
    }

    .card__where {
      display: flex;
      flex-direction: column;
      gap: var(--s-0);
      min-width: 0;
    }

    .card__place {
      display: inline-flex;
      align-items: center;
      gap: var(--s-1);
      min-width: 0;
      font-weight: var(--fw-semibold);
    }

    .card__date {
      color: var(--c-ink-faint);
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
  protected readonly goodDeal = computed(() => this.listing().priceIndicator?.level === PriceLevel.GOOD_DEAL);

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
