import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { AppealSummary, ProfileService, StatementOfReasons } from '../../core/api';
import { ErrorMessageService } from '../../core/errors/error-message.service';
import { formatDateFr } from '../../shared/format/date';
import { Alert } from '../../shared/ui/alert';
import { APPEAL_MAX_LENGTH, APPEAL_MIN_LENGTH, AppealStatusNote } from '../moderation/appeal-status';
import { RESTRICTION_LABELS } from './decisions-page';

/**
 * One statement of reasons, as it was sent (DSA Art. 17): what was done, why, what led to it,
 * the rule applied, and how to contest it (DSA Art. 20): a form, then where the appeal stands.
 * The texts are the server's, stored at the decision, so the page and the e-mail say the same thing.
 */
@Component({
  selector: 'app-decision-page',
  imports: [Alert, AppealStatusNote, FormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './decision-page.html',
  styleUrl: './decisions.scss',
})
export class DecisionPage {
  private readonly api = inject(ProfileService);
  private readonly errors = inject(ErrorMessageService);

  /** From the route, `/mon-compte/decisions/:id`. */
  readonly id = input.required<string>();

  protected readonly decision = signal<StatementOfReasons | null>(null);
  protected readonly loadFailure = signal<string | null>(null);

  protected readonly appealMax = APPEAL_MAX_LENGTH;
  protected readonly appealText = signal('');
  protected readonly sending = signal(false);
  protected readonly sendFailure = signal<string | null>(null);
  private readonly sentNow = signal<AppealSummary | null>(null);

  protected readonly appeal = computed(() => this.sentNow() ?? this.decision()?.appeal ?? null);
  protected readonly canSend = computed(() => !this.sending() && this.appealText().trim().length >= APPEAL_MIN_LENGTH);

  protected readonly title = computed(() => {
    const restriction = this.decision()?.restriction;
    return restriction ? RESTRICTION_LABELS[restriction] : 'Décision de modération';
  });
  protected readonly decidedOn = computed(() => formatDateFr(this.decision()?.decidedAt));
  protected readonly reversedOn = computed(() => formatDateFr(this.decision()?.reversedAt));
  protected readonly contestUntil = computed(() => formatDateFr(this.decision()?.contestableUntil));
  protected readonly contestable = computed(() => {
    const decision = this.decision();
    return !!decision && !decision.reversedAt && !!decision.contestableUntil
      && new Date(decision.contestableUntil).getTime() > Date.now();
  });

  constructor() {
    effect(() => this.load(this.id()));
  }

  protected load(id: string = this.id()): void {
    this.loadFailure.set(null);
    this.sentNow.set(null);
    this.appealText.set('');
    this.api.myDecision({ id }).subscribe({
      next: (decision) => this.decision.set(decision),
      error: (error: unknown) => this.loadFailure.set(this.errors.messageFor(error)),
    });
  }

  protected contest(): void {
    const decision = this.decision();
    if (!decision || !this.canSend()) {
      return;
    }
    this.sending.set(true);
    this.sendFailure.set(null);
    this.api.contestDecision({ id: this.id(), appealRequest: { text: this.appealText().trim() } }).subscribe({
      next: (appeal) => {
        this.sending.set(false);
        this.sentNow.set(appeal);
      },
      error: (error: unknown) => {
        this.sending.set(false);
        this.sendFailure.set(this.errors.messageFor(error));
      },
    });
  }
}
