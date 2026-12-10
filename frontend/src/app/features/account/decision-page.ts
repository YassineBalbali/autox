import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ProfileService, StatementOfReasons } from '../../core/api';
import { ErrorMessageService } from '../../core/errors/error-message.service';
import { formatDateFr } from '../../shared/format/date';
import { Alert } from '../../shared/ui/alert';
import { ContactAddress } from '../info/info-page';
import { RESTRICTION_LABELS } from './decisions-page';

/**
 * One statement of reasons, as it was sent (DSA Art. 17): what was done, why, what led to it,
 * the rule applied, and how to contest it. The texts are the server's, stored at the decision,
 * so the page and the e-mail say the same thing.
 */
@Component({
  selector: 'app-decision-page',
  imports: [Alert, RouterLink, ContactAddress],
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
    this.api.myDecision({ id }).subscribe({
      next: (decision) => this.decision.set(decision),
      error: (error: unknown) => this.loadFailure.set(this.errors.messageFor(error)),
    });
  }
}
