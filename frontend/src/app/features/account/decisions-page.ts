import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ProfileService, Restriction, StatementOfReasons } from '../../core/api';
import { ErrorMessageService } from '../../core/errors/error-message.service';
import { formatDateFr } from '../../shared/format/date';
import { Alert } from '../../shared/ui/alert';
import LABELS from '../../../../labels.fr.json';

/** What was restricted, in two or three words: labels.fr.json, shared with the app. */
export const RESTRICTION_LABELS: Record<Restriction, string> = LABELS.enums.Restriction;

interface DecisionRow {
  readonly id: string;
  readonly title: string;
  readonly subject: string | null;
  readonly reason: string | null;
  readonly date: string | null;
  /** The last day of a measure that ends on its own: a 30-day suspension, reports examined after the others. */
  readonly until: string | null;
  readonly reversed: boolean;
}

/**
 * « Décisions » : every moderation decision that restricted something of the person's (DSA
 * Art. 17), newest first, each leading to its full statement and the way to contest it.
 */
@Component({
  selector: 'app-decisions-page',
  imports: [Alert, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './decisions-page.html',
  styleUrl: './decisions.scss',
})
export class DecisionsPage {
  private readonly api = inject(ProfileService);
  private readonly errors = inject(ErrorMessageService);

  private readonly decisions = signal<StatementOfReasons[] | null>(null);
  protected readonly loadFailure = signal<string | null>(null);

  protected readonly rows = computed<DecisionRow[] | null>(() =>
    this.decisions()?.filter((decision) => !!decision.id).map((decision) => ({
      id: decision.id!,
      title: decision.restriction ? RESTRICTION_LABELS[decision.restriction] : 'Décision',
      subject: decision.subjectLabel ?? null,
      reason: decision.reasonLabel ?? null,
      date: formatDateFr(decision.decidedAt),
      until: decision.endsAt ? formatDateFr(decision.endsAt) : null,
      reversed: !!decision.reversedAt,
    })) ?? null,
  );

  constructor() {
    this.load();
  }

  protected load(): void {
    this.loadFailure.set(null);
    this.api.myDecisions().subscribe({
      next: (decisions) => this.decisions.set(decisions),
      error: (error: unknown) => this.loadFailure.set(this.errors.messageFor(error)),
    });
  }
}
