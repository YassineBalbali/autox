import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Observable } from 'rxjs';

import {
  AdminAppeal,
  AdminService,
  ModeratedListing,
  ModerationAccountStep,
  ModerationActionType,
  ModerationQueueAccount,
  ModerationQueueItem,
  ModerationQueueKind,
  ModerationQueueListing,
  ModerationQueueMessage,
  ModerationQueueReport,
  ModerationQueueSource,
  ModerationSellerHistory,
  ProVerificationStatus,
  Restriction,
  UserRole,
} from '../../core/api';
import LABELS from '../../../../labels.fr.json';
import { ErrorMessageService } from '../../core/errors/error-message.service';
import { DEFAULT_MINOR_UNIT, ReferenceStore } from '../../core/reference/reference.store';
import { toSignal } from '@angular/core/rxjs-interop';
import { formatDateFr } from '../../shared/format/date';
import { countFr } from '../../shared/format/plural';
import { SELLER_ROLE_LABELS, labelOf } from '../../shared/listing/labels.fr';
import { MODERATION_REASON_LABELS } from '../../shared/listing/moderation.fr';
import { formatPrice } from '../../shared/listing/price';
import { Alert } from '../../shared/ui/alert';
import { sentAtFull } from '../messages/messaging';
import { AppealPanel, AppealVerdict } from './appeal-panel';
import { ModerationCard } from './moderation-card';
import { ModerationDecision } from './moderation-decision';
import {
  REPORT_REASON_CHOICES,
  ROLES,
  SOURCES,
  STEP_LABELS,
  STEP_RULES,
  WHY_LABELS,
  late,
  reportReasonLabel,
  waited,
} from './queue-labels';
import { USER_STATUS_LABELS } from './user-labels';

export const QUEUE_PAGE_SIZE = 20;

/** What the detail panel holds: the row's whole story, by kind. */
type Detail =
  | { readonly kind: 'LISTING'; readonly key: string; readonly data: ModerationQueueListing }
  | { readonly kind: 'MESSAGE'; readonly key: string; readonly data: ModerationQueueMessage }
  | { readonly kind: 'APPEAL'; readonly key: string; readonly data: AdminAppeal }
  | { readonly kind: 'ACCOUNT'; readonly key: string; readonly data: ModerationQueueAccount };

/** A row's identity in the list: its kind and its id, since a listing and a message may share neither. */
export function keyOf(item: Pick<ModerationQueueItem, 'kind' | 'id'>): string {
  return `${item.kind}:${item.id}`;
}

const PRO_LABELS: Record<ProVerificationStatus, string> = {
  [ProVerificationStatus.PENDING]: 'Pro en attente de vérification',
  [ProVerificationStatus.APPROVED]: 'Pro vérifié',
  [ProVerificationStatus.REJECTED]: 'Pro refusé',
};

/** What to say once a decision has gone through. */
const DONE = {
  keep: 'Annonce gardée en ligne. Les signalements sont classés et leurs auteurs prévenus.',
  approve: 'Annonce approuvée.',
  refuse: 'Annonce refusée : elle n’est plus visible. Le vendeur reçoit l’exposé des motifs.',
  remove: 'Annonce retirée : elle n’est plus visible. Le vendeur et les signaleurs sont prévenus.',
  hide: 'Message masqué. Son auteur reçoit l’exposé des motifs, les signaleurs la suite donnée.',
  dismiss: 'Signalement classé sans suite. Le message reste visible ; les signaleurs sont prévenus.',
  appeal: 'Contestation tranchée. La personne reçoit votre réponse.',
  suspend: 'Compte suspendu. Ses annonces ne sont plus visibles.',
  step: 'Mesure appliquée. La personne reçoit l’exposé des motifs, qu’elle peut contester.',
  nothing: 'Rien n’est fait. La suggestion reviendra si un nouvel élément s’ajoute.',
} as const;

const RESTRICTION_LABELS: Readonly<Record<string, string>> = LABELS.enums.Restriction;

