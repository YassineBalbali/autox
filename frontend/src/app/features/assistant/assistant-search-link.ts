import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { Params, RouterLink } from '@angular/router';
import { catchError, combineLatest, map, of, switchMap } from 'rxjs';

import { AssistantSearchLink, Make, Model, SearchSort } from '../../core/api';
import { DEFAULT_MINOR_UNIT, ReferenceStore } from '../../core/reference/reference.store';
import { Icon } from '../../shared/ui/icon';
import { SEARCH_PATH } from '../search/legacy-search-redirect';
import { PRICE_FILTER_CURRENCY } from '../search/search-resolver';
import { toQueryParams } from '../search/search-query';
import { queryFromCriteria } from '../search/smart-search';
import { WORDS, fill } from './assistant.fr';

/**
 * « Voir les N résultats »: the search the answer ran, opened on the ordinary results page with the
 * criteria the server validated, as the smart search hands them over. The makes and models come
 * from the reference store, which the results page reads too.
 */
@Component({
  selector: 'app-assistant-search-link',
  imports: [RouterLink, Icon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (params(); as query) {
      <a class="link" [routerLink]="path" [queryParams]="query">
        {{ label() }}
        <app-icon name="arrow-right" [size]="16" />
      </a>
    }
  `,
  styles: `
    .link {
      display: inline-flex;
      align-items: center;
      gap: var(--s-1);
      min-height: 44px;
      font-weight: var(--fw-bold);
    }
  `,
})
export class AssistantSearchLinkView {
  readonly search = input.required<AssistantSearchLink>();

  private readonly reference = inject(ReferenceStore);
  protected readonly path = SEARCH_PATH;

  protected readonly label = computed(() => {
    const { count = 0, capped = false } = this.search();
    if (capped) {
      return fill(WORDS.seeResultsCapped, { count: String(count) });
    }
    return count === 1 ? WORDS.seeResult : fill(WORDS.seeResults, { count: String(count) });
  });

  protected readonly params = toSignal(
    toObservable(this.search).pipe(
      switchMap((search) => {
        const criteria = search.criteria ?? {};
        const models$ = criteria.makeId
          ? this.reference.models(criteria.makeId).pipe(catchError(() => of([] as Model[])))
          : of([] as Model[]);
        return combineLatest([
          this.reference.makes().pipe(catchError(() => of([] as Make[]))),
          models$,
          this.reference.minorUnits().pipe(catchError(() => of({} as Record<string, number>))),
        ]).pipe(
          map(([makes, models, units]): Params => {
            const query = queryFromCriteria(
              criteria,
              makes,
              models,
              units[PRICE_FILTER_CURRENCY] ?? DEFAULT_MINOR_UNIT,
            );
            return toQueryParams({ ...query, sort: search.sort ?? query.sort ?? SearchSort.NEWEST });
          }),
        );
      }),
    ),
    { initialValue: null },
  );
}
