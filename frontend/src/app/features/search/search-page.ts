import { Location } from '@angular/common';
import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed, toObservable, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { combineLatest, distinctUntilChanged, map, switchMap } from 'rxjs';

import { OfferType, PublicListingSummary, ResultCount, SearchSort } from '../../core/api';
import { DEFAULT_MINOR_UNIT, ReferenceStore } from '../../core/reference/reference.store';
import { PHONE, mediaQuery } from '../../core/ui/media';
import { formatIntegerFr } from '../../shared/format/number';
import { ListingCard } from '../../shared/listing/listing-card';
import { ListingRow } from '../../shared/listing/listing-row';
import { Alert } from '../../shared/ui/alert';
import { Icon } from '../../shared/ui/icon';
import { ActiveFilters } from './active-filters';
import { CreateAlert } from './create-alert';
import { InterpretationNote } from './interpretation-note';
import { Interpretation, readInterpretation } from './smart-search';
import { CREDIT_MENTION } from '../../shared/listing/leasing.fr';
import { OfferSwitch } from './offer-switch';
import { FUEL_LABELS, GEARBOX_LABELS, LEASING_SORT_OPTIONS, SORT_OPTIONS, labelOf } from '../../shared/listing/labels.fr';
import { SearchBar } from './search-bar';
import { SearchFilters } from './search-filters';
import { isLeasing, switchOffer,
  SearchQuery,
  activeFilterCount,
  parseQuery,
  toQueryParams,
  withoutFilters,
} from './search-query';
import { RecentSearches } from './recent-searches';
import { ResultsSkeleton } from './results-skeleton';
import { SearchResolver } from './search-resolver';
import { SearchMemory } from './search-memory';
import { SearchResultsStore } from './search-results.store';
import { ResultsView, ViewPreference } from './view-preference';
import { ViewToggle } from './view-toggle';

/**
 * The search screen, at `/recherche`.
 *
 * <p>The flow is one direction, round a loop:
 *
 * <pre>
 *   URL  →  SearchQuery  →  API criteria  →  results
 *    ↑                                          |
 *    └──── navigate ←── a filter or the sort ───┘
 * </pre>
 *
 * <p>Nothing on the page changes the results directly. A filter change navigates; the new
 * URL is parsed; the parsed query drives the search. Because the URL is the only state,
 * a link reproduces the search exactly, the back button steps back through the filters,
 * and the sidebar cannot show one thing while the list shows another.
 *
 * <p>Three controls feed that loop, each suited to a different moment. The search bar
 * composes a search and applies it on submit; the sidebar refines the list and applies
 * each change at once; the chips between them show what is applied and remove it. All
 * three only ever navigate.
 *
 * <p>On a phone the same three, rearranged: the bar keeps only its text field, the
 * sidebar becomes a full-screen sheet opened from a sticky bar that also holds the sort,
 * and the chips scroll sideways in one row. Nothing about the loop changes.
 *
 * <p>The same page is a dealer's listings, on their page at `/professionnels/<slug>`: given a
 * `sellerId`, every search it makes has that one criterion more, and everything else — the
 * filters, the chips, the sort, sale or leasing, the URL as the only state — is this page's. What
 * it leaves out there: the alert, which would not keep the seller, the description note, and the
 * page heading, which is the dealer's name.
 *
 * <p>The cursor is deliberately <em>not</em> in the URL. "Voir plus" extends the list in
 * place; putting the cursor in the address would make a shared link open on page three of
 * a list whose first two pages the recipient never saw.
 */