/**
 * « Modération »: one list for everything that needs a moderator — a listing awaiting review or
 * edited since it was accepted, reports on a listing or a message, detection's flags, appeals —
 * highest priority first, then the oldest. It replaces « Signalements », « Contestations » and the
 * review list.
 *
 * <p>At 1440px the list and the selected row's detail sit side by side; on a phone the detail
 * replaces the list, with a way back. The detail is everything needed to decide: the listing as the
 * public sees it with detection's reasons and the phrase found marked, the open reports with each
 * reporter's record, the seller's history; and the decisions, each one at a time (no bulk removal).
 *
 * <p>Keyboard: <kbd>J</kbd>/<kbd>K</kbd> next and previous row, <kbd>A</kbd> keep a listing (accept it,
 * dismiss its reports), <kbd>R</kbd> open the refusal form. Not while typing.
 *
 * <p>The filters live in the URL, in French: `?source=`, `?motif=`, `?vendeur=`, `?page=`.
 */
@Component({
  selector: 'app-moderation-queue-page',
  imports: [FormsModule, RouterLink, Alert, AppealPanel, ModerationCard],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './moderation-queue-page.html',
  styleUrls: ['./moderation-page.scss', './moderation-queue-page.scss'],
  host: { '(document:keydown)': 'onKey($event)' },
})
export class ModerationQueuePage {
  private readonly api = inject(AdminService);
  private readonly errors = inject(ErrorMessageService);
  private readonly router = inject(Router);
  private readonly reference = inject(ReferenceStore);

  /** `?source=` */
  readonly source = input<string | undefined>();
  /** `?motif=` */
  readonly motif = input<string | undefined>();
  /** `?vendeur=` */
  readonly vendeur = input<string | undefined>();
  /** `?page=`, one-based. */
  readonly page = input<string | undefined>();

  protected readonly sources = SOURCES;
  protected readonly roles = ROLES;
  protected readonly reasonChoices = REPORT_REASON_CHOICES;
  protected readonly whyLabels = WHY_LABELS;
  protected readonly stepLabels = STEP_LABELS;
  protected readonly stepRules = STEP_RULES;
  protected readonly formatDateFr = formatDateFr;
  protected readonly reportReasonLabel = reportReasonLabel;
  protected readonly waited = waited;
  protected readonly late = late;
  protected readonly sentAtFull = sentAtFull;
  protected readonly keyOf = keyOf;

  protected readonly currentSource = computed(() => SOURCES.find((entry) => entry.slug === this.source()) ?? null);
  protected readonly currentRole = computed(() => ROLES.find((entry) => entry.slug === this.vendeur()) ?? null);
  protected readonly currentReason = computed(() =>
    REPORT_REASON_CHOICES.some((choice) => choice.code === this.motif()) ? this.motif()! : null,
  );
  protected readonly pageIndex = computed(() => {
    const asked = Number(this.page());
    return Number.isInteger(asked) && asked >= 1 ? asked - 1 : 0;
  });

  protected readonly state = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadFailure = signal<string | null>(null);
  protected readonly items = signal<ModerationQueueItem[]>([]);
  protected readonly total = signal(0);
  protected readonly all = signal(0);
  protected readonly bySource = signal<Partial<Record<ModerationQueueSource, number>>>({});
  protected readonly hasNext = signal(false);

  /** The row whose detail is open. On a phone, null shows the list. */
  protected readonly selected = signal<string | null>(null);
  protected readonly detail = signal<Detail | null>(null);
  protected readonly detailState = signal<'idle' | 'loading' | 'ready' | 'error'>('idle');
  protected readonly detailFailure = signal<string | null>(null);

  protected readonly notice = signal<string | null>(null);
  /** A decision is on its way: one at a time. */
  protected readonly busy = signal(false);
  protected readonly failure = signal<string | null>(null);

  /** The suspension form, under the seller's history. */
  protected readonly suspending = signal(false);
  protected readonly suspendReason = signal('');

  /** The account step's optional words: to the person when applied, an internal note otherwise. */
  protected readonly stepMessage = signal('');

  protected readonly selectedIndex = computed(() => this.items().findIndex((item) => keyOf(item) === this.selected()));
  protected readonly selectedItem = computed(() => this.items()[this.selectedIndex()] ?? null);
  protected readonly resultLine = computed(() => countFr(this.total(), 'élément', 'éléments'));

