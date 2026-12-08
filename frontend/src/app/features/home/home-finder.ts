import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { catchError, debounceTime, map, merge, of, skip, startWith, switchMap, take } from 'rxjs';

import { BodyType, FuelType, Make, Model, OfferType, ResultCount, VehicleCondition } from '../../core/api';
import { ReferenceStore } from '../../core/reference/reference.store';
import { formatIntegerFr } from '../../shared/format/number';
import { FUEL_LABELS } from '../../shared/listing/labels.fr';
import { BodySilhouette } from '../../shared/ui/body-silhouette';
import { Icon } from '../../shared/ui/icon';
import { SEARCH_PATH } from '../search/legacy-search-redirect';
import { EMPTY_QUERY, SearchQuery, toQueryParams } from '../search/search-query';
import { SearchResolver } from '../search/search-resolver';
import { CATEGORIES, PRICE_MAX_OPTIONS } from './home-shortcuts';

/** The form as typed — strings, because that is what form controls hold. */
interface Draft {
  readonly make: string;
  readonly model: string;
  readonly priceMax: string;
  readonly postalCode: string;
  readonly monthlyMax: string;
  readonly offer: OfferType;
  /** The « Neuf » tab: a sale of new cars. */
  readonly brandNew: boolean;
  readonly body: string;
  readonly mileageMax: string;
  readonly yearMin: string;
  readonly fuel: string;
}

const EMPTY_DRAFT: Draft = {
  make: '',
  model: '',
  priceMax: '',
  postalCode: '',
  monthlyMax: '',
  offer: OfferType.SALE,
  brandNew: false,
  body: '',
  mileageMax: '',
  yearMin: '',
  fuel: '',
};

const MILEAGE_MAX_OPTIONS = [20_000, 50_000, 100_000, 150_000] as const;

/** The fuels most cars on sale use, in the order a buyer looks for them; the rest are in the filters. */
const FUELS: readonly FuelType[] = [
  FuelType.PETROL,
  FuelType.DIESEL,
  FuelType.HYBRID_PETROL,
  FuelType.PLUGIN_HYBRID,
  FuelType.ELECTRIC,
  FuelType.LPG,
];

/** The monthly budgets to choose from when the visitor is looking to lease. */
const MONTHLY_MAX_OPTIONS = [200, 300, 400, 500, 700] as const;

/**
 * The home page's search card: make, model, budget and postal code, and a button that
 * says how many listings that is.
 *
 * <p>The form is a draft, not a search: nothing navigates until it is submitted, and then
 * it goes to `/recherche` with the same query string a hand-typed link would have. The
 * count on the button follows the draft, so the visitor sees "Rechercher (9)" before
 * committing — and a form that would find nothing says so before the click.
 *
 * <p>The "Neuf" page uses the same card with a {@link preset}: `condition` new, so the count,
 * the button and "Plus de critères" all name the new-car search, and without the offer tabs.
 */