@Component({
  selector: 'app-search-page',
  imports: [
    NgTemplateOutlet,
    OfferSwitch,
    SearchBar,
    ActiveFilters,
    CreateAlert,
    InterpretationNote,
    SearchFilters,
    ViewToggle,
    ListingRow,
    ListingCard,
    ResultsSkeleton,
    Alert,
    Icon,
    RouterLink,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './search-page.html',
  styleUrl: './search-page.scss',
})
export class SearchPage {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly reference = inject(ReferenceStore);
  protected readonly results = inject(SearchResultsStore);
  private readonly preference = inject(ViewPreference);
  private readonly memory = inject(SearchMemory);
  private readonly resolver = inject(SearchResolver);
  private readonly recent = inject(RecentSearches);

  /** One seller's listings only: a dealer's page. Null is the whole site. */
  readonly sellerId = input<string | null>(null);
  // Not `!== null`: the router binds an absent parameter as undefined, which made every public
  // results page look like a dealer's (no alert, an h2 title) until December 2026.
  protected readonly scoped = computed(() => this.sellerId() != null);

  /**
   * True when this page was reached by going back or forward in history.
   *
   * <p>Read once, while the navigation that created the page is still the current one.
   * It decides whether the first search may reuse what the store already holds: yes when
   * the visitor is returning to a list they left, no for any fresh arrival. See
   * {@link SearchResultsStore.restore}.
   */
  private returning = this.router.getCurrentNavigation()?.trigger === 'popstate';

  /**
   * The description this search came from, when it came from the home page's natural-language
   * search: shown above the chips with what was not understood. From the navigation's state,
   * or the history entry's on a reload or a return — never from the URL, which holds filters.
   *
   * <p>Kept while the visitor refines with chips and the sidebar, since what it says stays
   * true; dropped when they type a new search or clear everything, since then it no longer is.
   */
  protected readonly interpretation = signal<Interpretation | null>(
    readInterpretation(this.router.getCurrentNavigation()?.extras.state ?? inject(Location).getState()),
  );

  /**
   * List or grid. A per-visitor preference rather than part of the search, so it comes
   * from {@link ViewPreference} and not from the URL: see that class for why.
   */
  protected readonly view = this.preference.view;

  /**
   * What is shown: the preference, except on a phone, where a result is always a row —
   * the compact one, four or five to a screen. The preference is kept, not overwritten, so
   * the same visitor on a laptop still gets their grid.
   */
  private readonly phone = mediaQuery(PHONE, false);
  protected readonly shownView = computed<ResultsView>(() => (this.phone() ? 'grille' : this.view()));

  private readonly filters = viewChild.required(SearchFilters);

  /** Whether the filter sheet is open, for the sticky bar's button. */
  protected readonly filtersOpen = computed(() => this.filters().sheetOpen());

  /**
   * The number on the sticky bar's "Filtres" button: what the sheet holds. The free text
   * is not counted — it is in the search bar right above, not in the sheet.
   */
  protected readonly sheetCount = computed(() => activeFilterCount({ ...this.query(), text: null }));

  protected readonly leasing = computed(() => isLeasing(this.query()));
  protected readonly sortOptions = computed(() => (this.leasing() ? LEASING_SORT_OPTIONS : SORT_OPTIONS));
  protected readonly creditMention = CREDIT_MENTION;

  private readonly query$ = this.route.queryParamMap.pipe(map(parseQuery));

  protected readonly query = toSignal(this.query$, {
    initialValue: parseQuery(this.route.snapshot.queryParamMap),
  });

  private readonly minorUnits = toSignal(this.reference.minorUnits(), {
    initialValue: {} as Readonly<Record<string, number>>,
  });

  protected readonly hasFilters = computed(() => activeFilterCount(this.query()) > 0);

  /** "22 annonces", "Plus de 10 000 annonces", or nothing while the count is unknown. */
  protected readonly countText = computed(() => countLabel(this.results.count()));

  /** "Annonces 1 à 24 sur 60", growing as "Voir plus" extends the list. */
  protected readonly rangeText = computed(() =>
    this.results.status() === 'ready'
      ? rangeLabel(this.results.items().length, this.results.count())
      : null,
  );

  constructor() {
    // With the seller: an input, so known only once the page is in place, and part of the search.
    combineLatest([this.query$, toObservable(this.sellerId)])
      .pipe(
        // Angular emits the param map again for navigations that did not change it. One
        // search per distinct query, compared by the canonical form of its URL.
        distinctUntilChanged(([a, sellerA], [b, sellerB]) => canonical(a) === canonical(b) && sellerA === sellerB),
        // switchMap: a query that arrives while the previous one is still resolving its
        // make against the catalogue replaces it, rather than racing it.
        switchMap(([query, seller]) =>
          this.resolver.criteria(query).pipe(
            map((criteria) => ({ query, seller, criteria: seller ? { ...criteria, sellerId: seller } : criteria })),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe(({ query, seller, criteria }) => {
        const sort = query.sort;
        // So a listing opened from here knows which search to lead back to.
        this.memory.remember(this.router.url);
        // And so the home page can offer it again. Ignores a search with no filters, and a
        // dealer's page: offered again without the dealer, it would be another search.
        if (!seller) {
          this.recent.record(query);
        }

        if (this.returning) {
          // Only the search the page arrived with. Every later one on this page is a
          // change the visitor made, and is always asked of the API.
          this.returning = false;
          this.results.restore(criteria, sort);
        } else {
          this.results.search(criteria, sort);
        }
      });

    inject(DestroyRef).onDestroy(() => this.results.release());
  }

  /** A search typed in the bar replaces the one described on the home page. */
  protected searchFromBar(patch: Partial<SearchQuery>): void {
    this.interpretation.set(null);
    this.applyFilters(patch);
  }

  protected setOffer(offer: OfferType): void {
    this.interpretation.set(null);
    this.navigate(switchOffer(this.query(), offer));
  }

  protected applyFilters(patch: Partial<SearchQuery>): void {
    this.navigate({ ...this.query(), ...patch });
  }

  protected clearFilters(): void {
    this.interpretation.set(null);
    this.navigate(withoutFilters(this.query()));
  }

  protected openFilters(): void {
    this.filters().openSheet();
  }

  protected setView(view: ResultsView): void {
    this.preference.set(view);
  }

  protected setSort(event: Event): void {
    const sort = (event.target as HTMLSelectElement).value as SearchSort;
    this.navigate({ ...this.query(), sort });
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

  /**
   * Replaces the whole query string with the canonical form of a query.
   *
   * <p>Replaced, not merged: a cleared filter has to disappear from the address, and
   * merging would leave it behind. A real navigation rather than `replaceUrl`, so each
   * filter change is a history entry and the back button undoes exactly one of them —
   * except while the phone's filter sheet is open, where each change replaces the last:
   * one visit to the sheet is one step back, and Back itself only closes the sheet.
   */
  private navigate(query: SearchQuery): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: toQueryParams(query),
      replaceUrl: this.filters().sheetOpen(),
    });
  }

}

function canonical(query: SearchQuery): string {
  return JSON.stringify(toQueryParams(query));
}

/**
 * The heading above the list.
 *
 * <p>French agrees the noun with the number from two upward, so zero and one are
 * singular: "0 annonce", "1 annonce", "2 annonces".
 */
export function countLabel(count: ResultCount | null): string | null {
  if (count === null || typeof count.count !== 'number') {
    return null;
  }
  if (count.capped) {
    return `Plus de ${formatIntegerFr(count.count)} annonces`;
  }
  return `${formatIntegerFr(count.count)} ${count.count < 2 ? 'annonce' : 'annonces'}`;
}

/**
 * Which results are on the page, out of how many: "Annonces 1 à 24 sur 60".
 *
 * <p>The list is extended in place rather than paged, so it always starts at 1 and ends at
 * however many are loaded. The total is left off while it is unknown — the count is asked
 * separately and may be late or fail — rather than shown as a guess. A capped count says
 * so: "sur plus de 10 000".
 */
export function rangeLabel(shown: number, count: ResultCount | null): string | null {
  if (shown < 1) {
    return null;
  }
  const range = shown === 1 ? 'Annonce 1' : `Annonces 1 à ${formatIntegerFr(shown)}`;
  if (count === null || typeof count.count !== 'number') {
    return range;
  }
  const total = formatIntegerFr(count.count);
  return count.capped ? `${range} sur plus de ${total}` : `${range} sur ${total}`;
}
