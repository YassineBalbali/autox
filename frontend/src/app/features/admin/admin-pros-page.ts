import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal } from '@angular/core';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { Observable } from 'rxjs';

import { AdminProRow, AdminService, AdminUserActionResult, ProVerificationStatus } from '../../core/api';
import { ErrorMessageService } from '../../core/errors/error-message.service';
import { formatDateFr } from '../../shared/format/date';
import { formatIntegerFr } from '../../shared/format/number';
import { firstErrorFr, normaliseSiret, requiredText } from '../../shared/forms/validation';
import { Alert } from '../../shared/ui/alert';

export const PROS_PAGE_SIZE = 20;

/** As stored: a short reason, sent to the professional by e-mail (`AdminPros.MAX_REASON`). */
export const REJECT_REASON_MAX = 1000;

type LoadState = 'loading' | 'ready' | 'error';

/** `?statut=` in French, to the API's status. The queue when absent. */
const STATUS_BY_PARAM: Readonly<Record<string, ProVerificationStatus>> = {
  'a-verifier': ProVerificationStatus.PENDING,
  verifies: ProVerificationStatus.APPROVED,
  refuses: ProVerificationStatus.REJECTED,
};

export const PRO_TABS = [
  { param: 'a-verifier', label: 'À vérifier' },
  { param: 'verifies', label: 'Vérifiés' },
  { param: 'refuses', label: 'Refusés' },
] as const;

/**
 * Where to look a SIRET up: its establishment's page on the public register when it is 14
 * digits, the register's search otherwise (a number typed before the rule, or a foreign one).
 */
export function registerLink(registrationNumber: string | null | undefined, companyName?: string | null): string {
  const digits = normaliseSiret(registrationNumber ?? '');
  if (/^\d{14}$/.test(digits)) {
    return `https://annuaire-entreprises.data.gouv.fr/etablissement/${digits}`;
  }
  const term = digits || companyName?.trim() || '';
  return `https://annuaire-entreprises.data.gouv.fr/rechercher?terme=${encodeURIComponent(term)}`;
}

/** "73282932000074" → "732 829 320 00074", as it reads on a Kbis. */
export function formatSiret(value: string | null | undefined): string {
  const digits = normaliseSiret(value ?? '');
  return /^\d{14}$/.test(digits)
    ? `${digits.slice(0, 3)} ${digits.slice(3, 6)} ${digits.slice(6, 9)} ${digits.slice(9)}`
    : (value ?? '');
}

/**
 * « Pro vérifié par AutoX »: the professionals to verify, oldest request first, and those already
 * decided. For each, the SIRET, company name and town, a link to the public register, and the
 * decision: approve, or reject with a short reason that the professional receives by e-mail.
 *
 * <p>What approving means is what the help centre says: the company was found in the register
 * under this SIRET and name. Nothing about the vehicles or the service.
 */
@Component({
  selector: 'app-admin-pros-page',
  imports: [RouterLink, ReactiveFormsModule, Alert],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './admin-pros-page.html',
  styleUrl: './admin-pros-page.scss',
})
export class AdminProsPage {
  private readonly api = inject(AdminService);
  private readonly errors = inject(ErrorMessageService);
  private readonly router = inject(Router);

  /** `?statut=` — `a-verifier` (default), `verifies` or `refuses`. */
  readonly statut = input<string | undefined>();
  /** `?page=` — one-based. */
  readonly page = input<string | undefined>();

  protected readonly tabs = PRO_TABS;
  protected readonly Status = ProVerificationStatus;
  protected readonly date = formatDateFr;
  protected readonly siret = formatSiret;
  protected readonly register = registerLink;
  protected readonly reasonMax = REJECT_REASON_MAX;

