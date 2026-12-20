import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  inject,
  input,
  viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router } from '@angular/router';
import { filter, map } from 'rxjs';

import { Icon } from '../../shared/ui/icon';
import { Assistant } from './assistant';
import { AssistantPanel } from './assistant-panel';
import { WORDS } from './assistant.fr';

/** The listing a page is about: « /annonces/:id ». */
const LISTING_PAGE = /^\/annonces\/([^/?#]+)/;

/**
 * The help pages' paths, as in frontend/content/help.fr.json. Written out rather than read from the
 * file, so the first download does not carry every help text; assistant.spec.ts checks the two
 * agree.
 */
export const HELP_PATHS: readonly string[] = [
  '/aide',
  '/comment-ca-marche',
  '/conseils-achat',
  '/conseils-vente',
  '/pro',
  '/signalement',
  '/a-propos',
];

/**
 * Where the assistant is offered (docs/assistant-plan.md, 8.2, and the home page by decision of
 * 29 November 2026): the home page, the searches and their results, the listing pages and the help
 * pages. Not the sell flow, the account, the messages, the sign-in pages or the back office.
 */
export function offersAssistant(url: string): boolean {
  const path = url.split(/[?#]/, 1)[0].replace(/\/$/, '') || '/';
  return (
    path === '/' ||
    path === '/recherche' ||
    path === '/neuf' ||
    LISTING_PAGE.test(path) ||
    HELP_PATHS.includes(path)
  );
}

/** The listing whose page a URL is, if it is one. */
export function listingOf(url: string): string | null {
  return LISTING_PAGE.exec(url.split(/[?#]/, 1)[0])?.[1] ?? null;
}

/** The button and the panel; the conversation itself lives in {@link Assistant}, across pages. */
@Component({
  selector: 'app-assistant-dock',
  imports: [Icon, AssistantPanel],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './assistant-dock.scss',
  // On a listing page below the desktop breakpoint, above the page's own contact bar.
  host: { '[class.above-bar]': 'listingId() !== null' },
  template: `
    @if (assistant.enabled()) {
      <!-- The panel's code is not in the first download: fetched once the browser is idle, and
           shown as soon as the assistant is opened. -->
      @defer (when assistant.opened(); prefetch on idle) {
        @if (assistant.opened()) {
          <app-assistant-panel [listingId]="listingId()" (closed)="close()" />
        }
      }
      @if (!assistant.opened()) {
        <button
          #launcher
          class="launcher"
          type="button"
          [class.launcher--busy]="assistant.busy()"
          [attr.aria-label]="words.openLabel"
          [attr.aria-describedby]="assistant.busy() ? 'assistant-busy' : null"
          (click)="assistant.open()"
        >
          <app-icon name="message-circle" [size]="20" />
          <span>{{ words.open }}</span>
        </button>
        @if (assistant.busy()) {
          <span id="assistant-busy" class="visually-hidden">{{ words.busyToday }}</span>
        }
      }
    }
  `,
})
export class AssistantDock {
  readonly listingId = input<string | null>(null);

  protected readonly assistant = inject(Assistant);
  private readonly injector = inject(Injector);
  private readonly launcher = viewChild<ElementRef<HTMLButtonElement>>('launcher');
  protected readonly words = WORDS;

  /** Closed, the focus goes back to the button that opened it. */
  protected close(): void {
    this.assistant.close();
    afterNextRender(() => this.launcher()?.nativeElement.focus(), { injector: this.injector });
  }
}

/**
 * The assistant in the shell: on the pages that offer it, the floating « Assistant » button and,
 * once opened, the panel. Absent elsewhere, and absent everywhere when the server has no assistant
 * ({@link Assistant.enabled}). Only this component asks the server, and only on a page that
 * offers it, so the rest of the site never calls the assistant's endpoints.
 */
@Component({
  selector: 'app-assistant-launcher',
  imports: [AssistantDock],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (offered()) {
      <app-assistant-dock [listingId]="listingId()" />
    }
  `,
})
export class AssistantLauncher {
  private readonly router = inject(Router);

  private readonly url = toSignal(
    this.router.events.pipe(
      filter((event) => event instanceof NavigationEnd),
      map((event) => event.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );

  protected offered(): boolean {
    return offersAssistant(this.url());
  }

  protected listingId(): string | null {
    return listingOf(this.url());
  }
}
