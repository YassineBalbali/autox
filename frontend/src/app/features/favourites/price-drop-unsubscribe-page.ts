import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { FavouritesService } from '../../core/api';
import { skipAuth } from '../../core/auth/auth.service';
import { Alert } from '../../shared/ui/alert';

/**
 * Where the price-drop e-mail's unsubscribe link lands. One click and no sign-in, as the alerts'
 * page: it posts the signed token as it opens, so a mail scanner fetching the link changes nothing.
 */
@Component({
  selector: 'app-price-drop-unsubscribe-page',
  imports: [RouterLink, Alert],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="form-column stack">
      <header>
        <h1 class="page-title">Baisses de prix par e-mail</h1>
      </header>
      <div class="panel stack">
        @switch (state()) {
          @case ('working') {
            <p class="meta" aria-busy="true">Désactivation de l’e-mail…</p>
          }
          @case ('done') {
            <app-alert kind="success" data-unsubscribed>
              Vous ne recevrez plus l’e-mail des baisses de prix. Vos favoris restent sur votre compte.
            </app-alert>
          }
          @case ('failed') {
            <app-alert kind="error" data-unsubscribe-failed>
              Ce lien n’est pas valable. Vous pouvez arrêter cet e-mail depuis Mon compte.
            </app-alert>
          }
        }
        <p class="meta"><a routerLink="/favoris">Voir mes favoris</a></p>
      </div>
    </div>
  `,
})
export class PriceDropUnsubscribePage implements OnInit {
  private readonly api = inject(FavouritesService);

  /** From the query string. Never rendered. */
  readonly token = input('');

  protected readonly state = signal<'working' | 'done' | 'failed'>('working');

  ngOnInit(): void {
    const token = this.token().trim();
    if (!token) {
      this.state.set('failed');
      return;
    }
    this.api
      .unsubscribeFromPriceDrops({ favouriteUnsubscribeRequest: { token } }, 'body', false, { context: skipAuth() })
      .subscribe({ next: () => this.state.set('done'), error: () => this.state.set('failed') });
  }
}
