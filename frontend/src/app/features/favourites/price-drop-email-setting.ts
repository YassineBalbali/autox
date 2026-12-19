import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';

import { PushService } from '../../core/api';

/**
 * The opt-in daily e-mail of price drops on favourites (D11): off until asked for, at most one a
 * day, with an unsubscribe link in each. Shown on « Mes favoris » once they are on the account.
 */
@Component({
  selector: 'app-price-drop-email-setting',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (loaded()) {
      <label class="drop-mail">
        <input type="checkbox" data-price-drop-email [checked]="on()" [disabled]="saving()" (change)="toggle($event)" />
        <span>
          <strong>M’envoyer un e-mail quand le prix d’un favori baisse</strong>
          <span class="meta">Au plus un par jour, pour une baisse d’au moins 2 % et 100 €.</span>
        </span>
      </label>
      @if (failed()) {
        <p class="meta drop-mail__error" role="alert">Le réglage n’a pas pu être enregistré. Réessayez.</p>
      }
    }
  `,
  styles: `
    .drop-mail {
      display: flex;
      align-items: flex-start;
      gap: var(--s-2);
      cursor: pointer;

      input {
        margin-top: 0.2rem;
      }

      > span {
        display: flex;
        flex-direction: column;
      }
    }

    .drop-mail__error {
      margin: 0;
      color: var(--c-danger);
    }
  `,
})
export class PriceDropEmailSetting implements OnInit {
  private readonly api = inject(PushService);

  protected readonly loaded = signal(false);
  protected readonly on = signal(false);
  protected readonly saving = signal(false);
  protected readonly failed = signal(false);

  ngOnInit(): void {
    this.api.notificationSettings().subscribe({
      next: (settings) => {
        this.on.set(settings.priceDropEmail);
        this.loaded.set(true);
      },
      error: () => undefined,
    });
  }

  protected toggle(event: Event): void {
    const wanted = (event.target as HTMLInputElement).checked;
    this.saving.set(true);
    this.failed.set(false);
    this.api.updateNotificationSettings({ notificationSettingsUpdate: { priceDropEmail: wanted } }).subscribe({
      next: (settings) => {
        this.on.set(settings.priceDropEmail);
        this.saving.set(false);
      },
      error: () => {
        (event.target as HTMLInputElement).checked = this.on();
        this.saving.set(false);
        this.failed.set(true);
      },
    });
  }
}
