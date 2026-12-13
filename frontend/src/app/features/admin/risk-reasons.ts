import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { ListingRiskView } from '../../core/api';
import { formatDateFr } from '../../shared/format/date';

/**
 * What detection found on a listing, for the moderator: the score and each reason in a sentence
 * (« Prix à 41 % de la médiane de 12 annonces comparables (12 900 €) »), strongest first.
 *
 * A flag is a reason to look, not a verdict: the wording says « à vérifier », and the decision
 * stays the moderator's. Below the flag, reasons found are still shown, quieter: a moderator who
 * opens the card should see what detection saw. Nothing is shown when nothing was found.
 */
@Component({
  selector: 'app-risk-reasons',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (reasons().length) {
      <section class="risk" [class.risk--flagged]="flagged()" data-risk [attr.data-flagged]="flagged()">
        <h3 class="risk__title">
          @if (flagged()) {
            Signalée par la détection : à vérifier
          } @else {
            Indices relevés par la détection
          }
          <span class="risk__score" data-risk-score>score {{ risk()!.score }} / 100</span>
        </h3>
        <ul class="risk__reasons">
          @for (reason of reasons(); track $index) {
            <li data-risk-reason [attr.data-code]="reason.code">
              <span class="risk__code">{{ reason.code }}</span>
              <span>{{ reason.text }}</span>
              <span class="risk__weight">+{{ reason.weight }}</span>
            </li>
          }
        </ul>
        @if (computedOn()) {
          <p class="risk__when">Calculé le {{ computedOn() }}. Une personne décide toujours ; rien n’est retenu automatiquement.</p>
        }
      </section>
    }
  `,
  styles: `
    :host {
      display: block;
    }

    .risk {
      padding: var(--s-3);
      border: 1px solid var(--c-line-strong);
      border-radius: var(--r-md);
      background: var(--c-surface);
    }

    .risk--flagged {
      border-color: var(--c-warn);
      background: var(--c-warn-soft);
    }

    .risk__title {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      gap: var(--s-2);
      font-size: var(--t-sm);
      font-weight: var(--fw-bold);
    }

    .risk--flagged .risk__title {
      color: var(--c-warn);
    }

    .risk__score {
      margin-left: auto;
      font-size: var(--t-xs);
      font-variant-numeric: tabular-nums;
      color: var(--c-ink-soft);
    }

    .risk__reasons {
      display: grid;
      gap: var(--s-1);
      margin: var(--s-2) 0 0;
      padding: 0;
      list-style: none;
      font-size: var(--t-sm);
    }

    .risk__reasons li {
      display: grid;
      grid-template-columns: 2rem minmax(0, 1fr) auto;
      gap: var(--s-2);
      align-items: baseline;
    }

    .risk__code,
    .risk__weight {
      font-size: var(--t-xs);
      font-weight: var(--fw-bold);
      font-variant-numeric: tabular-nums;
      color: var(--c-ink-soft);
    }

    .risk__when {
      margin-top: var(--s-2);
      font-size: var(--t-xs);
      color: var(--c-ink-soft);
    }
  `,
})
export class RiskReasons {
  readonly risk = input<ListingRiskView | null | undefined>(null);

  protected readonly reasons = computed(() => this.risk()?.reasons ?? []);
  protected readonly flagged = computed(() => this.risk()?.flagged === true);
  protected readonly computedOn = computed(() => formatDateFr(this.risk()?.computedAt));
}
