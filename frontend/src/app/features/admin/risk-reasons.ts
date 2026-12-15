import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ListingRiskView } from '../../core/api';
import { formatDateFr } from '../../shared/format/date';

/**
 * What detection found on a listing, for the moderator: the score and each reason in a sentence
 * (« Prix à 41 % de la médiane de 12 annonces comparables (12 900 €) »), strongest first.
 *
 * A flag is a reason to look, not a verdict: the wording says « à vérifier », and the decision
 * stays the moderator's. Below the flag, reasons found are still shown, quieter: a moderator who
 * opens the card should see what detection saw. Nothing is shown when nothing was found.
 */
@Component({
  selector: 'app-risk-reasons',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink],
  template: `
    @if (reasons().length) {
      <section class="risk" [class.risk--flagged]="flagged()" data-risk [attr.data-flagged]="flagged()">
        <h3 class="risk__title">
          @if (flagged()) {
            Signalée par la détection : à vérifier
          } @else {
            Indices relevés par la détection
          }
          <span class="risk__score" data-risk-score>score {{ risk()!.score }} / 100</span>
        </h3>
        <ul class="risk__reasons">
          @for (reason of reasons(); track $index) {
            <li data-risk-reason [attr.data-code]="reason.code">
              <span class="risk__code">{{ reason.code }}</span>
              <span>{{ reason.text }}</span>
              <span class="risk__weight">+{{ reason.weight }}</span>
              @if (reason.photo; as photo) {
                <!-- S2: the moderator compares the two pictures by eye. -->
                <div class="risk__photos" data-risk-photos>
                  <figure>
                    @if (photo.ourUrl) {
                      <img [src]="photo.ourUrl" alt="Photo de cette annonce" loading="lazy" />
                    }
                    <figcaption>Cette annonce</figcaption>
                  </figure>
                  <figure>
                    @if (photo.theirUrl) {
                      <img [src]="photo.theirUrl" alt="Photo publiée plus tôt" loading="lazy" />
                    } @else {
                      <span class="risk__gone">Photo effacée avec son annonce</span>
                    }
                    <figcaption>
                      @if (photo.theirListingGone) {
                        Annonce supprimée
                      } @else {
                        <a [routerLink]="['/annonces', photo.theirListingId]">{{ photo.theirTitle }}</a>
                      }
                      · {{ photo.distance === 0 ? 'identique' : photo.distance + ' bits d’écart sur 64' }}
                    </figcaption>
                  </figure>
                </div>
              }
              @if (reason.accounts.length) {
                <!-- S6: the accounts, never the phone or the address. -->
                <ul class="risk__accounts" data-risk-accounts>
                  @for (account of reason.accounts; track account.userId) {
                    <li>
                      <a [routerLink]="['/admin/utilisateurs', account.userId]">{{ account.displayName ?? 'Compte supprimé' }}</a>
                      @if (account.suspended) {
                        <span class="risk__suspended">suspendu{{ account.deleted ? ', supprimé' : '' }}</span>
                      }
                    </li>
                  }
                </ul>
              }
            </li>
          }
        </ul>
        @if (computedOn()) {
          <p class="risk__when">
            Calculé le {{ computedOn() }}. Une personne décide toujours : une annonce retenue n’est jamais publiée ni
            refusée automatiquement.
          </p>
        }
      </section>
    }
  `,
  styles: `
    :host {
      display: block;
    }

    .risk {
      padding: var(--s-3);
      border: 1px solid var(--c-line-strong);
      border-radius: var(--r-md);
      background: var(--c-surface);
    }

    .risk--flagged {
      border-color: var(--c-warn);
      background: var(--c-warn-soft);
    }

    .risk__title {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      gap: var(--s-2);
      font-size: var(--t-sm);
      font-weight: var(--fw-bold);
    }

    .risk--flagged .risk__title {
      color: var(--c-warn);
    }

    .risk__score {
      margin-left: auto;
      font-size: var(--t-xs);
      font-variant-numeric: tabular-nums;
      color: var(--c-ink-soft);
    }

    .risk__reasons {
      display: grid;
      gap: var(--s-1);
      margin: var(--s-2) 0 0;
      padding: 0;
      list-style: none;
      font-size: var(--t-sm);
    }

    .risk__reasons > li {
      display: grid;
      grid-template-columns: 2rem minmax(0, 1fr) auto;
      gap: var(--s-2);
      align-items: baseline;
    }

    .risk__code,
    .risk__weight {
      font-size: var(--t-xs);
      font-weight: var(--fw-bold);
      font-variant-numeric: tabular-nums;
      color: var(--c-ink-soft);
    }

    .risk__photos {
      grid-column: 2 / -1;
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: var(--s-2);
      margin: var(--s-1) 0;
    }

    .risk__photos figure {
      margin: 0;
      display: grid;
      gap: var(--s-1);
    }

    .risk__photos img {
      width: 100%;
      aspect-ratio: 4 / 3;
      object-fit: cover;
      border-radius: var(--r-sm);
      background: var(--c-line);
    }

    .risk__photos figcaption,
    .risk__gone {
      font-size: var(--t-xs);
      color: var(--c-ink-soft);
    }

    .risk__accounts {
      grid-column: 2 / -1;
      display: flex;
      flex-wrap: wrap;
      gap: var(--s-1) var(--s-3);
      margin: 0;
      padding: 0;
      list-style: none;
      font-size: var(--t-xs);
    }

    .risk__suspended {
      margin-left: var(--s-1);
      font-weight: var(--fw-bold);
      color: var(--c-danger);
    }

    .risk__when {
      margin-top: var(--s-2);
      font-size: var(--t-xs);
      color: var(--c-ink-soft);
    }
  `,
})
export class RiskReasons {
  readonly risk = input<ListingRiskView | null | undefined>(null);

  protected readonly reasons = computed(() => this.risk()?.reasons ?? []);
  protected readonly flagged = computed(() => this.risk()?.flagged === true);
  protected readonly computedOn = computed(() => formatDateFr(this.risk()?.computedAt));
}
