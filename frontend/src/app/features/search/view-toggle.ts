import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { ResultsView } from './view-preference';

const OPTIONS: readonly { value: ResultsView; label: string }[] = [
  { value: 'liste', label: 'Liste' },
  { value: 'grille', label: 'Grille' },
];

/**
 * The list/grid switch in the results toolbar.
 *
 * <p>Two buttons that behave as one control: `aria-pressed` says which is on, and the
 * group's label says what they switch. Words rather than icons — "Liste" and "Grille"
 * need no legend, and two near-identical glyphs of lines and squares do.
 *
 * <p>Holds no state. The choice belongs to {@link ViewPreference}; this reports a click.
 */
@Component({
  selector: 'app-view-toggle',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="view-toggle" role="group" aria-label="Affichage des résultats" i18n-aria-label="@@viewLabel">
      @for (option of options; track option.value) {
        <button
          class="view-toggle__button"
          type="button"
          [class.view-toggle__button--on]="view() === option.value"
          [attr.aria-pressed]="view() === option.value"
          (click)="changed.emit(option.value)"
        >
          {{ option.label }}
        </button>
      }
    </div>
  `,
  styles: `
    // Segmented, as the home page's tabs: the options in one grey pill, the chosen one white.
    .view-toggle {
      display: inline-flex;
      gap: var(--s-0);
      padding: var(--s-1);
      border-radius: var(--r-pill);
      background: var(--c-surface-sunk);
    }

    .view-toggle__button {
      min-height: 40px;
      padding: 0 var(--s-4);
      border: 0;
      border-radius: var(--r-pill);
      background: none;
      color: var(--c-ink-soft);
      font: inherit;
      font-size: var(--t-sm);
      font-weight: var(--fw-bold);
      cursor: pointer;

      &:hover {
        color: var(--c-ink);
      }
    }

    .view-toggle__button--on,
    .view-toggle__button--on:hover {
      background: var(--c-surface);
      box-shadow: 0 1px 3px rgb(17 17 17 / 12%);
      color: var(--c-ink);
    }
  `,
})
export class ViewToggle {
  readonly view = input.required<ResultsView>();
  readonly changed = output<ResultsView>();

  protected readonly options = OPTIONS;
}
