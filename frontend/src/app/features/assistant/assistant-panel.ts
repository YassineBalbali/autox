import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { of } from 'rxjs';

import { ErrorCode, ListingsPublicService } from '../../core/api';
import { linkedSegments } from '../../shared/format/linked-text';
import { Icon } from '../../shared/ui/icon';
import { SEARCH_PATH } from '../search/legacy-search-redirect';
import { Assistant, AssistantEntry } from './assistant';
import { AssistantBlockView } from './assistant-block';
import { BLOCK_HEADING, WORDS, fill, routeOf } from './assistant.fr';

/**
 * The errors after which the ordinary search is offered under the message. A spent quota offers it
 * once, in the banner that stays at the top of the thread.
 */
const OFFER_SEARCH: ReadonlySet<ErrorCode | null> = new Set([
  ErrorCode.ASSISTANT_UNAVAILABLE,
  ErrorCode.ASSISTANT_SLOW,
]);

/**
 * The assistant's panel (docs/assistant-plan.md, 8.2): its name and « Assistant automatique (IA) »
 * always in view, the notice before the first message (section 4), the conversation, then the
 * composer.
 *
 * <p>A labelled region, not a dialog: the page stays usable beside it. Opening it puts the focus
 * in the composer; Escape closes it. Each new answer is announced, politely, by its blocks'
 * headings rather than read out whole; "thinking" is a sentence, not only a motion.
 */
@Component({
  selector: 'app-assistant-panel',
  imports: [RouterLink, Icon, AssistantBlockView],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './assistant-panel.html',
  styleUrl: './assistant-panel.scss',
  host: { '(keydown.escape)': 'closed.emit()' },
})
export class AssistantPanel {
  /** The listing whose page is open, sent as the turn's context. */
  readonly listingId = input<string | null>(null);
  readonly closed = output<void>();

  protected readonly assistant = inject(Assistant);
  private readonly injector = inject(Injector);
  private readonly listings = inject(ListingsPublicService);
  private readonly composer = viewChild.required<ElementRef<HTMLInputElement>>('composer');
  private readonly thread = viewChild.required<ElementRef<HTMLElement>>('thread');

  protected readonly words = WORDS;
  protected readonly searchPath = SEARCH_PATH;
  protected readonly notice = linkedSegments(WORDS.notice).map((segment) => ({
    text: segment.text,
    route: segment.path ? routeOf(segment.path) : null,
  }));
  protected readonly suggestions = [WORDS.suggestPrice, WORDS.suggestFinance, WORDS.suggestSimilar];

  /**
   * The listing whose page is open, by its make and model: the context of the next turn, shown above
   * the composer each time the panel is on a listing, whatever the conversation was about before.
   */
  private readonly listing = rxResource({
    params: () => this.listingId(),
    stream: ({ params }) => (params ? this.listings.detail({ id: params }) : of(null)),
  });
  protected readonly about = computed(() => {
    if (!this.listingId()) {
      return null;
    }
    const vehicle = this.listing.hasValue() ? this.listing.value()?.vehicle : undefined;
    const name = [vehicle?.make, vehicle?.model].filter(Boolean).join(' ');
    return name ? fill(WORDS.aboutListing, { listing: name }) : WORDS.aboutThisListing;
  });
  /** The listing a message was last sent about from this panel: its suggestions are then used up. */
  private readonly askedAbout = signal<string | null>(null);
  protected readonly suggesting = computed(
    () => !!this.listingId() && this.askedAbout() !== this.listingId() && this.canSendNow(),
  );

  protected readonly draft = signal('');
  protected readonly counter = computed(() =>
    fill(WORDS.counter, { count: String(this.draft().length), max: String(this.assistant.maxLength()) }),
  );
  protected readonly canSend = computed(() => this.draft().trim().length > 0 && this.canSendNow());
  protected readonly retryLine = computed(() => {
    const retry = this.assistant.retrying();
    return retry ? fill(WORDS.retrying, { seconds: String(retry.seconds) }) : '';
  });

  /** What the live region says about the latest entry. */
  protected readonly announcement = computed(() => {
    // The wait is announced once, as it starts: not each second of the countdown.
    const retry = this.assistant.retrying();
    if (retry) {
      return fill(WORDS.retryingAnnounced, { seconds: String(retry.total) });
    }
    const last = this.assistant.entries().at(-1);
    if (!last || last.kind === 'user') {
      return this.assistant.pending() ? WORDS.thinking : '';
    }
    if (last.kind === 'error') {
      return last.message;
    }
    const headings = [...new Set(last.blocks.map((block) => BLOCK_HEADING[block.type]))];
    return `${WORDS.answer} : ${headings.join(', ')}.`;
  });

  constructor() {
    afterNextRender(() => this.composer().nativeElement.focus());
    // A new answer is read from its start: the message it answers goes to the top of the thread.
    // While waiting, the "thinking" line at the bottom is what is in view.
    effect(() => {
      const answered = this.assistant.entries().at(-1)?.kind !== 'user';
      this.assistant.pending();
      this.assistant.retrying();
      afterNextRender(
        () => {
          const thread = this.thread().nativeElement;
          const asked = [...thread.querySelectorAll<HTMLElement>('.entry--user')].at(-1);
          thread.scrollTop = answered && asked ? asked.offsetTop - thread.offsetTop - 16 : thread.scrollHeight;
        },
        { injector: this.injector },
      );
    });
  }

  protected offersSearch(entry: AssistantEntry): boolean {
    return entry.kind === 'error' && OFFER_SEARCH.has(entry.code);
  }

  protected submit(event: Event): void {
    event.preventDefault();
    this.send(this.draft());
  }

  protected send(text: string): void {
    if (!text.trim() || !this.canSendNow()) {
      return;
    }
    this.assistant.send(text, this.listingId());
    this.askedAbout.set(this.listingId());
    this.draft.set('');
    this.composer().nativeElement.focus();
  }

  /** A refusal's way forward: the first words of a message, to finish. */
  protected start(text: string): void {
    this.draft.set(text);
    const field = this.composer().nativeElement;
    field.focus();
    field.setSelectionRange(text.length, text.length);
  }

  /** Stops the wait; the message comes back to the composer, to send again or change. */
  protected cancelRetry(): void {
    const text = this.assistant.cancelRetry();
    if (text !== null) {
      this.draft.set(text);
    }
    this.composer().nativeElement.focus();
  }

  protected newConversation(): void {
    this.assistant.reset();
    this.draft.set('');
    this.composer().nativeElement.focus();
  }

  protected typed(event: Event): void {
    this.draft.set((event.target as HTMLInputElement).value);
  }

  private canSendNow(): boolean {
    return (
      !this.assistant.pending() && !this.assistant.retrying() && !this.assistant.over() && !this.assistant.busy()
    );
  }
}
