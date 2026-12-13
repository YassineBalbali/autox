import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { AdminAppeal, AdminService, AppealDecision, AppealKind } from '../../core/api';
import { ErrorMessageService } from '../../core/errors/error-message.service';
import { countFr } from '../../shared/format/plural';
import { Alert } from '../../shared/ui/alert';
import { RESTRICTION_LABELS } from '../account/decisions-page';
import { sentAtFull } from '../messages/messaging';

const PAGE_SIZE = 10;
const DAY_MS = 24 * 60 * 60 * 1000;

/** The longest reasons the API takes; the appellant receives them by e-mail. */
export const APPEAL_REASONS_MAX = 2000;

const KIND_LABELS: Record<AppealKind, string> = {
  DECISION: 'Décision contestée',
  LISTING_REPORT: 'Signalement d’annonce classé',
  MESSAGE_REPORT: 'Signalement de message classé',
};

/**
 * « Contestations » (DSA Art. 20): the appeals against a moderation decision, oldest first —
 * a restriction contested by the person it restricted, or a dismissed report by the person who
 * made it. A moderator other than the one who decided answers: the decision stands, or it is
 * undone (the listing back online, the message shown, the account reactivated, the report back
 * in the queue). The reasons written here go to the appellant as they are.
 */
@Component({
  selector: 'app-admin-appeals-page',
  imports: [FormsModule, RouterLink, Alert],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './admin-appeals-page.html',
  styleUrls: ['./moderation-page.scss', './reported-messages-page.scss', './admin-appeals-page.scss'],
})
export class AdminAppealsPage {
  private readonly api = inject(AdminService);
  private readonly errors = inject(ErrorMessageService);

  protected readonly sentAtFull = sentAtFull;
  protected readonly reasonsMax = APPEAL_REASONS_MAX;
  protected readonly reverse = AppealDecision.REVERSE;
  protected readonly uphold = AppealDecision.UPHOLD;

  protected readonly items = signal<AdminAppeal[]>([]);
  protected readonly state = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadFailure = signal<string | null>(null);
  protected readonly total = signal(0);
  protected readonly page = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly hasNext = computed(() => this.page() + 1 < this.totalPages());

  /** The reasons typed for each appeal, by id. */
  protected readonly reasons = signal<Readonly<Record<string, string>>>({});
  protected readonly busy = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly failures = signal<Readonly<Record<string, string>>>({});

  constructor() {
    this.load();
  }

  protected kindLabel(item: AdminAppeal): string {
    return KIND_LABELS[item.kind];
  }

  protected restrictionLabel(item: AdminAppeal): string | null {
    return item.restriction ? RESTRICTION_LABELS[item.restriction] : null;
  }

  /** How long the appellant has been waiting, in days: the queue's first fact. */
  protected age(item: AdminAppeal): string {
    const days = Math.floor((Date.now() - new Date(item.submittedAt).getTime()) / DAY_MS);
    return days < 1 ? 'Reçue aujourd’hui' : `En attente depuis ${countFr(days, 'jour', 'jours')}`;
  }

  /** A week is long for someone waiting on a decision about them. */
  protected late(item: AdminAppeal): boolean {
    return Date.now() - new Date(item.submittedAt).getTime() >= 7 * DAY_MS;
  }

  protected reasonsFor(item: AdminAppeal): string {
    return this.reasons()[item.id] ?? '';
  }

  protected setReasons(item: AdminAppeal, text: string): void {
    this.reasons.update((all) => ({ ...all, [item.id]: text }));
  }

  protected canDecide(item: AdminAppeal): boolean {
    return !item.anotherModeratorMustDecide && this.busy() === null && this.reasonsFor(item).trim().length > 0;
  }

  protected goTo(page: number): void {
    this.page.set(page);
    this.load();
  }

  protected load(): void {
    this.state.set('loading');
    this.api.openAppeals({ page: this.page(), size: PAGE_SIZE }).subscribe({
      next: (page) => {
        const items = page.items ?? [];
        if (items.length === 0 && this.page() > 0) {
          this.goTo(this.page() - 1);
          return;
        }
        this.items.set(items);
        this.total.set(page.totalElements ?? 0);
        this.totalPages.set(page.totalPages ?? 0);
        this.state.set('ready');
      },
      error: (error: unknown) => {
        this.loadFailure.set(this.errors.translate(error).message);
        this.state.set('error');
      },
    });
  }

  protected decide(item: AdminAppeal, decision: AppealDecision): void {
    if (!this.canDecide(item)) {
      return;
    }
    const id = item.id;
    this.busy.set(id);
    this.notice.set(null);
    this.failures.update(({ [id]: _, ...rest }) => rest);
    const request = { decision, reasons: this.reasonsFor(item).trim() };
    this.api.decideAppeal({ id, appealDecisionRequest: request }).subscribe({
      next: () => {
        this.busy.set(null);
        this.reasons.update(({ [id]: _, ...rest }) => rest);
        this.notice.set(
          decision === AppealDecision.REVERSE
            ? 'Décision annulée. La personne est prévenue par e-mail, avec vos motifs.'
            : 'Décision maintenue. La personne est prévenue par e-mail, avec vos motifs.',
        );
        this.load();
      },
      error: (error: unknown) => {
        this.busy.set(null);
        this.failures.update((failures) => ({ ...failures, [id]: this.errors.translate(error).message }));
      },
    });
  }
}
