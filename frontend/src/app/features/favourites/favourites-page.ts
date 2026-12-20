import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import { PublicListingSummary } from '../../core/api';
import { DEFAULT_MINOR_UNIT, ReferenceStore } from '../../core/reference/reference.store';
import { countFr } from '../../shared/format/plural';
import { AccountFavourites } from '../../shared/listing/account-favourites';
import { PriceDropEmailSetting } from './price-drop-email-setting';
import { Favourite, Favourites } from '../../shared/listing/favourites';
import { FUEL_LABELS, GEARBOX_LABELS, labelOf } from '../../shared/listing/labels.fr';
import { ListingCard } from '../../shared/listing/listing-card';
import { LiveListings, priceDrop } from '../../shared/listing/live-listings';
import { formatPrice } from '../../shared/listing/price';
import { headlineOf } from '../../shared/listing/summary';
import { Icon } from '../../shared/ui/icon';

/** How many favourites are shown, then how many more each « Afficher plus » adds. */
export const FAVOURITES_PAGE = 24;

/**
 * One favourite: the listing as it is now once the API has answered, as it was saved until then;
 * « Prix en baisse » when its price went down since; and, once the listing is no longer online,
 * what was kept of it, washed out, with a button to remove it. Any failure other than a 404 keeps
 * the saved version, as the app's Favoris tab does: the listing may well still be online.
 */
