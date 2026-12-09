import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import { DEFAULT_MINOR_UNIT, ReferenceStore } from '../../core/reference/reference.store';
import { COMPARISON_LIMIT, Comparison } from '../../shared/listing/comparison';
import { LiveListings } from '../../shared/listing/live-listings';
import { coverOf, headlineOf, listingLink } from '../../shared/listing/summary';
import { Icon } from '../../shared/ui/icon';
import { CREDIT_WARNING } from '../listing/financing-simulator';
import { ComparedColumn, DEFAULT_FINANCING, comparisonRows } from './comparison-rows';

/** A column's head: what the listing is, its photo, and where it goes. */
interface ColumnHead {
  readonly id: string;
  readonly title: string;
  readonly subtitle: string | null;
  readonly photo: string | null;
  readonly link: string[] | null;
  readonly state: 'live' | 'loading' | 'gone' | 'failed';
}

/**
 * « Comparer »: up to four listings side by side, one column each, the same rows for all —
 * price, the price indicator, year, mileage, fuel, gearbox, power, Crit'Air, body, city, the kind
 * of seller, and a monthly estimate with the listing page's default financing.
 *
 * <p>A table, because it is one: a screen reader announces each cell with its row and its column.
 * The best value of a row is marked — in words for a screen reader, not by colour alone — and
 * « Seulement les différences » hides the rows where every listing says the same.
 *
 * <p>On a phone, two columns fill the width and the others are a swipe away, the row names staying
 * put at the left. A listing no longer online keeps its column, marked unavailable, with the way
 * to remove it.
 */
