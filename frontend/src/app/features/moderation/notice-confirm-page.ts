import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ModerationService } from '../../core/api';
import { skipAuth } from '../../core/auth/auth.service';
import { Alert } from '../../shared/ui/alert';

/**
 * Where the link in a notice's confirmation e-mail lands (DSA Art. 16, from someone not signed
 * in). No sign-in: it posts the token as it opens, and the notice reaches the moderators. The API
 * only acts on a POST, so a mail scanner fetching the link does not confirm anything.
 */
@Component({
  selector: 'app-notice-confirm-page',
  imports: [RouterLink, Alert],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="form-column stack">
      <header>
        <h1 class="page-title">Signalement</h1>
      </header>
      <div class="panel stack">
        @switch (state()) {
          @case ('working') {
            <p class="meta" aria-busy="true">Confirmation de votre signalement…</p>
          }
          @case ('done') {
            <app-alert kind="success" data-notice-confirmed>
              Votre signalement
              @if (title(); as listingTitle) {
                de l’annonce « {{ listingTitle }} »
              }
              est confirmé : notre équipe l’examine. Vous recevrez un e-mail quand une décision sera prise.
            </app-alert>
            <p class="meta"><a [routerLink]="['/annonces', listingId()]">Revenir à l’annonce</a></p>
          }
          @case ('failed') {
            <app-alert kind="error" data-notice-failed>
              Ce lien n’est pas valable : il a expiré au bout de 24 heures, ou il a déjà servi. Vous pouvez signaler
              l’annonce à nouveau depuis sa page.
            </app-alert>
            <p class="meta"><a routerLink="/">Revenir à l’accueil</a></p>
          }
        }
      </div>
    </div>
  `,
})
export class NoticeConfirmPage implements OnInit {
  private readonly api = inject(ModerationService);

  /** From the query string, `?jeton=`. Never rendered. */
  readonly jeton = input('');

  protected readonly state = signal<'working' | 'done' | 'failed'>('working');
  protected readonly title = signal<string | null>(null);
  protected readonly listingId = signal<string | null>(null);

  ngOnInit(): void {
    const token = this.jeton().trim();
    if (!token) {
      this.state.set('failed');
      return;
    }
    this.api.confirmNotice({ tokenRequest: { token } }, 'body', false, { context: skipAuth() }).subscribe({
      next: (confirmed) => {
        this.title.set(confirmed.listingTitle ?? null);
        this.listingId.set(confirmed.listingId);
        this.state.set('done');
      },
      error: () => this.state.set('failed'),
    });
  }
}
