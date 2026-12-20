import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import { MarketTrendsService } from '../../core/api';
import { NBSP, formatIntegerFr } from '../../shared/format/number';
import { Icon } from '../../shared/ui/icon';
import { MARKET_PATH, MARKET_WORDS, frenchDate, listingsCount, shareLabel } from '../market/market';

/**
 * The home page's « Tendances du marché » card, beside La Cote's: the title and the way in, and a
 * glimpse of what is behind it from the market overview — how many listings it reads, the most
 * common fuel, and the first three fuels' shares. Rendered only when the server has the feature
 * on (the home page asks {@link MarketAvailability} first); while the overview loads, or if it
 * fails, the card is its title and its link, as before.
 */
@Component({
  selector: 'app-home-market-card',
  imports: [RouterLink, Icon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <span class="home-card__icon"><app-icon name="chart-column" [size]="22" /></span>
    <p class="eyebrow">Tendances du marché</p>
    <h2 id="market-title" class="home-card__title">{{ words.homeTitle }}</h2>
    <p class="home-card__body">{{ words.homeBody }}</p>

    @if (glimpse(); as g) {
      <dl class="glimpse" data-market-figures>
        <div>
          <dt>Annonces analysées</dt>
          <dd>{{ g.count }}</dd>
        </div>
        @if (g.topFuel) {
          <div>
            <dt>Énergie la plus proposée</dt>
            <dd>{{ g.topFuel }}</dd>
          </div>
        }
      </dl>
      @if (g.fuels.length) {
        <!-- The first three fuels: the name and its share on a line, the bar under it. -->
        <ul class="glimpse__bars" role="list" aria-label="Annonces par énergie">
          @for (fuel of g.fuels; track fuel.label) {
            <li>
              <span class="glimpse__bar-text">
                <span>{{ fuel.label }}</span>&ngsp;<span class="glimpse__bar-value">{{
                  fuel.value
                }}</span>
              </span>
              <span class="glimpse__track" aria-hidden="true"
                ><span class="glimpse__fill" [style.width.%]="fuel.width"></span
              ></span>
            </li>
          }
        </ul>
      }
      <p class="glimpse__source">Chiffres du {{ g.date }}, annonces en ligne sur AutoX.</p>
    }

    <a class="section-head__more glimpse__more" [routerLink]="path">
      Voir les tendances <app-icon name="arrow-right" [size]="16" />
    </a>
  `,
  styles: `
    // The home page's card frame (.home-card) is the page's; what is inside it is this card's.
    :host {
      display: flex;
      flex-direction: column;
      align-items: stretch;
      gap: var(--s-2);
    }

    .home-card__icon {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      align-self: flex-start;
      width: 44px;
      height: 44px;
      margin-bottom: var(--s-1);
      border-radius: var(--r-pill);
      background: var(--c-accent-soft);
      color: var(--c-accent);
    }

    .home-card__title {
      margin: 0;
      font-size: var(--t-xl);
      font-family: var(--font-display);
      font-weight: var(--fw-heavy);
      letter-spacing: var(--ls-display);
      line-height: var(--lh-tight);
    }

    .home-card__body {
      margin: 0;
      color: var(--c-ink-soft);
    }

    .glimpse {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: var(--s-3);
      margin: var(--s-2) 0 0;

      div {
        padding: var(--s-3);
        border-radius: var(--r-lg);
        background: var(--c-surface-sunk);
      }

      dt {
        color: var(--c-ink-soft);
        font-size: var(--t-xs);
      }

      dd {
        margin: 0;
        font-size: var(--t-lg);
        font-family: var(--font-display);
        font-weight: var(--fw-heavy);
        font-variant-numeric: tabular-nums;
      }
    }

    .glimpse__bars {
      display: grid;
      gap: var(--s-2);
      margin: var(--s-1) 0 0;
      padding: 0;
      list-style: none;
      font-size: var(--t-sm);
    }

    .glimpse__bar-text {
      display: flex;
      justify-content: space-between;
      gap: var(--s-2);
    }

    .glimpse__bar-value {
      color: var(--c-ink-soft);
      font-variant-numeric: tabular-nums;
    }

    .glimpse__track {
      display: block;
      height: 0.5rem;
      margin-top: var(--s-1);
      border-radius: var(--r-pill);
      background: var(--c-surface-sunk);
      overflow: hidden;
    }

    .glimpse__fill {
      display: block;
      height: 100%;
      border-radius: inherit;
      background: var(--c-accent);
    }

    .glimpse__source {
      color: var(--c-ink-faint);
      font-size: var(--t-xs);
    }

    .glimpse__more {
      align-self: flex-start;
      margin-top: auto;
    }
  `,
})
export class HomeMarketCard {
  private readonly api = inject(MarketTrendsService);

  protected readonly words = MARKET_WORDS;
  protected readonly path = MARKET_PATH;

  private readonly overview = rxResource({ stream: () => this.api.marketOverview() });

  protected readonly glimpse = computed(() => {
    const overview = this.overview.hasValue() ? this.overview.value() : undefined;
    if (!overview || overview.listingCount === 0) {
      return null;
    }
    const fuels = overview.fuels.filter((share) => share.code !== 'OTHER');
    const total = overview.fuels.reduce((sum, share) => sum + share.count, 0) || 1;
    const most = Math.max(...overview.fuels.map((share) => share.count), 1);
    return {
      count: formatIntegerFr(overview.listingCount),
      topFuel: fuels.length ? shareLabel(fuels[0], 'fuel') : null,
      fuels: overview.fuels.slice(0, 3).map((share) => ({
        label: shareLabel(share, 'fuel'),
        // Of every listing, not of these three; the count alone when the sample is too small for shares.
        value: overview.sharesShown
          ? `${Math.round((share.count / total) * 100)}${NBSP}%`
          : listingsCount(share.count),
        width: (share.count / most) * 100,
      })),
      date: frenchDate(overview.generatedAt),
    };
  });
}
