import { Injectable, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, map, of, shareReplay } from 'rxjs';

import {
  AssistantBlock,
  AssistantCapabilities,
  AssistantNoAnswerReason,
  AssistantService,
  AssistantTurnState,
  AssistantUnavailableReason,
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
/** A busy minute this short is waited out by the panel itself, then the message sent again. */
export const AUTO_RETRY_MAX_SECONDS = 30;
/** Times the same message is sent again after a busy minute, before the wait is left to the user. */
export const MAX_AUTO_RETRIES = 2;

/** A busy minute being waited out: the seconds left, and the wait announced. */
export interface AssistantRetry {
  readonly seconds: number;
  readonly total: number;
}

/**
 * Assistant AutoX on the site (docs/assistant-plan.md, 8.2): whether this server has it, and the
 * conversation.
 *
 * <p><b>Behind the server's switch, and nothing else.</b> {@link capabilities} is asked once, the
 * first time a page that offers the assistant reads it. A server with the assistant off says
 * {@code DISABLED}; one that cannot be reached answers nothing: either way {@link enabled} stays
 * false and nothing renders. There is no flag of the client's own.
 *
 * <p><b>A busy minute is waited out</b> when it is short ({@link AUTO_RETRY_MAX_SECONDS}): the
 * panel counts down and sends the same message again, without the user typing it twice; the user
 * can cancel, and gets the message back to edit.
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

  /** Whether to offer the assistant at all: the server has one, on. */
  readonly enabled = computed(() => {
    const capabilities = this.capabilities();
    return capabilities !== null && capabilities.reason !== AssistantUnavailableReason.DISABLED;
  });
  /** Offered but not answering today: the day's quota is spent. */
  readonly busy = computed(() => this.spentSinceLoad() || this.capabilities()?.available === false);
  readonly maxLength = computed(() => this.capabilities()?.maxMessageLength ?? DEFAULT_MAX_MESSAGE);

  readonly opened = signal(false);
  readonly entries = signal<readonly AssistantEntry[]>([]);
  readonly pending = signal(false);
  /** A busy minute being waited out before the message goes again; null otherwise. */
  readonly retrying = signal<AssistantRetry | null>(null);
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
  private retryTimer: ReturnType<typeof setInterval> | null = null;
  private retryText: string | null = null;

  open(): void {
    this.opened.set(true);
  }

  close(): void {
    this.opened.set(false);
  }

  /** Forgets everything: the next message starts a conversation. */
  reset(): void {
    this.stopRetry();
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
    if (!message || this.pending() || this.retrying() || this.over() || this.busy()) {
      return;
    }
    this.add({ kind: 'user', id: this.nextId++, text: message });
    this.request(message, listingId, 0);
  }

  /**
   * Stops waiting out a busy minute. The message waiting is taken out of the conversation and
   * returned, for the composer: nothing was answered, and nothing is lost.
   */
  cancelRetry(): string | null {
    const text = this.retryText;
    this.stopRetry();
    if (text !== null) {
      this.entries.update((entries) => {
        const last = entries.at(-1);
        return last?.kind === 'user' && last.text === text ? entries.slice(0, -1) : entries;
      });
    }
    return text;
  }

  private request(message: string, listingId: string | null, retries: number): void {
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
          this.pending.set(false);
          const wait = failed.retryAfterSeconds;
          if (
            failed.code === ErrorCode.ASSISTANT_BUSY &&
            wait !== null &&
            wait <= AUTO_RETRY_MAX_SECONDS &&
            retries < MAX_AUTO_RETRIES
          ) {
            this.waitThenRetry(message, listingId, Math.max(1, Math.ceil(wait)), retries + 1);
            return;
          }
          if (failed.code === ErrorCode.ASSISTANT_QUOTA) {
            this.spentSinceLoad.set(true);
          }
          this.add({ kind: 'error', id: this.nextId++, message: failed.message, code: failed.code });
        },
      });
  }

  /** Counts a busy minute down, a second at a time, then sends the same message again. */
  private waitThenRetry(message: string, listingId: string | null, seconds: number, retries: number): void {
    this.retryText = message;
    this.retrying.set({ seconds, total: seconds });
    this.retryTimer = setInterval(() => {
      const left = (this.retrying()?.seconds ?? 1) - 1;
      if (left > 0) {
        this.retrying.set({ seconds: left, total: seconds });
        return;
      }
      this.stopRetry();
      this.request(message, listingId, retries);
    }, 1000);
  }

  private stopRetry(): void {
    if (this.retryTimer !== null) {
      clearInterval(this.retryTimer);
      this.retryTimer = null;
    }
    this.retryText = null;
    this.retrying.set(null);
  }

  private add(entry: AssistantEntry): void {
    this.entries.update((entries) => [...entries, entry]);
  }
}
