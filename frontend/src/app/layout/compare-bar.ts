import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink } from '@angular/router';
import { filter, map } from 'rxjs';

import { Comparison } from '../shared/listing/comparison';
import { Icon } from '../shared/ui/icon';

/** The comparison's page. */
export const COMPARISON_PATH = '/comparer';

/** Pages the bar stays off: the comparison itself, selling, the back office. */
const HIDDEN_ON = /^\/(?:comparer|admin|vendre|mes-annonces)(?:[/?#]|$)/;

/** A listing's page, where a phone has the contact bar along the bottom. */
const LISTING_PAGE = /^\/annonces\/[^/?#]+/;

/**
 * « Comparer (n) »: the way to the comparison, from any page, once a listing is in it.
 *
 * <p>Fixed to the window's bottom left — the assistant has the right — and above a listing
 * page's contact bar on a phone. A landmark of its own, so a screen reader can find it, with the
 * count in the link's name. « Vider » empties the comparison.
 */
@Component({
  selector: 'app-compare-bar',
  imports: [RouterLink, Icon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class.above-bar]': 'onListing()' },
  template: `
    @if (shown()) {
      <aside class="bar" aria-label="Comparaison" data-compare-bar>
        <a class="bar__go" [routerLink]="path">
          <app-icon name="git-compare-arrows" [size]="18" [strokeWidth]="2" />
          <span>Comparer ({{ count() }})</span>
        </a>
        <button class="bar__clear" type="button" (click)="comparison.clear()" aria-label="Vider la comparaison" title="Vider la comparaison">
          <app-icon name="x" [size]="18" />
        </button>
      </aside>
    }
  `,
  styles: `
    @use '../../styles/tokens' as t;

    .bar {
      position: fixed;
      z-index: 40;
      left: var(--s-4);
      bottom: calc(var(--s-4) + env(safe-area-inset-bottom));
      display: inline-flex;
      align-items: center;
      gap: var(--s-1);
      padding: var(--s-1);
      border-radius: var(--r-pill);
      background: var(--c-dark);
      color: var(--c-on-dark);
      box-shadow: var(--shadow-overlay);
    }

    :host(.above-bar) .bar {
      @media (max-width: calc(t.$bp-lg - 0.02px)) {
        bottom: calc(80px + env(safe-area-inset-bottom));
      }
    }

    .bar__go,
    .bar__clear {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      min-height: 40px;
      border-radius: var(--r-pill);
      color: inherit;

      &:hover {
        background: var(--c-dark-raised);
      }

      &:focus-visible {
        outline: 2px solid var(--c-on-dark);
        outline-offset: 2px;
      }

      @include t.touch {
        min-height: 44px;
      }
    }

    .bar__go {
      gap: var(--s-2);
      padding: 0 var(--s-4) 0 var(--s-3);
      font-size: var(--t-sm);
      font-weight: var(--fw-bold);
      text-decoration: none;
    }

    .bar__clear {
      width: 40px;
      padding: 0;
      border: 0;
      background: none;
      cursor: pointer;

      @include t.touch {
        width: 44px;
      }
    }
  `,
})
export class CompareBar {
  protected readonly comparison = inject(Comparison);
  private readonly router = inject(Router);

  protected readonly path = COMPARISON_PATH;
  protected readonly count = this.comparison.count;

  private readonly url = toSignal(
    this.router.events.pipe(
      filter((event) => event instanceof NavigationEnd),
      map((event) => event.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );

  protected readonly onListing = computed(() => LISTING_PAGE.test(this.url()));
  protected readonly shown = computed(() => this.count() > 0 && !HIDDEN_ON.test(this.url()));
}
