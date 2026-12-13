import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal, untracked } from '@angular/core';

import { ErrorCode, ListingReportReason, ListingsService, ModerationService } from '../../core/api';
import { ErrorMessageService } from '../../core/errors/error-message.service';
import { LISTING_REPORT_REASONS } from '../../shared/listing/listing-report.fr';
import { LISTING_REPORT_NOTE_MAX_LENGTH, canSubmitReport, reportNotePlaceholder } from '../messages/messaging';
import { Alert } from '../../shared/ui/alert';

/**
 * "Signaler cette annonce", under the description, for anyone but its seller (DSA Art. 16).
 *
 * <p>A reason; an explanation that « Contenu illicite » and « Autre » require; the good-faith
 * statement, always. Signed in, a listing is reported once per person: the button gives way to a
 * line saying so, whether the report was made now or on an earlier visit. Signed out, a name and
 * an address too, and the notice reaches the moderators once the link sent there is opened. The
 * listing does not change; a moderator decides, and the form says that too.
 */
@Component({
  selector: 'app-report-listing',
  imports: [Alert],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (confirmationSentTo(); as address) {
      <p class="meta" data-notice-sent role="status">
        Vérifiez votre boîte mail : pour que votre signalement soit transmis, cliquez sur le lien que nous venons
        d’envoyer à {{ address }}. Il est valable 24 heures.
      </p>
    } @else if (reported()) {
      <p class="meta" data-reported>
        @if (justReported()) {
          Merci : l’annonce a été signalée aux modérateurs.
        } @else {
          Vous avez signalé cette annonce.
        }
      </p>
    } @else if (!open()) {
      <button class="btn btn--quiet btn--sm report-open" type="button" data-action="report-listing" (click)="open.set(true)">
        Signaler cette annonce
      </button>
    } @else {
      <form class="report" (submit)="submit($event)" aria-labelledby="signaler-annonce">
        <p class="report__title" id="signaler-annonce">Signaler cette annonce</p>
        <fieldset class="report__reasons">
          <legend class="visually-hidden">Motif du signalement</legend>
          @for (option of reasons; track option.reason) {
            <label class="report__reason">
              <input
                type="radio"
                name="listing-report-reason"
                [value]="option.reason"
                [checked]="reason() === option.reason"
                (change)="reason.set(option.reason)"
              />
              {{ option.label }}
            </label>
          }
        </fieldset>
        @if (!signedIn()) {
          <div class="report__who">
            <label class="report__field">
              <span>Votre nom</span>
              <input class="input" type="text" name="name" autocomplete="name" maxlength="100" data-field="name"
                [value]="name()" (input)="name.set($any($event.target).value)" />
            </label>
            <label class="report__field">
              <span>Votre adresse e-mail</span>
              <input class="input" type="email" name="email" autocomplete="email" maxlength="255" data-field="email"
                [value]="email()" (input)="email.set($any($event.target).value)" />
            </label>
          </div>
        }
        <label class="visually-hidden" for="listing-report-note">Précisions</label>
        <textarea
          id="listing-report-note"
          class="input report__note"
          rows="3"
          [attr.maxlength]="noteMaxLength"
          [placeholder]="placeholder()"
          [value]="note()"
          (input)="note.set($any($event.target).value)"
        ></textarea>
        <label class="report__good-faith">
          <input type="checkbox" data-field="good-faith" [checked]="goodFaith()" (change)="goodFaith.set($any($event.target).checked)" />
          Je déclare de bonne foi que les informations de ce signalement sont exactes et complètes.
        </label>
        <p class="meta report__hint">
          L’annonce reste en ligne jusqu’à la décision d’un modérateur. Le vendeur ne sait pas qui l’a signalée.
          @if (!signedIn()) {
            Nous vous écrirons à cette adresse pour confirmer votre signalement, puis pour vous dire ce qui a été décidé.
          }
          Un signalement abusif peut être ignoré.
        </p>
        @if (failure()) {
          <app-alert kind="error">{{ failure() }}</app-alert>
        }
        <div class="report__actions">
          <button class="btn btn--danger btn--sm" type="submit" data-action="send-report" [disabled]="!canSubmit()">Signaler</button>
          <button class="btn btn--quiet btn--sm" type="button" (click)="open.set(false)">Annuler</button>
        </div>
      </form>
    }
  `,
  styles: `
    :host {
      display: block;
    }

    .report {
      display: grid;
      gap: var(--s-2);
      max-width: 34rem;
      padding: var(--s-3);
      border: var(--border);
      border-radius: var(--r-md);
      background: var(--c-surface);
    }

    .report__title {
      margin: 0;
      font-size: var(--t-sm);
      font-weight: var(--fw-bold);
    }

    .report__reasons {
      display: grid;
      gap: var(--s-1);
      margin: 0;
      padding: 0;
      border: 0;
    }

    .report__reason {
      display: flex;
      align-items: center;
      gap: var(--s-2);
      min-height: 32px;
      font-size: var(--t-sm);
    }

    .report__note {
      resize: vertical;
    }

    .report__who {
      display: grid;
      gap: var(--s-2);
    }

    .report__field {
      display: grid;
      gap: var(--s-1);
      font-size: var(--t-sm);
      font-weight: var(--fw-semibold);
    }

    .report__good-faith {
      display: flex;
      align-items: flex-start;
      gap: var(--s-2);
      font-size: var(--t-sm);

      input {
        margin-top: 3px;
      }
    }

    .report__hint {
      margin: 0;
    }

    .report__actions {
      display: flex;
      gap: var(--s-2);
    }
  `,
})
export class ReportListing {
  private readonly api = inject(ListingsService);
  private readonly moderation = inject(ModerationService);
  private readonly errors = inject(ErrorMessageService);

  readonly listingId = input.required<string>();
  /** Signed out, the form asks for a name and an address, and sends a notice to confirm. */
  readonly signedIn = input(true);

  protected readonly reasons = LISTING_REPORT_REASONS;
  protected readonly open = signal(false);
  protected readonly reason = signal<ListingReportReason | null>(null);
  protected readonly note = signal('');
  protected readonly sending = signal(false);
  protected readonly failure = signal<string | null>(null);
  protected readonly reported = signal(false);
  protected readonly justReported = signal(false);
  protected readonly name = signal('');
  protected readonly email = signal('');
  protected readonly goodFaith = signal(false);
  /** Signed out, once sent: the address the confirmation link went to. */
  protected readonly confirmationSentTo = signal<string | null>(null);

  protected readonly canSubmit = computed(
    () =>
      canSubmitReport(this.reason(), this.note()) &&
      this.goodFaith() &&
      (this.signedIn() || (this.name().trim().length > 0 && EMAIL.test(this.email().trim()))) &&
      !this.sending(),
  );
  protected readonly placeholder = computed(() => reportNotePlaceholder(this.reason()));
  protected readonly noteMaxLength = LISTING_REPORT_NOTE_MAX_LENGTH;

  constructor() {
    // Whether this visitor already reported it, on an earlier visit. A failure here leaves the
    // button: the server still refuses a second report, and the form then says so.
    effect(() => {
      const id = this.listingId();
      const signedIn = this.signedIn();
      untracked(() => {
        this.reported.set(false);
        this.justReported.set(false);
        this.confirmationSentTo.set(null);
        this.open.set(false);
        if (!signedIn) {
          return;
        }
        this.api.listingReportStatus({ listingId: id }).subscribe({
          next: (status) => this.reported.set(!!status.reported),
          error: () => undefined,
        });
      });
    });
  }

  protected submit(event: Event): void {
    event.preventDefault();
    const reason = this.reason();
    if (!this.canSubmit() || !reason) {
      return;
    }
    this.sending.set(true);
    this.failure.set(null);
    const note = this.note().trim();
    if (!this.signedIn()) {
      const email = this.email().trim();
      this.moderation
        .noticeListing({
          listingId: this.listingId(),
          noticeRequest: { name: this.name().trim(), email, reason, goodFaith: true, ...(note ? { note } : {}) },
        })
        .subscribe({
          next: () => {
            this.sending.set(false);
            this.confirmationSentTo.set(email);
          },
          error: (error: unknown) => {
            this.sending.set(false);
            this.failure.set(this.errors.translate(error).message);
          },
        });
      return;
    }
    this.api
      .reportListing({
        listingId: this.listingId(),
        reportListingRequest: { reason, goodFaith: true, ...(note ? { note } : {}) },
      })
      .subscribe({
        next: () => {
          this.sending.set(false);
          this.justReported.set(true);
          this.reported.set(true);
        },
        error: (error: unknown) => {
          this.sending.set(false);
          const translated = this.errors.translate(error);
          if (translated.code === ErrorCode.LISTING_ALREADY_REPORTED) {
            this.reported.set(true);
            return;
          }
          this.failure.set(translated.message);
        },
      });
  }
}

/** An address worth sending a link to; the server checks it properly. */
const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
