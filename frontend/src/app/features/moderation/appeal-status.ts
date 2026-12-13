import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { AppealStatus, AppealSummary } from '../../core/api';
import { formatDateFr } from '../../shared/format/date';
import LABELS from '../../../../labels.fr.json';

/** The appeal's state in two or three words: labels.fr.json, shared with the app. */
export const APPEAL_STATUS_LABELS: Record<AppealStatus, string> = LABELS.enums.AppealStatus;

/** The longest appeal the API takes. */
export const APPEAL_MAX_LENGTH = 4000;

/** The shortest that says something: below it the button stays disabled. */
export const APPEAL_MIN_LENGTH = 10;

/**
 * Where an appeal stands, for the person who made it: sent and waiting, or decided, with the
 * moderator's reasons. On the decision page and on the reporter's contest page.
 */
@Component({
  selector: 'app-appeal-status',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="appeal-status" [attr.data-appeal]="appeal().status">
      <p class="appeal-status__head">
        <strong>{{ label() }}</strong>
        <span class="meta">· contestation envoyée le {{ submittedOn() }}</span>
      </p>
      @if (appeal().status === 'PENDING') {
        <p class="meta">
          Un autre modérateur que celui qui a pris la décision la réexamine. Vous recevrez sa réponse par e-mail.
        </p>
      } @else {
        <p class="meta">Décidé le {{ decidedOn() }}.</p>
        @if (appeal().reasons) {
          <blockquote class="appeal-status__reasons">{{ appeal().reasons }}</blockquote>
        }
      }
    </div>
  `,
  styles: `
    .appeal-status {
      display: grid;
      gap: var(--s-1);
      padding: var(--s-3);
      border: var(--border);
      border-radius: var(--r-md);
      background: var(--c-surface-sunk);

      p {
        margin: 0;
      }
    }

    .appeal-status__reasons {
      margin: var(--s-1) 0 0;
      padding-left: var(--s-3);
      border-left: 3px solid var(--c-line-strong);
      white-space: pre-wrap;
    }
  `,
})
export class AppealStatusNote {
  readonly appeal = input.required<AppealSummary>();

  protected readonly label = computed(() => APPEAL_STATUS_LABELS[this.appeal().status]);
  protected readonly submittedOn = computed(() => formatDateFr(this.appeal().submittedAt));
  protected readonly decidedOn = computed(() => formatDateFr(this.appeal().decidedAt));
}
