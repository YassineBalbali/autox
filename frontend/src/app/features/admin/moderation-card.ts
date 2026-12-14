import { ChangeDetectionStrategy, Component, computed, input, output, viewChild } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ListingStatus, ModeratedListing, PublicListingDetail } from '../../core/api';
import { formatDateFr, formatDateTimeFr } from '../../shared/format/date';
import { FUEL_LABELS, GEARBOX_LABELS, SELLER_ROLE_LABELS, labelOf } from '../../shared/listing/labels.fr';
import { MODERATION_ACTION_LABELS, MODERATION_REASON_LABELS, MODERATION_STATUS_LABELS } from '../../shared/listing/moderation.fr';
import { DamageNotice } from '../../shared/listing/damage-notice';
import { LeasingOffer } from '../../shared/listing/leasing-offer';
import { PhotoGallery } from '../../shared/listing/photo-gallery';
import { Price } from '../../shared/listing/price';
import { SpecLine } from '../../shared/listing/spec-line';
import { Alert } from '../../shared/ui/alert';
import { galleryImages, specificationRows } from '../listing/listing-view';
import { STATUS_LABELS } from '../seller/listing-status';
import { ModerationDecision, ModerationDecisionControls } from './moderation-decision';
import { RiskReasons } from './risk-reasons';

/** A piece of the description: as written, or the words detection found in it. */
export interface DescriptionPart {
  readonly text: string;
  readonly found: boolean;
}

/**
 * The description cut where detection's phrases are, so they can be marked. Case and accents as the
 * seller wrote them; a phrase found twice is marked twice.
 */
export function highlightPhrases(text: string, phrases: readonly string[]): DescriptionPart[] {
  const wanted = phrases.map((phrase) => phrase.trim().toLocaleLowerCase('fr')).filter((phrase) => phrase.length > 0);
  if (wanted.length === 0) {
    return [{ text, found: false }];
  }
  const lower = text.toLocaleLowerCase('fr');
  const parts: DescriptionPart[] = [];
  let at = 0;
  while (at < text.length) {
    let next = -1;
    let length = 0;
    for (const phrase of wanted) {
      const index = lower.indexOf(phrase, at);
      if (index >= 0 && (next < 0 || index < next || (index === next && phrase.length > length))) {
        next = index;
        length = phrase.length;
      }
    }
    if (next < 0) {
      break;
    }
    if (next > at) {
      parts.push({ text: text.slice(at, next), found: false });
    }
    parts.push({ text: text.slice(next, next + length), found: true });
    at = next + length;
  }
  if (at < text.length) {
    parts.push({ text: text.slice(at), found: false });
  }
  return parts;
}

/** One line of the trail, ready to print. */
interface TrailLine {
  readonly id: string;
  readonly when: string;
  readonly what: string;
  readonly who: string;
  readonly reason: string | null;
  readonly note: string | null;
}

/**
 * One listing, as a moderator judges it.
 *
 * <p>Everything needed to decide is on the card: every photo, the whole description, the
 * figures a buyer would check, who is selling, and what has already been decided about it
 * and by whom. A moderator who has to open another page to read the description will stop
 * reading descriptions.
 *
 * <p>The decision itself is {@link ModerationDecisionControls}, the same on a row of the list.
 */
@Component({
  selector: 'app-moderation-card',
  imports: [RouterLink, DamageNotice, LeasingOffer, PhotoGallery, Price, SpecLine, Alert, ModerationDecisionControls, RiskReasons],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './moderation-card.html',
  styleUrl: './moderation-card.scss',
})
export class ModerationCard {
  readonly item = input.required<ModeratedListing>();
  /** True while a decision on this listing is on its way to the API. */
  readonly busy = input(false);
  /** Why the last decision on this listing was refused, in French. */
  readonly failure = input<string | null>(null);
  readonly minorUnit = input(2);

  readonly decided = output<ModerationDecision>();

  private readonly decision = viewChild(ModerationDecisionControls);

  /** The refusal form, for the queue's keyboard. */
  openRefusal(): void {
    this.decision()?.openRefusal();
  }

  protected readonly listing = computed(() => this.item().listing ?? {});

  /** The description, with the phrases detection found in it marked. */
  protected readonly descriptionParts = computed(() =>
    highlightPhrases(
      this.listing().description ?? '',
      (this.item().risk?.reasons ?? []).map((reason) => reason.phrase ?? '').filter(Boolean),
    ),
  );
  protected readonly seller = computed(() => this.item().seller ?? {});

  protected readonly online = computed(() => this.listing().status === ListingStatus.ACTIVE);
  protected readonly statusLabel = computed(() => labelOf(STATUS_LABELS, this.listing().status));
  protected readonly verdictLabel = computed(() => labelOf(MODERATION_STATUS_LABELS, this.listing().moderationStatus));

  // The moderator's view carries the same fields the public page displays, and more.
  private readonly asDetail = computed(() => this.listing() as unknown as PublicListingDetail);
  protected readonly images = computed(() => galleryImages(this.asDetail()));
  protected readonly specs = computed(() => specificationRows(this.asDetail()));
  protected readonly fuel = computed(() => labelOf(FUEL_LABELS, this.listing().vehicle?.fuelType));
  protected readonly gearbox = computed(() => labelOf(GEARBOX_LABELS, this.listing().vehicle?.gearbox));
  protected readonly place = computed(() =>
    [this.listing().location?.postalCode, this.listing().location?.city].filter(Boolean).join(' '),
  );
  protected readonly publishedOn = computed(() => formatDateFr(this.listing().publishedAt));
  protected readonly sellerKind = computed(() => labelOf(SELLER_ROLE_LABELS, this.seller().role));
  protected readonly memberSince = computed(() => formatDateFr(this.seller().memberSince));

  protected readonly trail = computed<TrailLine[]>(() =>
    (this.item().trail ?? []).map((entry, index) => ({
      id: entry.id ?? String(index),
      when: formatDateTimeFr(entry.at) ?? '',
      what: labelOf(MODERATION_ACTION_LABELS, entry.action),
      who: entry.moderatorName ?? 'un modérateur',
      reason: entry.reasonCode ? labelOf(MODERATION_REASON_LABELS, entry.reasonCode) : null,
      note: entry.note ?? null,
    })),
  );
}
