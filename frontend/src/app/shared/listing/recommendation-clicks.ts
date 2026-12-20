import { Injectable, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, map, of, shareReplay } from 'rxjs';

import { RecommendationSurface, RecommendationsService } from '../../core/api';

/**
 * Whether the server has « Pour vous » on, asked once, and the daily click count (D13): one
 * click on a « Pour vous » or « Annonces similaires » card adds one to that day's count for that
 * kind of card. Nothing else is sent, and nothing at all while the server has it off.
 */
@Injectable({ providedIn: 'root' })
export class RecommendationClicks {
  private readonly api = inject(RecommendationsService);

  private readonly capabilities$ = this.api.recommendationCapabilities().pipe(
    map((capabilities) => capabilities.available === true),
    catchError(() => of(false)),
    shareReplay({ bufferSize: 1, refCount: false }),
  );

  /** False until the server says otherwise. */
  readonly available = toSignal(this.capabilities$, { initialValue: false });

  count(surface: RecommendationSurface): void {
    if (!this.available()) {
      return;
    }
    this.api.countRecommendationClick({ recommendationClick: { surface } }).subscribe({ error: () => undefined });
  }
}