@Component({
  selector: 'app-home-finder',
  imports: [RouterLink, Icon, BodySilhouette],
  templateUrl: './home-finder.html',
  styleUrl: './home-finder.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HomeFinder {
  private readonly reference = inject(ReferenceStore);
  private readonly resolver = inject(SearchResolver);
  private readonly router = inject(Router);

  protected readonly searchPath = SEARCH_PATH;
  protected readonly priceOptions = PRICE_MAX_OPTIONS;
  protected readonly monthlyOptions = MONTHLY_MAX_OPTIONS;
  protected readonly saleOffer = OfferType.SALE;
  protected readonly leasingOffer = OfferType.LEASING;
  protected readonly leasing = computed(() => this.draft().offer === OfferType.LEASING);
  protected readonly brandNew = computed(() => this.draft().brandNew);
  protected readonly mileageOptions = MILEAGE_MAX_OPTIONS;
  protected readonly fuelOptions = FUELS.map((fuel) => ({ value: fuel, label: FUEL_LABELS[fuel] }));
  protected readonly categories = CATEGORIES.map((category) => ({
    id: category.id,
    label: category.label,
    silhouette: category.silhouette,
    body: category.query.body[0] as BodyType,
  }));
  /** The last fifteen years of first registration, newest first. */
  protected readonly yearOptions = Array.from({ length: 15 }, (_, i) => new Date().getFullYear() - 1 - i);

  /** Filters the form does not show and every search it makes carries, such as "neuf". */
  readonly preset = input<Partial<SearchQuery>>({});
  /** Acheter, Louer, Vendre above the fields. Off where the page already says which. */
  readonly offerTabs = input(true);

  protected readonly draft = signal<Draft>(EMPTY_DRAFT);

  /** Makes with a slug — the only ones a link can name. Alphabetical, as a list to scan. */
  protected readonly makes = toSignal(
    this.reference.makes().pipe(
      map((makes) => makes.filter(hasSlug).sort(byName)),
      catchError(() => of([] as Make[])),
    ),
    { initialValue: [] as Make[] },
  );

  private readonly chosenMake = computed(
    () => this.makes().find((make) => make.slug === this.draft().make) ?? null,
  );

  /** The chosen make's models, fetched when the make changes; empty until one is chosen. */
  protected readonly models = toSignal(
    toObservable(this.chosenMake).pipe(
      switchMap((make) =>
        make?.id
          ? this.reference.models(make.id).pipe(
              map((models) => models.filter(hasSlug)),
              catchError(() => of([] as Model[])),
            )
          : of([] as Model[]),
      ),
    ),
    { initialValue: [] as Model[] },
  );

  /** The search the form describes right now. */
  private readonly query = computed<SearchQuery>(() => {
    const draft = this.draft();
    const make = draft.make || null;
    return {
      ...EMPTY_QUERY,
      ...this.preset(),
      make,
      model: make ? draft.model || null : null,
      offer: draft.offer,
      priceMax: draft.offer === OfferType.SALE && draft.priceMax ? Number(draft.priceMax) : null,
      monthlyMax: draft.offer === OfferType.LEASING && draft.monthlyMax ? Number(draft.monthlyMax) : null,
      location: draft.postalCode || null,
      ...(draft.brandNew ? { condition: [VehicleCondition.NEW] } : {}),
      ...(draft.body ? { body: [draft.body as BodyType] } : {}),
      ...(draft.fuel ? { fuel: [draft.fuel as FuelType] } : {}),
      ...(draft.mileageMax && !draft.brandNew ? { mileageMax: Number(draft.mileageMax) } : {}),
      ...(draft.yearMin && !draft.brandNew ? { yearMin: Number(draft.yearMin) } : {}),
    };
  });

  protected readonly queryParams = computed(() => toQueryParams(this.query()));

  private readonly query$ = toObservable(this.query);

  /**
   * The count on the button, following the form. The first is asked at once — the page
   * has only just arrived, and nothing is being typed. Every later one is debounced, so
   * typing a postal code asks once when the typing stops rather than once per key.
   * switchMap, so an answer to an older form never overwrites a newer one.
   */
  private readonly count = toSignal(
    merge(this.query$.pipe(take(1)), this.query$.pipe(skip(1), debounceTime(250))).pipe(
      switchMap((query) => this.resolver.count(query).pipe(startWith(undefined))),
    ),
    { initialValue: undefined as ResultCount | null | undefined },
  );

  protected readonly searchLabel = computed(() => {
    const count = this.count();
    if (!count || typeof count.count !== 'number') {
      return 'Rechercher';
    }
    return `Rechercher (${count.capped ? '+' : ''}${formatIntegerFr(count.count)})`;
  });

  protected setOffer(offer: OfferType): void {
    this.draft.update((draft) => ({ ...draft, offer, brandNew: false, priceMax: '', monthlyMax: '' }));
  }

  /** The « Neuf » tab: new cars for sale, so no mileage or year to choose. */
  protected setNew(): void {
    this.draft.update((draft) => ({
      ...draft,
      offer: OfferType.SALE,
      brandNew: true,
      monthlyMax: '',
      mileageMax: '',
      yearMin: '',
    }));
  }

  /** A body tile: chosen, or chosen again to clear it. */
  protected toggleBody(body: BodyType): void {
    this.draft.update((draft) => ({ ...draft, body: draft.body === body ? '' : body }));
  }

  protected formatPrice(euros: number): string {
    return `${formatIntegerFr(euros)} €`;
  }

  protected formatKm(km: number): string {
    return `${formatIntegerFr(km)} km`;
  }

  protected setField(field: keyof Draft, event: Event): void {
    const control = event.target as HTMLInputElement | HTMLSelectElement;
    this.draft.update((draft) => ({
      ...draft,
      [field]: field === 'postalCode' ? control.value.replace(/\D/g, '').slice(0, 5) : control.value,
      // A model belongs to its make: changing the make clears it.
      ...(field === 'make' ? { model: '' } : {}),
    }));
    if (field === 'postalCode') {
      // Keep the field showing what was kept, not what was typed.
      control.value = this.draft().postalCode;
    }
  }

  protected submit(event: Event): void {
    event.preventDefault();
    void this.router.navigate([SEARCH_PATH], { queryParams: this.queryParams() });
  }
}

function hasSlug<T extends { id?: string; slug?: string }>(entry: T): boolean {
  return !!entry.id && !!entry.slug;
}

function byName(a: Make, b: Make): number {
  return (a.name ?? '').localeCompare(b.name ?? '', 'fr');
}