@Component({
  selector: 'app-favourite-entry',
  imports: [ListingCard, Icon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (gone()) {
      <article class="gone" data-unavailable>
        <div class="gone__photo" aria-hidden="true">
          @if (cover(); as url) {
            <img [src]="url" alt="" loading="lazy" decoding="async" />
          } @else {
            <app-icon name="car-front" [size]="32" />
          }
        </div>
        <div class="gone__body">
          <span class="gone__tag">Annonce indisponible</span>
          <h2 class="gone__title">{{ title() }}</h2>
          @if (subtitle()) {
            <p class="gone__subtitle">{{ subtitle() }}</p>
          }
          <p class="gone__why">Vendue, retirée ou expirée : elle n’est plus en ligne.</p>
          <button
            class="btn btn--quiet btn--sm gone__remove"
            type="button"
            data-remove
            (click)="remove()"
          >
            <app-icon name="trash-2" [size]="16" />
            <span>Retirer</span>
            <span class="visually-hidden">{{ title() }} des favoris</span>
          </button>
        </div>
      </article>
    } @else if (shown(); as listing) {
      <app-listing-card
        [listing]="listing"
        [minorUnit]="minorUnit()"
        [fuelLabel]="fuel(listing)"
        [gearboxLabel]="gearbox(listing)"
      >
        @if (drop(); as fall) {
          <span cardBadge class="drop" data-badge="price-drop">
            <app-icon name="trending-down" [size]="13" [strokeWidth]="2.5" />
            Prix en baisse
            <span class="visually-hidden">, {{ money(fall.was) }} quand vous l’avez gardée</span>
          </span>
        }
      </app-listing-card>
    } @else {
      <!-- Kept by an earlier version, id alone, and not answered yet. -->
      <div class="pending" aria-busy="true"><span class="meta">Chargement…</span></div>
    }
  `,
  styles: `
    :host {
      display: block;
      height: 100%;
    }

    .drop {
      display: inline-flex;
      align-items: center;
      gap: var(--s-1);
      padding: var(--s-0) var(--s-2);
      border-radius: var(--r-pill);
      background: var(--c-success);
      color: #fff;
      font-size: var(--t-xs);
      font-weight: var(--fw-bold);
      line-height: 1.6;
    }

    .gone,
    .pending {
      height: 100%;
      border: var(--divider);
      border-radius: var(--r-xl);
      background: var(--c-surface);
      overflow: hidden;
    }

    .pending {
      display: grid;
      place-items: center;
      min-height: 12rem;
    }

    .gone {
      display: flex;
      flex-direction: column;
    }

    .gone__photo {
      display: grid;
      place-items: center;
      aspect-ratio: 4 / 3;
      background: var(--c-surface-sunk);
      color: var(--c-ink-faint);

      img {
        width: 100%;
        height: 100%;
        object-fit: cover;
        filter: grayscale(1);
        opacity: 0.55;
      }
    }

    .gone__body {
      display: flex;
      flex: 1;
      flex-direction: column;
      align-items: flex-start;
      gap: var(--s-1);
      padding: var(--s-4);
    }

    .gone__tag {
      padding: var(--s-0) var(--s-2);
      border-radius: var(--r-pill);
      background: var(--c-surface-sunk);
      color: var(--c-ink);
      font-size: var(--t-xs);
      font-weight: var(--fw-bold);
    }

    .gone__title {
      margin: 0;
      color: var(--c-ink-soft);
      font-size: var(--t-lg);
      font-family: var(--font-display);
      font-weight: var(--fw-heavy);
      line-height: var(--lh-tight);
    }

    .gone__subtitle,
    .gone__why {
      margin: 0;
      color: var(--c-ink-soft);
      font-size: var(--t-sm);
    }

    .gone__remove {
      gap: var(--s-1);
      margin-top: auto;
    }
  `,
})
export class FavouriteEntry {
  private readonly favourites = inject(Favourites);
  private readonly live = inject(LiveListings);
  private readonly reference = inject(ReferenceStore);

  readonly favourite = input.required<Favourite>();

  private readonly now = computed(() => this.live.of(this.favourite().id)());
  protected readonly gone = computed(() => this.now().kind === 'gone');

  /** As it is now, or as it was saved. */
  protected readonly shown = computed<PublicListingSummary | null>(() => {
    const now = this.now();
    return now.kind === 'live' ? now.summary : this.favourite().listing;
  });

  protected readonly drop = computed(() => {
    const now = this.now();
    if (now.kind !== 'live') {
      return null;
    }
    const favourite = this.favourite();
    const kept =
      favourite.listing ??
      (favourite.savedPrice
        ? { priceAmount: favourite.savedPrice.amount, currencyCode: favourite.savedPrice.currency }
        : null);
    return priceDrop(kept, now.summary, this.minorUnit());
  });

  private readonly headline = computed(() => {
    const kept = this.favourite().listing;
    return kept ? headlineOf(kept) : { title: 'Annonce retirée', subtitle: null };
  });
  protected readonly title = computed(() => this.headline().title || 'Annonce');
  protected readonly subtitle = computed(() => this.headline().subtitle);
  protected readonly cover = computed(() => {
    const image = this.favourite().listing?.coverImage ?? {};
    return image['CARD']?.url ?? image['THUMBNAIL']?.url ?? null;
  });

  private readonly minorUnits = toSignal(this.reference.minorUnits(), {
    initialValue: {} as Readonly<Record<string, number>>,
  });
  protected readonly minorUnit = computed(
    () => this.minorUnits()[this.shown()?.currencyCode ?? ''] ?? DEFAULT_MINOR_UNIT,
  );

  protected fuel(listing: PublicListingSummary): string {
    return labelOf(FUEL_LABELS, listing.fuelType);
  }

  protected gearbox(listing: PublicListingSummary): string {
    return labelOf(GEARBOX_LABELS, listing.gearbox);
  }

  protected money(amount: number): string {
    return formatPrice(amount, this.shown()?.currencyCode ?? 'EUR', this.minorUnit());
  }

  protected remove(): void {
    this.favourites.remove(this.favourite().id);
  }
}

/**
 * « Mes favoris »: the listings marked with the heart in this browser, most recently saved first,
 * with the shared card. Kept on the device, and on the account once signed in where the server
 * offers it (AccountFavourites); the page says which, so nobody expects to find them elsewhere.
 */
@Component({
  selector: 'app-favourites-page',
  imports: [FavouriteEntry, RouterLink, Icon, PriceDropEmailSetting],
  providers: [LiveListings],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack favs">
      <header class="favs__head">
        <p class="eyebrow">
          {{ synced() ? 'Enregistrés sur votre compte' : 'Gardés dans ce navigateur' }}
        </p>
        <h1 class="page-title">Mes favoris</h1>
        @if (total() > 0) {
          <p class="lede" data-count>
            {{ countWords()
            }}{{ synced() ? ', sur tous vos appareils.' : ', sur cet appareil seulement.' }}
          </p>
        }
        @if (notice(); as notice) {
          <p class="favs__notice" role="status" data-sync-notice>
            <app-icon name="check" [size]="16" />
            <span>{{ notice }}</span>
          </p>
          <app-price-drop-email-setting />
        }
      </header>

      @if (total() === 0) {
        <section class="empty" data-empty>
          <span class="empty__icon" aria-hidden="true"
            ><app-icon name="heart" [size]="28" [strokeWidth]="2"
          /></span>
          <h2 class="empty__title">Aucun favori pour l’instant</h2>
          <p class="empty__text">
            Touchez le cœur d’une annonce pour la retrouver ici. Vos favoris sont gardés dans ce
            navigateur.
          </p>
          <a class="btn btn--primary" routerLink="/recherche">
            <app-icon name="search" [size]="18" />
            <span>Rechercher une voiture</span>
          </a>
        </section>
      } @else {
        <ul class="favs__grid" role="list">
          @for (favourite of visible(); track favourite.id) {
            <li><app-favourite-entry [favourite]="favourite" /></li>
          }
        </ul>
        @if (total() > visible().length) {
          <div class="favs__more">
            <button class="btn btn--quiet" type="button" data-more (click)="more()">
              Afficher plus ({{ total() - visible().length }})
            </button>
          </div>
        }
      }
    </div>
  `,
  styles: `
    @use '../../../styles/tokens' as t;

    .favs__head {
      display: flex;
      flex-direction: column;
      gap: var(--s-1);

      .lede {
        margin: 0;
      }
    }

    .favs__notice {
      display: flex;
      align-items: center;
      gap: var(--s-2);
      margin: 0;
      color: var(--c-ink-soft);
      font-size: var(--t-sm);
    }

    .favs__grid {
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

    .favs__more {
      display: flex;
      justify-content: center;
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
export class FavouritesPage {
  private readonly favourites = inject(Favourites);
  private readonly account = inject(AccountFavourites);

  protected readonly synced = this.account.synced;
  protected readonly notice = this.account.notice;

  private readonly shownCount = signal(FAVOURITES_PAGE);

  protected readonly total = computed(() => this.favourites.entries().length);
  protected readonly visible = computed(() =>
    this.favourites.entries().slice(0, this.shownCount()),
  );
  protected readonly countWords = computed(() =>
    countFr(this.total(), 'annonce gardée', 'annonces gardées'),
  );

  protected more(): void {
    this.shownCount.update((count) => count + FAVOURITES_PAGE);
  }
}