  private readonly card = viewChild(ModerationCard);

  private readonly minorUnits = toSignal(this.reference.minorUnits(), {
    initialValue: {} as Readonly<Record<string, number>>,
  });

  private generation = 0;
  private detailGeneration = 0;

  constructor() {
    effect(() => {
      this.currentSource();
      this.currentRole();
      this.currentReason();
      this.pageIndex();
      this.notice.set(null);
      this.failure.set(null);
      this.state.set('loading');
      this.fetch(true);
    });
  }

  // ---- the list -------------------------------------------------------------------------------

  protected filterParams(changes: { source?: string | null; motif?: string | null; vendeur?: string | null }) {
    return {
      source: this.currentSource()?.slug ?? null,
      motif: this.currentReason(),
      vendeur: this.currentRole()?.slug ?? null,
      page: null,
      ...changes,
    };
  }

  protected setFilter(changes: { motif?: string | null; vendeur?: string | null }): void {
    void this.router.navigate([], { queryParams: this.filterParams(changes) });
  }

  protected countFor(source: ModerationQueueSource): number {
    return this.bySource()[source] ?? 0;
  }

  protected price(item: ModerationQueueItem): string | null {
    const currency = item.currencyCode ?? 'EUR';
    const minor = this.minorUnits()[currency] ?? DEFAULT_MINOR_UNIT;
    if (item.leasingMonthly != null) {
      return `${formatPrice(item.leasingMonthly, currency, minor)} / mois`;
    }
    return item.priceAmount != null ? formatPrice(item.priceAmount, currency, minor) : null;
  }

  protected reload(): void {
    this.state.set('loading');
    this.fetch(true);
  }

  /**
   * The page, from the API. {@code selectFirst}: a new list opens on its first row (on a wide screen);
   * after a decision the next row takes the decided one's place.
   */
  private fetch(selectFirst: boolean, after?: number): void {
    const generation = ++this.generation;
    const index = this.pageIndex();
    this.api
      .moderationQueue({
        source: this.currentSource()?.value,
        reason: this.currentReason() ?? undefined,
        role: this.currentRole()?.value,
        page: index,
        size: QUEUE_PAGE_SIZE,
      })
      .subscribe({
        next: (answer) => {
          if (generation !== this.generation) {
            return;
          }
          const items = answer.items ?? [];
          if (items.length === 0 && index > 0) {
            void this.router.navigate([], { queryParams: { page: index === 1 ? null : index }, queryParamsHandling: 'merge' });
            return;
          }
          this.items.set(items);
          this.total.set(answer.totalElements ?? items.length);
          this.all.set(answer.all ?? 0);
          this.bySource.set(answer.bySource ?? {});
          this.hasNext.set(answer.hasNext ?? false);
          this.state.set('ready');
          const stillThere = items.some((item) => keyOf(item) === this.selected());
          if (after !== undefined || !stillThere) {
            const next = items[Math.min(after ?? 0, items.length - 1)];
            if (next && (selectFirst || after !== undefined) && (after !== undefined || wide())) {
              this.select(next);
            } else if (!next || !stillThere) {
              this.selected.set(null);
              this.detail.set(null);
              this.detailState.set('idle');
            }
          }
        },
        error: (error: unknown) => {
          if (generation !== this.generation) {
            return;
          }
          this.loadFailure.set(this.errors.messageFor(error));
          this.state.set('error');
        },
      });
  }

  // ---- the detail -----------------------------------------------------------------------------

