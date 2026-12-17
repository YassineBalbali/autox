import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import { TransparencyFigures, TransparencyService } from '../../core/api';
import { ErrorMessageService } from '../../core/errors/error-message.service';
import { formatDateFr } from '../../shared/format/date';
import { Alert } from '../../shared/ui/alert';
import { InfoPage } from './info-page';
import { SECTIONS, TransparencyRow, periodFr, transparencyRows } from './transparency';

/**
 * « Transparence » (decision D9, DSA Art. 15 and 24): what moderation received and decided, year by
 * year, computed from the decision log. Counts only, never a person. Before the launch every figure
 * is labelled as the demonstration's, so a test account's report cannot pass for real activity.
 *
 * <p>`?annee=` picks the year; without it, the current one.
 */
@Component({
  selector: 'app-transparency-page',
  imports: [InfoPage, RouterLink, Alert],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-info-page
      heading="Transparence"
      lede="Ce que l’équipe de modération d’AutoX a reçu et décidé, année par année : signalements, mesures, contestations, détection automatique et comptes."
    >
      @if (failure()) {
        <app-alert kind="error">{{ failure() }}</app-alert>
        <p><button class="btn btn--quiet" type="button" (click)="load()">Réessayer</button></p>
      } @else if (figures(); as figures) {
        <div class="transparency__bar">
          <label class="transparency__year">
            <span>Année</span>
            <select class="input" data-year (change)="choose($any($event.target).value)">
              @for (each of years(); track each) {
                <option [value]="each" [selected]="each === figures.year">{{ each }}</option>
              }
            </select>
          </label>
          <p class="meta" data-period>
            Chiffres {{ period() }}@if (figures.yearInProgress) {, année en cours, mis à jour chaque jour}.
          </p>
        </div>

        @if (figures.demoPeriod) {
          <app-alert kind="info" data-demo>
            <strong>Période de démonstration.</strong> AutoX n’est pas encore ouvert au public : ces chiffres viennent
            des comptes d’essai et des tests de l’équipe, pas d’une activité réelle.
          </app-alert>
        }

        @for (section of sections(); track section.title) {
          <h2>{{ section.title }}</h2>
          <div class="info__table">
            <table [attr.data-section]="section.key">
              <tbody>
                @for (row of section.rows; track $index) {
                  <tr [class.transparency__part]="row.part">
                    <th scope="row">{{ row.label }}</th>
                    <td class="transparency__value">{{ value(row) }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }

        <h2>Comment ces chiffres sont comptés</h2>
        <ul>
          <li>
            Ils sont calculés à partir du registre des décisions de modération : chaque mesure y figure avec ses motifs,
            ce qui y a conduit et si elle a été annulée depuis. Une année terminée est arrêtée dans les premières minutes
            de l’année suivante et ne change plus.
          </li>
          <li>
            Chaque mesure est décidée par une personne de l’équipe. « Détection automatique, décision humaine » désigne
            une mesure qu’une personne a prise après une alerte de la détection ou un décompte automatique (par exemple
            plusieurs annonces refusées pour un même compte, voir les
            <a routerLink="/conditions-generales" fragment="moderation">conditions, article 5</a>).
          </li>
          <li>
            Le délai médian va du signalement (ou de la contestation) à la décision. Un signalement « suivi d’une
            mesure » a conduit à retirer l’annonce ou à masquer le message.
          </li>
          <li>
            Les données d’un compte supprimé depuis, et celles que la durée de conservation a effacées, ne sont plus
            comptées dans l’année en cours. Ces chiffres ne contiennent aucune donnée personnelle (voir la
            <a routerLink="/confidentialite">politique de confidentialité</a>).
          </li>
        </ul>
        <p class="meta">Calculé le {{ computedOn() }}.</p>
      } @else {
        <p class="meta" aria-busy="true">Chargement des chiffres…</p>
      }
    </app-info-page>
  `,
  styles: `
    .transparency__bar {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--s-3) var(--s-5);
    }
    .transparency__bar p {
      margin: 0;
    }
    .transparency__year {
      display: inline-flex;
      align-items: center;
      gap: var(--s-2);
      font-weight: var(--fw-semibold);
    }
    .transparency__year select {
      width: auto;
    }
    table th {
      font-weight: var(--fw-regular);
      text-align: left;
    }
    .transparency__part th {
      padding-left: var(--s-5);
      color: var(--c-ink-soft);
    }
    .transparency__value {
      font-variant-numeric: tabular-nums;
      text-align: right;
      white-space: nowrap;
      font-weight: var(--fw-semibold);
    }
  `,
})
export class TransparencyPage {
  private readonly api = inject(TransparencyService);
  private readonly errors = inject(ErrorMessageService);
  private readonly router = inject(Router);

  /** `?annee=` */
  readonly annee = input<string | undefined>();

  protected readonly figures = signal<TransparencyFigures | null>(null);
  protected readonly years = signal<number[]>([]);
  protected readonly failure = signal<string | null>(null);

  protected readonly period = computed(() => {
    const figures = this.figures();
    return figures ? periodFr(figures) : '';
  });
  protected readonly computedOn = computed(() => formatDateFr(this.figures()?.computedAt));
  protected readonly sections = computed(() => {
    const figures = this.figures();
    if (!figures) {
      return [];
    }
    const rows = transparencyRows(figures);
    return (Object.keys(SECTIONS) as (keyof typeof SECTIONS)[]).map((key) => ({
      key,
      title: SECTIONS[key],
      rows: rows.filter((row) => row.section === SECTIONS[key]),
    }));
  });

  private generation = 0;

  constructor() {
    effect(() => {
      this.annee();
      this.load();
    });
  }

  protected load(): void {
    const generation = ++this.generation;
    const asked = Number(this.annee());
    this.failure.set(null);
    this.api.transparency(Number.isInteger(asked) && asked > 2000 ? { year: asked } : {}).subscribe({
      next: (page) => {
        if (generation === this.generation) {
          this.years.set([...page.years].reverse());
          this.figures.set(page.figures);
        }
      },
      error: (error: unknown) => {
        if (generation === this.generation) {
          this.failure.set(this.errors.messageFor(error));
        }
      },
    });
  }

  protected choose(year: string): void {
    void this.router.navigate([], { queryParams: { annee: year } });
  }

  protected value(row: TransparencyRow): string {
    return typeof row.value === 'number' ? row.value.toLocaleString('fr-FR') : row.value;
  }
}
