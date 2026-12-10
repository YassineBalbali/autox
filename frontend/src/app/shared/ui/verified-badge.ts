import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { Icon } from './icon';

/** Where the help centre explains what the badge does and does not mean. */
export const VERIFIED_HELP_LINK = { path: '/aide', fragment: 'pro-verifie' } as const;

/**
 * « Pro vérifié par AutoX »: an administrator found this professional's company in the public
 * register under the SIRET and name it gave. Nothing more: not the vehicles, not the service.
 * The help centre says so, and `linked` points there.
 *
 * <p>`compact` is for a result card, where a line is short: « Pro vérifié » shows, and a screen
 * reader still hears the whole label.
 */
@Component({
  selector: 'app-verified-badge',
  imports: [RouterLink, Icon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (linked()) {
      <a
        class="verified"
        data-verified
        [routerLink]="help.path"
        [fragment]="help.fragment"
        title="Ce que signifie le badge"
        i18n-title="@@verifiedBadgeHelp"
      >
        <app-icon name="badge-check" [size]="16" />
        <span i18n="@@verifiedBadge">Pro vérifié par AutoX</span>
      </a>
    } @else {
      <span class="verified" data-verified [class.verified--compact]="compact()">
        <app-icon name="badge-check" [size]="compact() ? 14 : 16" />
        @if (compact()) {
          <span i18n="@@verifiedBadgeShort">Pro vérifié</span><span class="visually-hidden" i18n="@@verifiedBadgeRest"> par AutoX</span>
        } @else {
          <span i18n="@@verifiedBadge">Pro vérifié par AutoX</span>
        }
      </span>
    }
  `,
  styles: `
    :host {
      display: inline-flex;
    }
    .verified {
      display: inline-flex;
      align-items: center;
      gap: var(--s-1);
      padding: var(--s-0) var(--s-2);
      border-radius: 999px;
      background: var(--c-success-soft);
      color: var(--c-success);
      font-size: 0.875rem;
      font-weight: 600;
      line-height: 1.4;
      white-space: nowrap;
      text-decoration: none;
    }
    a.verified:hover {
      text-decoration: underline;
    }
    .verified--compact {
      padding: 0 var(--s-1);
      font-size: 0.8125rem;
    }
  `,
})
export class VerifiedBadge {
  /** Short label, for a result card. */
  readonly compact = input(false);
  /** A link to the help centre's explanation, where there is room to follow one. */
  readonly linked = input(false);

  protected readonly help = VERIFIED_HELP_LINK;
}