  protected select(item: ModerationQueueItem): void {
    const key = keyOf(item);
    this.selected.set(key);
    this.suspending.set(false);
    this.suspendReason.set('');
    this.stepMessage.set('');
    this.failure.set(null);
    this.detailState.set('loading');
    const generation = ++this.detailGeneration;
    const done = (detail: Detail) => {
      if (generation === this.detailGeneration) {
        this.detail.set(detail);
        this.detailState.set('ready');
      }
    };
    const failed = (error: unknown) => {
      if (generation === this.detailGeneration) {
        this.detailFailure.set(this.errors.messageFor(error));
        this.detailState.set('error');
      }
    };
    switch (item.kind) {
      case ModerationQueueKind.LISTING:
        this.api.moderationQueueListing({ id: item.id }).subscribe({
          next: (data) => done({ kind: 'LISTING', key, data }),
          error: failed,
        });
        break;
      case ModerationQueueKind.MESSAGE:
        this.api.moderationQueueMessage({ id: item.id }).subscribe({
          next: (data) => done({ kind: 'MESSAGE', key, data }),
          error: failed,
        });
        break;
      case ModerationQueueKind.APPEAL:
        this.api.moderationQueueAppeal({ id: item.id }).subscribe({
          next: (data) => done({ kind: 'APPEAL', key, data }),
          error: failed,
        });
        break;
      case ModerationQueueKind.ACCOUNT:
        this.api.moderationQueueAccount({ id: item.id }).subscribe({
          next: (data) => done({ kind: 'ACCOUNT', key, data }),
          error: failed,
        });
        break;
    }
  }

  /** Back to the list, on a phone. */
  protected closeDetail(): void {
    this.selected.set(null);
    this.detail.set(null);
    this.detailState.set('idle');
  }

  protected step(by: 1 | -1): void {
    const items = this.items();
    if (items.length === 0) {
      return;
    }
    const index = this.selectedIndex();
    const next = index < 0 ? 0 : Math.min(items.length - 1, Math.max(0, index + by));
    if (next !== index) {
      this.select(items[next]);
      document.getElementById(`ligne-${next}`)?.scrollIntoView?.({ block: 'nearest' });
    }
  }

  // ---- the listing's facts --------------------------------------------------------------------

  protected listingDetail = computed(() => {
    const detail = this.detail();
    return detail?.kind === 'LISTING' ? detail.data : null;
  });
  protected messageDetail = computed(() => {
    const detail = this.detail();
    return detail?.kind === 'MESSAGE' ? detail.data : null;
  });
  protected appealDetail = computed(() => {
    const detail = this.detail();
    return detail?.kind === 'APPEAL' ? detail.data : null;
  });
  protected accountDetail = computed(() => {
    const detail = this.detail();
    return detail?.kind === 'ACCOUNT' ? detail.data : null;
  });
  /** The step to decide on: the first suggestion, the seller's ladder before the reports. */
  protected readonly accountStep = computed(() => this.accountDetail()?.suggestions[0]?.step ?? null);
  protected readonly aboutReports = computed(() => {
    const step = this.accountStep();
    return step === ModerationAccountStep.WARN_REPORTER || step === ModerationAccountStep.DEPRIORITISE_REPORTS;
  });

  protected restrictionLabel(restriction: Restriction | string): string {
    return RESTRICTION_LABELS[restriction] ?? restriction;
  }

  protected removalReason(code: string | undefined): string | null {
    return code ? labelOf(MODERATION_REASON_LABELS, code) : null;
  }

  /** Whether « Garder en ligne » has something to do: a review, or reports to dismiss. */
  protected readonly canKeep = computed(() => {
    const listing = this.listingDetail();
    if (!listing) {
      return false;
    }
    const review = [...(listing.listing.allowedActions ?? [])].includes(ModerationActionType.APPROVE);
    return review || listing.reports.length > 0;
  });
  protected readonly keepLabel = computed(() => {
    const listing = this.listingDetail();
    const review = [...(listing?.listing.allowedActions ?? [])].includes(ModerationActionType.APPROVE);
    if (review && listing?.reports.length) {
      return 'Approuver et classer les signalements';
    }
    return review ? 'Approuver' : 'Classer les signalements';
  });

  /** Who wrote a message of the reported conversation: its author, or the person who reported it. */
  protected senderName(detail: ModerationQueueMessage, senderId: string | undefined): string {
    const message = detail.message;
    if (senderId === message.sender?.id) {
      return message.sender?.displayName ?? '';
    }
    return senderId === message.reporter?.id ? (message.reporter?.displayName ?? '') : 'Interlocuteur';
  }

