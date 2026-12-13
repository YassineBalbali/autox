import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { AppealSummary, ModerationService, ReportAppealView } from '../../core/api';
import { skipAuth } from '../../core/auth/auth.service';
import { ErrorMessageService } from '../../core/errors/error-message.service';
import { formatDateFr } from '../../shared/format/date';
import { Alert } from '../../shared/ui/alert';
import { ContactAddress } from '../info/info-page';
import { APPEAL_MAX_LENGTH, APPEAL_MIN_LENGTH, AppealStatusNote } from './appeal-status';

/**
 * Where « Contester cette décision » in a report's outcome e-mail lands (DSA Art. 20): the person
 * who reported something we left online can ask for it to be looked at again. No sign-in — the
 * reporter may not have an account; the token in the link is the authority, and the page sends
 * it in a POST body, never in a request URL.
 */
@Component({
  selector: 'app-report-appeal-page',
  imports: [FormsModule, Alert, AppealStatusNote, ContactAddress],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="form-column stack">
      <header>
        <h1 class="page-title">Contester une décision</h1>
      </header>
      <div class="panel stack">
        @switch (state()) {
          @case ('loading') {
            <p class="meta" aria-busy="true">Chargement…</p>
          }
          @case ('failed') {
            <app-alert kind="error" data-appeal-link-failed>
              Ce lien n’est pas valable.
            </app-alert>
            <p class="meta">Pour contester une décision sans ce lien, écrivez-nous à <app-contact-address />.</p>
          }
          @case ('ready') {
            @if (view(); as report) {
              <p>
                Vous avez signalé {{ report.what }}.
                @if (report.decidedAt) {
                  Le {{ decidedOn() }}, notre équipe a décidé de ne pas le retirer.
                } @else {
                  Votre signalement est de nouveau en cours d’examen.
                }
              </p>

              @if (appeal(); as sent) {
                <app-appeal-status [appeal]="sent" />
              } @else if (open()) {
                <form class="stack" (ngSubmit)="send()">
                  <div class="field">
                    <label class="field__label" for="appeal-text">Pourquoi cette décision devrait-elle être revue ?</label>
                    <p class="field__hint" id="appeal-text-hint">
                      Un autre modérateur que celui qui a décidé réexamine le signalement. Vous pouvez contester
                      jusqu’au {{ until() }}, une fois.
                    </p>
                    <textarea
                      id="appeal-text"
                      name="text"
                      class="input"
                      rows="6"
                      aria-describedby="appeal-text-hint"
                      [maxlength]="max"
                      [(ngModel)]="text"
                      [disabled]="sending()"
                    ></textarea>
                    <p class="meta">{{ text().length }} / {{ max }}</p>
                  </div>
                  @if (failure()) {
                    <app-alert kind="error">{{ failure() }}</app-alert>
                  }
                  <div class="form-actions">
                    <button class="btn btn--primary" type="submit" data-action="send-appeal" [disabled]="!canSend()">
                      Envoyer la contestation
                    </button>
                  </div>
                </form>
              } @else {
                <p class="meta" data-appeal-closed>
                  Le délai de 6 mois pour contester cette décision est passé.
                </p>
              }
              <p class="meta">
                Vous pouvez aussi vous adresser à un organisme de règlement extrajudiciaire des litiges certifié
                (article 21 du règlement sur les services numériques), ou saisir le juge.
              </p>
            }
          }
        }
      </div>
    </div>
  `,
})
export class ReportAppealPage implements OnInit {
  private readonly api = inject(ModerationService);
  private readonly errors = inject(ErrorMessageService);

  /** From the query string, `?jeton=`. Never rendered. */
  readonly jeton = input('');

  protected readonly max = APPEAL_MAX_LENGTH;
  protected readonly state = signal<'loading' | 'ready' | 'failed'>('loading');
  protected readonly view = signal<ReportAppealView | null>(null);
  protected readonly sentNow = signal<AppealSummary | null>(null);
  protected readonly text = signal('');
  protected readonly sending = signal(false);
  protected readonly failure = signal<string | null>(null);

  protected readonly appeal = computed(() => this.sentNow() ?? this.view()?.appeal ?? null);
  protected readonly decidedOn = computed(() => formatDateFr(this.view()?.decidedAt));
  protected readonly until = computed(() => formatDateFr(this.view()?.contestableUntil));
  protected readonly open = computed(() => {
    const until = this.view()?.contestableUntil;
    return !!this.view()?.decidedAt && !!until && new Date(until).getTime() > Date.now();
  });
  protected readonly canSend = computed(() => !this.sending() && this.text().trim().length >= APPEAL_MIN_LENGTH);

  private token(): string {
    return this.jeton().trim();
  }

  ngOnInit(): void {
    const token = this.token();
    if (!token) {
      this.state.set('failed');
      return;
    }
    this.api.reportAppeal({ tokenRequest: { token } }, 'body', false, { context: skipAuth() }).subscribe({
      next: (view) => {
        this.view.set(view);
        this.state.set('ready');
      },
      error: () => this.state.set('failed'),
    });
  }

  protected send(): void {
    if (!this.canSend()) {
      return;
    }
    this.sending.set(true);
    this.failure.set(null);
    const request = { token: this.token(), text: this.text().trim() };
    this.api.contestReport({ reportAppealRequest: request }, 'body', false, { context: skipAuth() }).subscribe({
      next: (appeal) => {
        this.sending.set(false);
        this.sentNow.set(appeal);
      },
      error: (error: unknown) => {
        this.sending.set(false);
        this.failure.set(this.errors.translate(error).message);
      },
    });
  }
}
