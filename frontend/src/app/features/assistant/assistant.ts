import { Injectable, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, map, of, shareReplay } from 'rxjs';

import {
  AssistantBlock,
  AssistantCapabilities,
  AssistantNoAnswerReason,
  AssistantService,
  AssistantTurnState,
  ErrorCode,
} from '../../core/api';
import { ErrorMessageService } from '../../core/errors/error-message.service';

/** One line of the conversation as shown: the user's message, an answer, or a turn that failed. */
export type AssistantEntry =
  | { readonly kind: 'user'; readonly id: number; readonly text: string }
  | { readonly kind: 'answer'; readonly id: number; readonly blocks: readonly AssistantBlock[] }
  | { readonly kind: 'error'; readonly id: number; readonly message: string; readonly code: ErrorCode | null };

/** What the server allows when it says nothing: TurnRequest's own limits. */
export const DEFAULT_MAX_MESSAGE = 500;

/**
 * Assistant AutoX on the site (docs/assistant-plan.md, 8.2): whether this server has it, and the
 * conversation.
 *
 * <p><b>Behind the server's switch, and nothing else.</b> {@link capabilities} is asked once, the
 * first time a page that offers the assistant reads it. A server with the assistant off answers
 * 404, and so does one that cannot be reached: either way {@link enabled} stays false and nothing
 * renders. There is no flag of the client's own.
 *
 * <p><b>The conversation is kept in memory only</b>, in this service: no localStorage, no
 * sessionStorage, nothing on the server (D4). It survives moving between pages, and goes with the
 * tab or a reload. The state the server returns is sent back as it is, as the API asks.
 */
@Injectable({ providedIn: 'root' })
export class Assistant {
  private readonly api = inject(AssistantService);
  private readonly errors = inject(ErrorMessageService);

  /** The server's answer, or null when it has no assistant or cannot be asked. */
  readonly capabilities = toSignal(
    this.api.assistantCapabilities().pipe(
      map((capabilities): AssistantCapabilities | null => capabilities),
      catchError(() => of(null)),
      shareReplay({ bufferSize: 1, refCount: false }),
    ),
    { initialValue: null },
  );

  /** The quota spent during the visit, which the capabilities asked at load could not know. */
  private readonly spentSinceLoad = signal(false);

  /** Whether to offer the assistant at all. */
  readonly enabled = computed(() => this.capabilities() !== null);
  /** Offered but not answering today: the day's quota is spent. */
  readonly busy = computed(() => this.spentSinceLoad() || this.capabilities()?.available === false);
  readonly maxLength = computed(() => this.capabilities()?.maxMessageLength ?? DEFAULT_MAX_MESSAGE);

  readonly opened = signal(false);
  readonly entries = signal<readonly AssistantEntry[]>([]);
  readonly pending = signal(false);
  /** The server said the conversation is over: only a new one can follow. */
  readonly over = computed(() =>
    this.entries().some(
      (entry) =>
        entry.kind === 'answer' &&
        entry.blocks.some((block) => block.reason === AssistantNoAnswerReason.CONVERSATION_OVER),
    ),
  );

  private state: AssistantTurnState | undefined;
  private nextId = 1;

  open(): void {
    this.opened.set(true);
  }

  close(): void {
    this.opened.set(false);
  }

  /** Forgets everything: the next message starts a conversation. */
  reset(): void {
    this.state = undefined;
    this.entries.set([]);
    this.pending.set(false);
  }

  /**
   * Sends one message; the answer, or why there is none, is added to {@link entries}.
   *
   * @param listingId the listing whose page is open, if any: the server's {@code context}
   */
  send(text: string, listingId: string | null): void {
    const message = text.trim().replace(/\s+/g, ' ').slice(0, this.maxLength());
    if (!message || this.pending() || this.over() || this.busy()) {
      return;
    }
    this.add({ kind: 'user', id: this.nextId++, text: message });
    this.pending.set(true);
    this.api
      .assistantTurn({
        assistantTurnRequest: {
          message,
          ...(this.state ? { state: this.state } : {}),
          ...(listingId ? { context: { listingId } } : {}),
        },
      })
      .subscribe({
        next: (response) => {
          this.state = response.state;
          this.pending.set(false);
          this.add({ kind: 'answer', id: this.nextId++, blocks: response.blocks });
        },
        error: (error: unknown) => {
          const failed = this.errors.translate(error);
          if (failed.code === ErrorCode.ASSISTANT_QUOTA) {
            this.spentSinceLoad.set(true);
          }
          this.pending.set(false);
          this.add({ kind: 'error', id: this.nextId++, message: failed.message, code: failed.code });
        },
      });
  }

  private add(entry: AssistantEntry): void {
    this.entries.update((entries) => [...entries, entry]);
  }
}