  protected record(report: ModerationQueueReport): string {
    const record = report.record;
    if (record.total <= 1) {
      return 'Premier signalement';
    }
    return `${countFr(record.total, 'signalement', 'signalements')} : ${record.upheld} retenu${record.upheld > 1 ? 's' : ''}, ${record.dismissed} classé${record.dismissed > 1 ? 's' : ''}`;
  }

  /**
   * A reporter whose reports are mostly dismissed: at least ten decided and under one in ten upheld, the
   * threshold at which the queue suggests a warning (reporter misuse, Art. 23).
   */
  protected unreliable(report: ModerationQueueReport): boolean {
    const record = report.record;
    return record.upheld + record.dismissed >= 10 && record.upheld * 10 < record.upheld + record.dismissed;
  }

  protected sellerFacts(seller: ModerationSellerHistory): { label: string; value: string; warn?: boolean }[] {
    const facts: { label: string; value: string; warn?: boolean }[] = [
      { label: 'Compte', value: `${labelOf(SELLER_ROLE_LABELS, seller.role)}, depuis le ${formatDateFr(seller.memberSince)}` },
      { label: 'Statut', value: labelOf(USER_STATUS_LABELS, seller.status), warn: seller.status !== 'ACTIVE' },
    ];
    if (seller.role === UserRole.PROFESSIONNEL) {
      const status = seller.proVerification as ProVerificationStatus | undefined;
      facts.push({ label: 'Vérification', value: status ? PRO_LABELS[status] : 'Aucune demande' });
    }
    facts.push({
      label: 'Annonces',
      value: `${countFr(seller.listingsPublished, 'publiée', 'publiées')}, ${countFr(seller.listingsOnline, 'en ligne', 'en ligne')}`,
    });
    const removed = seller.removals.reduce((sum, removal) => sum + removal.count, 0);
    facts.push({
      label: 'Refusées ou retirées',
      value:
        removed === 0
          ? 'Aucune'
          : seller.removals
              .map((removal) => `${removal.count} × ${labelOf(MODERATION_REASON_LABELS, removal.reason)}`)
              .join(', '),
      warn: removed > 0,
    });
    facts.push({
      label: 'Signalements sur ce compte',
      value: `${seller.reportsUpheld} retenu${seller.reportsUpheld > 1 ? 's' : ''}, ${seller.reportsDismissed} classé${seller.reportsDismissed > 1 ? 's' : ''}`,
      warn: seller.reportsUpheld > 0,
    });
    facts.push({
      label: 'Suspensions',
      value:
        seller.suspensions === 0
          ? 'Aucune'
          : `${seller.suspensions}, la dernière le ${formatDateFr(seller.lastSuspendedAt)}`,
      warn: seller.suspensions > 0,
    });
    return facts;
  }

  // ---- decisions ------------------------------------------------------------------------------

  /** The card's own decisions: its « Approuver » is the queue's « keep » (reports dismissed too). */
  protected decideListing(listing: ModeratedListing, decision: ModerationDecision): void {
    const id = listing.listing?.id;
    if (!id) {
      return;
    }
    const note = decision.note ? { note: decision.note } : undefined;
    const toSeller = decision.sellerMessage ? { sellerMessage: decision.sellerMessage } : {};
    switch (decision.action) {
      case ModerationActionType.APPROVE:
        this.keep();
        return;
      case ModerationActionType.REJECT:
        this.run(this.api.reject({ id, moderationDecisionRequest: { reasonCode: decision.reasonCode!, ...note, ...toSeller } }), DONE.refuse);
        return;
      case ModerationActionType.REMOVE:
        this.run(this.api.remove({ id, moderationDecisionRequest: { reasonCode: decision.reasonCode!, ...note, ...toSeller } }), DONE.remove);
        return;
      case ModerationActionType.REINSTATE:
        this.run(this.api.reinstate({ id, moderationNoteRequest: note }), 'Annonce réintégrée.');
        return;
    }
  }

