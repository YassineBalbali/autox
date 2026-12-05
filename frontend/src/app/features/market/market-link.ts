import {
  ChangeDetectionStrategy,
  Component,
  Injectable,
  computed,
  inject,
  input,
} from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { catchError, filter, of, shareReplay, switchMap, take } from 'rxjs';

import { MarketModel, MarketTrendsService } from '../../core/api';
import { fill } from '../../shared/forms/validation';
import { Icon } from '../../shared/ui/icon';
import { MARKET_PATH, MARKET_WORDS, MarketAvailability, marketParams } from './market';

/** The models with a trends page, asked once per page load and only when the feature is on. */
@Injectable({ providedIn: 'root' })
export class MarketModels {
  private readonly api = inject(MarketTrendsService);
  private readonly availability = inject(MarketAvailability);

  readonly models = toSignal(
    toObservable(this.availability.available).pipe(
      filter(Boolean),
      take(1),
      switchMap(() => this.api.marketModels().pipe(catchError(() => of([] as MarketModel[])))),
      shareReplay({ bufferSize: 1, refCount: false }),
    ),
    { initialValue: [] as MarketModel[] },
  );
}

/**
 * « Les prix des Peugeot 208 sur AutoX »: a link to a model's trends, shown only when the feature
 * is on and the model has a page, so it never leads to « pas assez d'annonces ». From a listing,
 * it carries the price, which the spread then marks.
 */
@Component({
  selector: 'app-market-link',
  imports: [RouterLink, Icon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (model(); as model) {
      <a class="market-link" [routerLink]="path" [queryParams]="params()" data-market-link>
        <app-icon name="chart-column" [size]="16" />
        {{ label() }}
      </a>
    }
  `,
  styles: `
    .market-link {
      display: inline-flex;
      align-items: center;
      gap: var(--s-1);
      min-height: 44px;
      color: var(--c-accent-strong);
      font-size: var(--t-sm);
      font-weight: var(--fw-bold);
    }
  `,
})
export class MarketLink {
  private readonly models = inject(MarketModels);

  readonly modelId = input<string | null | undefined>();
  /** The listing's price, in cents; absent on La Cote. */
  readonly priceAmount = input<number | null | undefined>();
  /** The words to use; the listing's by default. */
  readonly text = input<string | null>(null);

  protected readonly path = MARKET_PATH;

  protected readonly model = computed(() => {
    const id = this.modelId();
    return id ? (this.models.models().find((model) => model.modelId === id) ?? null) : null;
  });

  protected readonly params = computed(() => {
    const amount = this.priceAmount();
    return marketParams(this.modelId()!, amount ? amount / 100 : null);
  });

  protected readonly label = computed(() => {
    const model = this.model();
    return (
      this.text() ??
      (model ? fill(MARKET_WORDS.listingLink, { model: `${model.make} ${model.model}` }) : '')
    );
  });
}