@Component({
  selector: 'app-compare-page',
  imports: [RouterLink, Icon],
  providers: [LiveListings],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack cmp">
      <header class="cmp__head">
        <div>
          <p class="eyebrow">Gardée dans ce navigateur</p>
          <h1 class="page-title">Comparer des annonces</h1>
          @if (columns().length) {
            <p class="lede">
              {{ columns().length }} annonce{{ columns().length > 1 ? 's' : '' }} sur {{ limit }} au plus.
              @if (columns().length < 2) {
                Ajoutez-en au moins une autre avec « Comparer » sur une annonce.
              }
            </p>
          }
        </div>
        @if (columns().length) {
          <div class="cmp__tools">
            <label class="check">
              <input type="checkbox" data-differences [checked]="onlyDifferences()" (change)="onlyDifferences.set($any($event.target).checked)" />
              <span>Seulement les différences</span>
            </label>
            <button class="btn btn--quiet btn--sm" type="button" data-clear (click)="comparison.clear()">Tout retirer</button>
          </div>
        }
      </header>

      @if (!columns().length) {
        <section class="empty" data-empty>
          <span class="empty__icon" aria-hidden="true"><app-icon name="git-compare-arrows" [size]="28" [strokeWidth]="2" /></span>
          <h2 class="empty__title">Rien à comparer pour l’instant</h2>
          <p class="empty__text">
            Touchez « Comparer » sur une annonce, dans les résultats ou sur sa page, pour la mettre ici, jusqu’à {{ limit }}.
          </p>
          <a class="btn btn--primary" routerLink="/recherche">
            <app-icon name="search" [size]="18" />
            <span>Rechercher une voiture</span>
          </a>
        </section>
      } @else {
        <div class="cmp__scroller" tabindex="0" role="region" aria-label="Tableau de comparaison, défilable" [style.--cols]="columns().length">
          <table class="cmp__table">
            <caption class="visually-hidden">Comparaison de {{ columns().length }} annonces : une colonne par annonce.</caption>
            <thead>
              <tr>
                <td class="cmp__corner"></td>
                @for (head of heads(); track head.id) {
                  <th scope="col" class="cmp__col" [class.cmp__col--gone]="head.state === 'gone'" [attr.data-column]="head.id">
                    <div class="cmp__photo">
                      @if (head.photo) {
                        <img [src]="head.photo" alt="" loading="lazy" decoding="async" />
                      } @else {
                        <app-icon name="car-front" [size]="28" />
                      }
                    </div>
                    @if (head.state === 'gone') {
                      <span class="cmp__gone" data-unavailable>Annonce indisponible</span>
                    }
                    <span class="cmp__title">{{ head.title }}</span>
                    @if (head.subtitle) {
                      <span class="cmp__subtitle">{{ head.subtitle }}</span>
                    }
                    <span class="cmp__actions">
                      @if (head.link && head.state !== 'gone') {
                        <a class="btn btn--primary btn--sm" [routerLink]="head.link" data-open>
                          Voir l’annonce<span class="visually-hidden"> {{ head.title }}</span>
                        </a>
                      }
                      <button class="btn btn--quiet btn--sm cmp__remove" type="button" data-remove (click)="comparison.remove(head.id)">
                        <app-icon name="x" [size]="16" />
                        <span>Retirer</span>
                        <span class="visually-hidden"> {{ head.title }}</span>
                      </button>
                    </span>
                  </th>
                }
              </tr>
            </thead>
            <tbody>
              @for (row of visibleRows(); track row.key) {
                <tr [attr.data-row]="row.key" [class.cmp__row--differs]="row.differs">
                  <th scope="row" class="cmp__label">{{ row.label }}</th>
                  @for (cell of row.cells; track $index) {
                    <td class="cmp__cell" [class.cmp__cell--best]="cell.best" [class.cmp__cell--gone]="heads()[$index].state === 'gone'">
                      {{ cell.text }}
                      @if (cell.best) {
                        <span class="cmp__best" data-best>
                          <app-icon name="check" [size]="13" [strokeWidth]="3" />
                          <span>Le meilleur</span>
                        </span>
                      }
                    </td>
                  }
                </tr>
              } @empty {
                <tr>
                  <td class="cmp__same" [attr.colspan]="columns().length + 1">Ces annonces ne diffèrent sur aucune ligne.</td>
                </tr>
              }
            </tbody>
          </table>
        </div>

        <p class="meta cmp__note" data-financing-note>
          Mensualité estimée : crédit sans apport sur {{ financing.months }} mois au taux d’exemple de {{ rate }} %, pas une offre.
          Simulez la vôtre sur la page de l’annonce. {{ warning }}
        </p>
      }
    </div>
  `,
  styleUrl: './compare-page.scss',
})
export class ComparePage {
  protected readonly comparison = inject(Comparison);
  private readonly live = inject(LiveListings);
  private readonly reference = inject(ReferenceStore);

  protected readonly limit = COMPARISON_LIMIT;
  protected readonly financing = DEFAULT_FINANCING;
  protected readonly rate = String(DEFAULT_FINANCING.annualRatePercent).replace('.', ',');
  protected readonly warning = CREDIT_WARNING;
  protected readonly onlyDifferences = signal(false);

  private readonly minorUnits = toSignal(this.reference.minorUnits(), {
    initialValue: {} as Readonly<Record<string, number>>,
  });

  /** Each entry with its listing as it is now. */
  private readonly states = computed(() =>
    this.comparison.entries().map((entry) => ({ entry, now: this.live.of(entry.id)() })),
  );

  protected readonly columns = computed<ComparedColumn[]>(() =>
    this.states().map(({ entry, now }) =>
      now.kind === 'live'
        ? {
            id: entry.id,
            detail: now.detail,
            minorUnit: this.minorUnits()[now.detail.currencyCode ?? ''] ?? DEFAULT_MINOR_UNIT,
          }
        : { id: entry.id, detail: null },
    ),
  );

  protected readonly heads = computed<ColumnHead[]>(() =>
    this.states().map(({ entry, now }) => {
      const summary = now.kind === 'live' ? now.summary : entry.listing;
      const headline = summary ? headlineOf(summary) : { title: 'Annonce', subtitle: null };
      return {
        id: entry.id,
        title: headline.title || summary?.title || 'Annonce',
        subtitle: headline.subtitle,
        photo: summary ? (coverOf(summary)?.url ?? null) : null,
        link: listingLink(entry.id),
        state: now.kind,
      };
    }),
  );

  protected readonly rows = computed(() => comparisonRows(this.columns()));
  protected readonly visibleRows = computed(() =>
    this.onlyDifferences() ? this.rows().filter((row) => row.differs) : this.rows(),
  );
}