  protected keep(): void {
    const listing = this.listingDetail();
    const id = listing?.listing.listing?.id;
    if (!id || !this.canKeep()) {
      return;
    }
    this.run(this.api.keepListing({ id }), listing.reports.length ? DONE.keep : DONE.approve);
  }

  protected hideMessage(): void {
    const message = this.messageDetail();
    if (message) {
      this.run(this.api.hide({ id: message.message.reportId! }), DONE.hide);
    }
  }

  protected dismissMessage(): void {
    const message = this.messageDetail();
    if (message) {
      this.run(this.api.dismiss({ id: message.message.reportId! }), DONE.dismiss);
    }
  }

  protected decideAppeal(verdict: AppealVerdict): void {
    const appeal = this.appealDetail();
    if (appeal) {
      this.run(
        this.api.decideAppeal({ id: appeal.id, appealDecisionRequest: { decision: verdict.decision, reasons: verdict.reasons } }),
        DONE.appeal,
      );
    }
  }

  /** Applies the suggested step: the person gets the statement of reasons, with « Contester ». */
  protected applyStep(): void {
    const account = this.accountDetail();
    const step = this.accountStep();
    if (account && step) {
      const message = this.stepMessage().trim();
      this.run(
        this.api.applyAccountStep({ id: account.account.id, accountStepRequest: { step, ...(message ? { message } : {}) } }),
        DONE.step,
      );
    }
  }

  /** « Ne rien faire »: the suggestion goes until something new calls for it; the words stay as a note. */
  protected dismissStep(): void {
    const account = this.accountDetail();
    const step = this.accountStep();
    if (account && step) {
      const message = this.stepMessage().trim();
      this.run(
        this.api.dismissAccountStep({ id: account.account.id, accountStepRequest: { step, ...(message ? { message } : {}) } }),
        DONE.nothing,
      );
    }
  }

  protected suspend(seller: ModerationSellerHistory): void {
    const reason = this.suspendReason().trim();
    if (!reason) {
      return;
    }
    this.run(this.api.suspendUser({ id: seller.id, suspendUserRequest: { reason } }), DONE.suspend, false);
  }

  /**
   * One decision: on success the list is fetched again and the next row opens in the decided one's
   * place; on a refusal (someone decided first), the reason is shown and the list refreshed.
   */
  private run(call: Observable<unknown>, done: string, advance = true): void {
    if (this.busy()) {
      return;
    }
    const at = Math.max(0, this.selectedIndex());
    this.busy.set(true);
    this.notice.set(null);
    this.failure.set(null);
    call.subscribe({
      next: () => {
        this.busy.set(false);
        this.notice.set(done);
        this.suspending.set(false);
        if (advance) {
          this.fetch(false, at);
        } else {
          const item = this.selectedItem();
          this.fetch(false);
          if (item) {
            this.select(item);
          }
        }
      },
      error: (error: unknown) => {
        this.busy.set(false);
        this.failure.set(this.errors.messageFor(error));
        this.fetch(false);
      },
    });
  }

  // ---- keyboard -------------------------------------------------------------------------------

  protected onKey(event: KeyboardEvent): void {
    if (event.ctrlKey || event.metaKey || event.altKey || typing(event.target)) {
      return;
    }
    switch (event.key.toLowerCase()) {
      case 'j':
        this.step(1);
        break;
      case 'k':
        this.step(-1);
        break;
      case 'a':
        if (!this.canKeep()) {
          return;
        }
        this.keep();
        break;
      case 'r':
        if (!this.listingDetail()) {
          return;
        }
        this.card()?.openRefusal();
        break;
      default:
        return;
    }
    event.preventDefault();
  }
}

/** Whether a key press belongs to a field: shortcuts never steal a letter being typed. */
function typing(target: EventTarget | null): boolean {
  const element = target as HTMLElement | null;
  if (!element || typeof element.closest !== 'function') {
    return false;
  }
  return element.isContentEditable || element.closest('input, textarea, select, [contenteditable="true"]') !== null;
}

/** Wide enough for the list and the detail side by side. */
function wide(): boolean {
  return typeof window === 'undefined' || typeof window.matchMedia !== 'function'
    ? true
    : window.matchMedia('(min-width: 1024px)').matches;
}
