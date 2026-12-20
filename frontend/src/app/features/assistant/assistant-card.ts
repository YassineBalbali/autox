import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { AssistantListingCard, FuelType, Gearbox, LeasingType, OfferType } from '../../core/api';
import { CRIT_AIR_LABELS } from '../../shared/listing/crit-air';
import {
  FUEL_LABELS,
  GEARBOX_LABELS,
  PRICE_LEVEL_LABELS,
  labelOf,
} from '../../shared/listing/labels.fr';
import { Price, formatPrice } from '../../shared/listing/price';
import LABELS from '../../../../labels.fr.json';
import { WORDS, fill, kilometres } from './assistant.fr';

const LEASING_LABELS: Record<LeasingType, string> = LABELS.enums.LeasingType;

/**
 * One listing in an answer: a compact row for the panel's width, with the same facts as the
 * results' cards (photo, make and model, year, mileage, fuel, price and its verdict, Crit'Air,
 * place). The title is the link to the listing page, and the row is its target.
 */
@Component({
  selector: 'app-assistant-card',
  imports: [RouterLink, Price],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <article class="card">
      <div class="card__photo">
        @if (listing().photoUrl; as photo) {
          <img [src]="photo" alt="" loading="lazy" width="112" height="84" />
        }
      </div>
      <div class="card__body">
        <h4 class="card__title">
          <a class="card__link" [routerLink]="['/annonces', listing().id]">{{ name() }}</a>
        </h4>
        <p class="card__facts">{{ facts() }}</p>
        <div class="card__price">
          @if (listing().offer === leasing && listing().leasingMonthly !== undefined) {
            <span class="card__amount">{{ monthly() }}</span>
          } @else if (listing().priceAmount !== undefined) {
            <app-price
              size="list"
              [amountMinor]="listing().priceAmount!"
              [currency]="listing().currencyCode"
            />
          }
          @if (verdict(); as words) {
            <span class="card__verdict" [attr.data-level]="listing().verdict">{{ words }}</span>
          }
          @if (critAir(); as sticker) {
            <span class="tag">{{ sticker }}</span>
          }
        </div>
        @if (listing().city || listing().damaged) {
          <p class="card__foot">
            {{ listing().city }}
            @if (listing().damaged) {
              <span class="card__damaged">{{ words.factDamaged }}</span>
            }
          </p>
        }
      </div>
    </article>
  `,
  styles: `
    :host {
      display: block;
    }

    .card {
      position: relative;
      display: grid;
      grid-template-columns: 112px 1fr;
      gap: var(--s-3);
      padding: var(--s-2);
      background: var(--c-surface);
      border: 1px solid var(--c-line);
      border-radius: var(--r-lg);

      &:hover {
        border-color: var(--c-line-strong);
      }
    }

    .card__photo {
      width: 112px;
      height: 84px;
      overflow: hidden;
      background: var(--c-surface-sunk);
      border-radius: var(--r-md);

      img {
        display: block;
        width: 100%;
        height: 100%;
        object-fit: cover;
      }
    }

    .card__body {
      display: flex;
      flex-direction: column;
      gap: var(--s-1);
      min-width: 0;
    }

    .card__title {
      margin: 0;
      font-size: var(--t-sm);
      font-weight: var(--fw-bold);
      line-height: var(--lh-snug);
    }

    // The title is the link; its ::after covers the row, so the row is the target.
    .card__link {
      color: inherit;
      text-decoration: none;

      .card:hover & {
        color: var(--c-accent);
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
          border-radius: var(--r-lg);
        }
      }
    }

    .card__facts,
    .card__foot {
      margin: 0;
      color: var(--c-ink-soft);
      font-size: var(--t-xs);
    }

    .card__price {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--s-1) var(--s-2);
    }

    .card__amount {
      color: var(--c-accent);
      font-family: var(--font-display);
      font-weight: var(--fw-heavy);
    }

    .card__verdict {
      color: var(--c-accent);
      font-size: var(--t-xs);
      font-weight: var(--fw-bold);

      &[data-level='GOOD_DEAL'] {
        color: var(--c-success);
      }

      &[data-level='ABOVE_MARKET'] {
        color: var(--c-warn);
      }
    }

    .card__damaged {
      margin-left: var(--s-2);
      color: var(--c-danger, var(--c-warn));
      font-weight: var(--fw-semibold);
    }
  `,
})
export class AssistantCard {
  readonly listing = input.required<AssistantListingCard>();

  protected readonly words = WORDS;
  protected readonly leasing = OfferType.LEASING;

  protected readonly name = computed(() => {
    const listing = this.listing();
    const vehicle = [listing.make, listing.model].filter(Boolean).join(' ');
    return vehicle || listing.title;
  });

  protected readonly facts = computed(() => {
    const listing = this.listing();
    return [
      listing.year,
      listing.mileageKm !== undefined ? kilometres(listing.mileageKm) : null,
      listing.fuelType ? labelOf(FUEL_LABELS, listing.fuelType as FuelType) : null,
      listing.gearbox ? labelOf(GEARBOX_LABELS, listing.gearbox as Gearbox) : null,
    ]
      .filter((part) => part !== null && part !== undefined && part !== '')
      .join(' · ');
  });

  protected readonly monthly = computed(() => {
    const listing = this.listing();
    const kind = listing.leasingType ? `${LEASING_LABELS[listing.leasingType]} · ` : '';
    return `${kind}${fill(WORDS.perMonth, { amount: formatPrice(listing.leasingMonthly ?? 0, listing.currencyCode) })}`;
  });

  protected readonly critAir = computed(() => {
    const value = this.listing().critAir;
    return value ? CRIT_AIR_LABELS[value] : null;
  });

  protected readonly verdict = computed(() => {
    const level = this.listing().verdict;
    return level ? PRICE_LEVEL_LABELS[level] : null;
  });
}
