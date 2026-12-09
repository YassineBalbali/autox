import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { PublicListingSummary } from '../../core/api';
import { Icon } from '../ui/icon';
import { COMPARISON_LIMIT, Comparison } from './comparison';

/**
 * « Comparer »: puts the listing in the comparison, or takes it out.
 *
 * <p>A toggle button, like the heart: `aria-pressed` carries the state and the name says which
 * listing. A full comparison does not disable the button — a disabled button cannot be focused,
 * so it could not say why — it stays focusable, marked `aria-disabled`, and its name says the
 * comparison already holds {@link COMPARISON_LIMIT} listings.
 *
 * <p>`chip` is the small pill in a result's foot, above the result's stretched link, so a click
 * compares and does not open the listing; `button` is the pill button on the listing's page.
 */
@Component({
  selector: 'app-compare-toggle',
  imports: [Icon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <button
      class="compare"
      [class.compare--chip]="variant() === 'chip'"
      [class.btn]="variant() === 'button'"
      [class.btn--quiet]="variant() === 'button'"
      type="button"
      data-compare
      [attr.aria-pressed]="chosen()"
      [attr.aria-disabled]="blocked() ? 'true' : null"
      [attr.aria-label]="label()"
      [attr.title]="hint()"
      (click)="toggle($event)"
    >
      <app-icon [name]="chosen() ? 'check' : 'git-compare-arrows'" [size]="variant() === 'chip' ? 15 : 18" [strokeWidth]="2" />
      <span class="compare__text" aria-hidden="true">{{ chosen() ? 'Comparée' : 'Comparer' }}</span>
    </button>
  `,
  styles: `
    @use '../../../styles/tokens' as t;

    :host {
      display: inline-block;
      position: relative;
      // Above the stretched link of the result it sits on.
      z-index: 1;
    }

    .compare {
      gap: var(--s-1);
    }

    // In a result's foot: a small outlined pill, filled dark once chosen.
    .compare--chip {
      position: relative;
      display: inline-flex;
      align-items: center;
      min-height: 2rem;
      padding: 0 var(--s-3) 0 var(--s-2);
      border: 1px solid var(--c-line-strong);
      border-radius: var(--r-pill);
      background: var(--c-surface);
      color: var(--c-ink);
      font: inherit;
      font-size: var(--t-xs);
      font-weight: var(--fw-bold);
      white-space: nowrap;
      cursor: pointer;

      &:hover {
        border-color: var(--c-ink-soft);
      }

      &:focus-visible {
        outline: 2px solid var(--c-focus);
        outline-offset: 2px;
      }

      // A finger's target on a phone, around the same pill: 44px tall.
      @include t.touch {
        &::after {
          content: '';
          position: absolute;
          inset: -6px 0;
        }
      }

      &[aria-pressed='true'] {
        border-color: var(--c-dark);
        background: var(--c-dark);
        color: var(--c-on-dark);
      }
    }

    .compare[aria-disabled='true'] {
      cursor: not-allowed;
      opacity: 0.7;
    }

  `,
})
export class CompareToggle {
  private readonly comparison = inject(Comparison);

  readonly listingId = input.required<string>();
  /** What the listing is called, for the button's accessible name. */
  readonly name = input.required<string>();
  /** The listing as shown, kept until the comparison page has it as it is now. */
  readonly listing = input<PublicListingSummary | null>(null);
  readonly variant = input<'chip' | 'button'>('chip');

  protected readonly chosen = computed(() => this.comparison.has(this.listingId()));
  protected readonly blocked = computed(() => !this.chosen() && this.comparison.full());

  protected readonly label = computed(() => {
    if (this.chosen()) {
      return `Retirer ${this.name()} de la comparaison`;
    }
    return this.blocked()
      ? `Comparer ${this.name()} : la comparaison contient déjà ${COMPARISON_LIMIT} annonces, retirez-en une`
      : `Comparer ${this.name()}`;
  });

  protected readonly hint = computed(() => {
    if (this.chosen()) {
      return 'Retirer de la comparaison';
    }
    return this.blocked() ? `${COMPARISON_LIMIT} annonces au plus : retirez-en une pour ajouter celle-ci` : 'Ajouter à la comparaison';
  });

  protected toggle(event: Event): void {
    // The result around the button is a link; this click is not for it.
    event.preventDefault();
    event.stopPropagation();
    this.comparison.toggle(this.listingId(), this.listing());
  }
}
