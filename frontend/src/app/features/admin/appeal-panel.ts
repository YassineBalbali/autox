import { ChangeDetectionStrategy, Component, computed, effect, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { AdminAppeal, AppealDecision, AppealKind } from '../../core/api';
import { Alert } from '../../shared/ui/alert';
import { RESTRICTION_LABELS } from '../account/decisions-page';
import { sentAtFull } from '../messages/messaging';

/** The longest reasons the API takes; the appellant receives them by e-mail. */
export const APPEAL_REASONS_MAX = 2000;

const KIND_LABELS: Record<AppealKind, string> = {
  DECISION: 'Décision contestée',
  LISTING_REPORT: 'Signalement d’annonce classé',
  MESSAGE_REPORT: 'Signalement de message classé',
};

/** What the moderator decided about an appeal, and the reasons the appellant will read. */
export interface AppealVerdict {
  readonly decision: AppealDecision;
  readonly reasons: string;
}

/**
 * An appeal (DSA Art. 20), as the queue's detail panel shows it: what is contested, by whom, the
 * appellant's text, and the two answers — the decision stands, or it is undone. A moderator other
 * than the one who decided answers; the reasons go to the appellant as they are.
 */
@Component({
  selector: 'app-appeal-panel',
  imports: [FormsModule, RouterLink, Alert],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="appeal" data-appeal-panel>
      <h2 class="appeal__title">
        {{ kindLabel() }}
        @if (restrictionLabel(); as restriction) {
          · {{ restriction }}
        }
      </h2>
      <p class="meta">
        Contestée par <strong>{{ appeal().appellantName ?? 'une personne sans compte' }}</strong> le
        <time [attr.datetime]="appeal().submittedAt">{{ sentAtFull(appeal().submittedAt) }}</time>
      </p>

      <dl class="facts">
        <div>
          <dt>Décision contestée</dt>
          <dd>
            {{ appeal().contested }}
            @if (appeal().listingId) {
              · <a [routerLink]="['/annonces', appeal().listingId]">Voir l’annonce</a>
            }
          </dd>
        </div>
        @if (appeal().reason) {
          <div>
            <dt>Motif</dt>
            <dd>{{ appeal().reason }}</dd>
          </div>
        }
        @if (appeal().details) {
          <div>
            <dt>Précisions données à l’époque</dt>
            <dd class="appeal__details">{{ appeal().details }}</dd>
          </div>
        }
        <div>
          <dt>Décidée</dt>
          <dd>
            @if (appeal().decidedAt) {
              le <time [attr.datetime]="appeal().decidedAt">{{ sentAtFull(appeal().decidedAt) }}</time>
            }
            @if (appeal().decidedByYou) {
              par vous
            } @else if (appeal().originalModeratorName) {
              par {{ appeal().originalModeratorName }}
            }
          </dd>
        </div>
      </dl>

      <blockquote class="appeal__text">
        <span class="visually-hidden">Texte de la contestation :</span>
        {{ appeal().text }}
      </blockquote>

      @if (failure()) {
        <app-alert kind="error">{{ failure() }}</app-alert>
      }

      @if (appeal().anotherModeratorMustDecide) {
        <app-alert kind="info" data-other-moderator>
          Vous avez pris la décision contestée : un autre administrateur doit trancher.
        </app-alert>
      } @else {
        @if (appeal().decidedByYou) {
          <app-alert kind="info" data-same-moderator>
            Vous avez pris la décision contestée et vous êtes le seul administrateur : votre réponse sera
            enregistrée comme un réexamen par la même personne.
          </app-alert>
        }
        <div class="field">
          <label class="field__label" for="appeal-reasons">Vos motifs</label>
          <p class="field__hint">Envoyés à la personne qui conteste, quelle que soit la décision.</p>
          <textarea
            id="appeal-reasons"
            class="input"
            rows="4"
            [attr.maxlength]="reasonsMax"
            [ngModel]="reasons()"
            (ngModelChange)="reasons.set($event)"
            [disabled]="busy()"
          ></textarea>
        </div>
        <div class="form-actions">
          <button class="btn btn--primary" type="button" data-action="reverse" [disabled]="!canDecide()" (click)="decide(reverse)">
            Annuler la décision
          </button>
          <button class="btn btn--quiet" type="button" data-action="uphold" [disabled]="!canDecide()" (click)="decide(uphold)">
            Maintenir la décision
          </button>
        </div>
      }
    </section>
  `,
  styles: `
    .appeal {
      display: flex;
      flex-direction: column;
      gap: var(--s-3);
    }

    .appeal__title {
      font-size: var(--t-lg, 1.125rem);
      margin: 0;
    }

    .facts {
      display: grid;
      gap: var(--s-2);
      margin: 0;
    }

    .facts dt {
      font-size: var(--t-xs);
      color: var(--c-ink-soft);
      text-transform: uppercase;
      letter-spacing: 0.04em;
    }

    .facts dd {
      margin: 0;
    }

    .appeal__details {
      white-space: pre-line;
    }

    .appeal__text {
      margin: 0;
      padding: var(--s-3);
      border-left: 3px solid var(--c-line-strong);
      background: var(--c-surface-sunk);
      border-radius: var(--r-md);
      white-space: pre-line;
    }
  `,
})
export class AppealPanel {
  readonly appeal = input.required<AdminAppeal>();
  readonly busy = input(false);
  readonly failure = input<string | null>(null);

  readonly decided = output<AppealVerdict>();

  protected readonly sentAtFull = sentAtFull;
  protected readonly reasonsMax = APPEAL_REASONS_MAX;
  protected readonly reverse = AppealDecision.REVERSE;
  protected readonly uphold = AppealDecision.UPHOLD;

  protected readonly reasons = signal('');

  protected readonly kindLabel = computed(() => KIND_LABELS[this.appeal().kind]);
  protected readonly restrictionLabel = computed(() => {
    const restriction = this.appeal().restriction;
    return restriction ? RESTRICTION_LABELS[restriction] : null;
  });
  protected readonly canDecide = computed(
    () => !this.appeal().anotherModeratorMustDecide && !this.busy() && this.reasons().trim().length > 0,
  );

  constructor() {
    // Another appeal in this place: nothing typed about the previous one stays.
    effect(() => {
      this.appeal();
      this.reasons.set('');
    });
  }

  protected decide(decision: AppealDecision): void {
    if (this.canDecide()) {
      this.decided.emit({ decision, reasons: this.reasons().trim() });
    }
  }
}