  protected readonly tab = computed(() => {
    const asked = this.statut();
    return asked !== undefined && asked in STATUS_BY_PARAM ? asked : 'a-verifier';
  });
  protected readonly status = computed(() => STATUS_BY_PARAM[this.tab()]);
  protected readonly pageIndex = computed(() => {
    const asked = Number(this.page());
    return Number.isInteger(asked) && asked >= 1 ? asked - 1 : 0;
  });

  protected readonly state = signal<LoadState>('loading');
  protected readonly loadFailure = signal<string | null>(null);
  protected readonly items = signal<AdminProRow[]>([]);
  protected readonly total = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly hasPrevious = computed(() => this.pageIndex() > 0);
  protected readonly hasNext = computed(() => this.pageIndex() + 1 < this.totalPages());
  protected readonly countLine = computed(() => {
    const total = this.total();
    return `${formatIntegerFr(total)} professionnel${total > 1 ? 's' : ''}`;
  });

  /** The row whose rejection is being written, and the one a decision is on its way for. */
  protected readonly rejecting = signal<string | null>(null);
  protected readonly busy = signal<string | null>(null);
  protected readonly actionFailure = signal<{ id: string; message: string } | null>(null);
  protected readonly done = signal<string | null>(null);
  protected readonly reason = new FormControl('', {
    nonNullable: true,
    validators: [requiredText(), Validators.maxLength(REJECT_REASON_MAX)],
  });
  protected readonly reasonError = signal<string | null>(null);

  private generation = 0;

  constructor() {
    effect(() => {
      this.status();
      this.pageIndex();
      this.reload();
    });
  }

  protected reload(): void {
    this.state.set('loading');
    const generation = ++this.generation;
    this.api.proList({ status: this.status(), page: this.pageIndex(), size: PROS_PAGE_SIZE }).subscribe({
      next: (answer) => {
        if (generation !== this.generation) {
          return;
        }
        this.items.set(answer.items ?? []);
        this.total.set(answer.totalElements ?? 0);
        this.totalPages.set(answer.totalPages ?? 1);
        this.loadFailure.set(null);
        this.state.set('ready');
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

  protected approve(row: AdminProRow): void {
    const id = row.userId!;
    this.decide(id, this.api.approvePro({ id }), `${row.companyName} est désormais « Pro vérifié par AutoX ».`);
  }

  protected startRejecting(row: AdminProRow): void {
    this.rejecting.set(row.userId ?? null);
    this.reason.reset('');
    this.reasonError.set(null);
    this.actionFailure.set(null);
  }

  protected cancelRejecting(): void {
    this.rejecting.set(null);
  }

  protected reject(row: AdminProRow): void {
    if (this.reason.invalid) {
      this.reason.markAsTouched();
      this.reasonError.set(firstErrorFr(this.reason.errors));
      return;
    }
    const id = row.userId!;
    this.decide(
      id,
      this.api.rejectPro({ id, rejectProRequest: { reason: this.reason.value.trim() } }),
      `La vérification de ${row.companyName} est refusée ; le motif lui a été envoyé par e-mail.`,
    );
  }

  private decide(id: string, call: Observable<AdminUserActionResult>, message: string): void {
    this.busy.set(id);
    this.actionFailure.set(null);
    call.subscribe({
      next: () => {
        this.busy.set(null);
        this.rejecting.set(null);
        this.done.set(message);
        this.reload();
      },
      error: (error: unknown) => {
        this.busy.set(null);
        this.actionFailure.set({ id, message: this.errors.messageFor(error) });
      },
    });
  }

  protected tabLink(param: string): Record<string, string | null> {
    return { statut: param === 'a-verifier' ? null : param, page: null };
  }

  /** A new tab starts from its first page, and forgets the last decision's message. */
  protected changeTab(): void {
    this.done.set(null);
    this.rejecting.set(null);
  }

  protected goTo(index: number): void {
    void this.router.navigate([], {
      queryParams: { page: index === 0 ? null : index + 1 },
      queryParamsHandling: 'merge',
    });
  }
}
