import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { catchError, map, of } from 'rxjs';

import { Make } from '../../core/api';
import { ReferenceStore } from '../../core/reference/reference.store';
import { Icon } from '../../shared/ui/icon';
import { SEARCH_PATH } from '../search/legacy-search-redirect';
import { RecentSearches } from '../search/recent-searches';
import { HomeHero } from './home-hero';
import { MarketAvailability } from '../market/market';
import { HomeSmartSearch } from './home-smart-search';
import { HomeMarketCard } from './home-market-card';
import { LatestListings } from './latest-listings';
import { RecentSearchCards } from './recent-search-cards';
import { ForYouRow } from './for-you-row';
import { RecentlyViewedRow } from './recently-viewed-row';

/** How many makes the selling card's chips have room for. */
const POPULAR_LIMIT = 10;

/**
 * The home page (the v1.2 refresh): a way in to the search, and to selling.
 *
 * <p>The hero's panel, the visitor's recent searches, the newest listings and the makes on the
 * selling card all lead to `/recherche` with their filters in the query string, so the page holds
 * no search state of its own and invents no filter the results page does not have. Then La Cote,
 * the market trends when the server has them, the professionals, and selling.
 */
@Component({
  selector: 'app-home-page',
  imports: [
    RouterLink,
    Icon,
    HomeHero,
    HomeSmartSearch,
    RecentSearchCards,
    ForYouRow,
    RecentlyViewedRow,
    LatestListings,
    HomeMarketCard,
  ],
  templateUrl: './home-page.html',
  styleUrl: './home-page.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HomePage {
  private readonly reference = inject(ReferenceStore);
  protected readonly recent = inject(RecentSearches);
  protected readonly market = inject(MarketAvailability);

  protected readonly searchPath = SEARCH_PATH;

  private readonly makes = toSignal(
    this.reference.makes().pipe(
      map((makes) => makes.filter((make) => !!make.id && !!make.slug)),
      catchError(() => of([] as Make[])),
    ),
    { initialValue: [] as Make[] },
  );

  /**
   * The catalogue's popular makes first, then the others, each group alphabetical, to
   * fill the rows. Popularity is the catalogue's own flag, not a count: it says which makes
   * French buyers look for, which is what a shortcut is for, and it costs no request.
   */
  protected readonly popularMakes = computed(() => {
    const makes = [...this.makes()].sort((a, b) => (a.name ?? '').localeCompare(b.name ?? '', 'fr'));
    const popular = makes.filter((make) => make.popular);
    const others = makes.filter((make) => !make.popular);
    return [...popular, ...others].slice(0, POPULAR_LIMIT);
  });

}
