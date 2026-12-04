import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  AssistantBlock,
  AssistantBlockType,
  AssistantCritAirUnsettled,
  AssistantFinancingMention,
  AssistantNoAnswerReason,
  AssistantQuestion,
  FuelType,
  Gearbox,
  OfferType,
  UserRole,
} from '../../core/api';
import { CREDIT_WARNING } from '../listing/financing-simulator';
import { guideSegments } from '../info/guide';
import { ContactAddress } from '../info/info-page';
import { CritAirBadge } from '../../shared/listing/crit-air';
import {
  FUEL_LABELS,
  GEARBOX_LABELS,
  SELLER_ROLE_LABELS,
  labelOf,
} from '../../shared/listing/labels.fr';
import { formatPrice } from '../../shared/listing/price';
import { AssistantCard } from './assistant-card';
import { AssistantSearchLinkView } from './assistant-search-link';
import { BLOCK_HEADING, QUESTION_TEXT, REASON_TEXT, WORDS, fill, kilometres } from './assistant.fr';

/** Blocks whose heading is for screen readers only: the text itself says what it is. */
const QUIET_HEADINGS: ReadonlySet<AssistantBlockType> = new Set([
  AssistantBlockType.NO_ANSWER,
  AssistantBlockType.CLARIFY,
  AssistantBlockType.CONTACT_REMOVED,
  AssistantBlockType.NOT_UNDERSTOOD,
  AssistantBlockType.SEARCH_LINK,
]);

/** A way to go on, offered after a refusal: a site page, or a few words to start a message with. */
interface Starter {
  readonly label: string;
  readonly text: string;
}

const STARTERS: readonly Starter[] = [
  { label: WORDS.starterSearch, text: WORDS.starterSearchText },
  { label: WORDS.starterFinance, text: WORDS.starterFinanceText },
  { label: WORDS.starterCritAir, text: WORDS.starterCritAirText },
  { label: WORDS.starterHelp, text: WORDS.starterHelpText },
];

/**
 * One block of an answer (docs/assistant-plan.md, 1.6 and 4): its heading, what the server's tools
 * returned in the site's words, its source line, and the way forward when there is no answer.
 * Every text is the labels'; every figure is the server's, formatted as everywhere on the site.
 */
@Component({
  selector: 'app-assistant-block',
  imports: [
    RouterLink,
    NgTemplateOutlet,
    AssistantCard,
    AssistantSearchLinkView,
    CritAirBadge,
    ContactAddress,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './assistant-block.html',
  styleUrl: './assistant-block.scss',
})
export class AssistantBlockView {
  readonly block = input.required<AssistantBlock>();
  /** A quick reply, sent as the user's next message. */
  readonly reply = output<string>();
  /** The first words of a message, put in the composer for the user to finish. */
  readonly starter = output<string>();

  protected readonly words = WORDS;
  protected readonly types = AssistantBlockType;
  protected readonly reasons = AssistantNoAnswerReason;
  protected readonly starters = STARTERS;
  protected readonly creditWarning = CREDIT_WARNING;

  protected readonly heading = computed(() => BLOCK_HEADING[this.block().type]);
  protected readonly quietHeading = computed(() => QUIET_HEADINGS.has(this.block().type));
  protected readonly reasonText = computed(() => {
    const reason = this.block().reason;
    return reason ? REASON_TEXT[reason] : '';
  });
  protected readonly questionText = computed(() => {
    const question = this.block().question;
    return question ? QUESTION_TEXT[question] : '';
  });
  protected readonly offerQuestion = computed(
    () => this.block().question === AssistantQuestion.OFFER_TYPE,
  );

  /** The listing a block is about, as a link, when it names one. */
  protected readonly listingLink = computed(() => {
    const id = this.block().listingId;
    return id ? ['/annonces', id] : null;
  });

  protected readonly facts = computed(() => {
    const facts = this.block().facts;
    if (!facts) {
      return [];
    }
    const currency = facts.currencyCode ?? 'EUR';
    const rows: { term: string; value: string }[] = [];
    const push = (term: string, value: string | null | undefined) => {
      if (value) rows.push({ term, value });
    };
    push(
      WORDS.factYear,
      facts.year
        ? facts.month
          ? `${String(facts.month).padStart(2, '0')}/${facts.year}`
          : String(facts.year)
        : null,
    );
    push(WORDS.factMileage, facts.mileageKm !== undefined ? kilometres(facts.mileageKm) : null);
    push(WORDS.factFuel, facts.fuelType ? labelOf(FUEL_LABELS, facts.fuelType as FuelType) : null);
    push(
      WORDS.factGearbox,
      facts.gearbox ? labelOf(GEARBOX_LABELS, facts.gearbox as Gearbox) : null,
    );
    push(
      WORDS.factPower,
      facts.powerHp ? fill(WORDS.power, { power: String(facts.powerHp) }) : null,
    );
    push(
      WORDS.factPrice,
      facts.leasing?.monthlyPayment !== undefined
        ? fill(WORDS.perMonth, { amount: formatPrice(facts.leasing.monthlyPayment, currency) })
        : facts.priceAmount !== undefined
          ? formatPrice(facts.priceAmount, currency)
          : null,
    );
    push(WORDS.factCity, facts.city);
    push(
      WORDS.factSeller,
      facts.sellerRole ? labelOf(SELLER_ROLE_LABELS, facts.sellerRole as UserRole) : null,
    );
    return rows;
  });

  /**
   * Why a listing's facts carry no price indicator, in the indicator's own terms
   * (docs/price-indicator.md): a new car, a lease and a damaged car are never judged; any other
   * car had too few comparables, and La Cote, which can widen the comparison, is offered when
   * the make and model come from the catalogue it needs. Null when there is a verdict.
   */
  protected readonly noVerdict = computed(() => noVerdictOf(this.block()));

  protected readonly financing = computed(() => {
    const financing = this.block().financing;
    if (!financing) {
      return null;
    }
    const currency = financing.currencyCode ?? 'EUR';
    const money = (amount: number | undefined) =>
      amount === undefined ? null : formatPrice(amount, currency);
    const rate =
      financing.annualRatePercent === undefined
        ? null
        : financing.rateIsExample
          ? fill(WORDS.financingRateExample, { rate: decimal(financing.annualRatePercent) })
          : `${decimal(financing.annualRatePercent)} %`;
    return {
      rows: [
        { term: WORDS.financingPrice, value: money(financing.priceAmount) },
        { term: WORDS.financingDownPayment, value: money(financing.downPayment) },
        { term: WORDS.financingBorrowed, value: money(financing.borrowedAmount) },
        {
          term: WORDS.financingDuration,
          value: financing.months
            ? fill(WORDS.financingMonths, { months: String(financing.months) })
            : null,
        },
        { term: WORDS.financingRate, value: rate },
        { term: WORDS.financingCost, value: money(financing.creditCost) },
        { term: WORDS.financingTotal, value: money(financing.totalRepaid) },
      ].filter((row): row is { term: string; value: string } => row.value !== null),
      monthly: money(financing.monthlyAmount),
      warning: (financing.mentions ?? []).includes(AssistantFinancingMention.CREDIT_WARNING),
      indicative: (financing.mentions ?? []).includes(
        AssistantFinancingMention.INDICATIVE_SIMULATION,
      ),
    };
  });

  protected readonly critAir = computed(() => {
    const estimate = this.block().critAir;
    if (!estimate) {
      return null;
    }
    return {
      critAir: estimate.critAir ?? null,
      unsettled:
        estimate.unsettled === AssistantCritAirUnsettled.NEEDS_MONTH
          ? WORDS.critAirNeedsMonth
          : estimate.unsettled === AssistantCritAirUnsettled.NOT_SETTLED_BY_DATE
            ? WORDS.critAirNotSettled
            : null,
    };
  });

  protected readonly valuation = computed(() => {
    const valuation = this.block().valuation;
    if (!valuation) {
      return null;
    }
    const estimate = valuation.estimate;
    const currency = estimate?.currencyCode ?? 'EUR';
    return {
      range:
        estimate?.lowAmount !== undefined && estimate.highAmount !== undefined
          ? fill(WORDS.valuationRange, {
              low: formatPrice(estimate.lowAmount, currency),
              high: formatPrice(estimate.highAmount, currency),
            })
          : null,
      median:
        estimate?.medianAmount !== undefined
          ? fill(WORDS.valuationMedian, { amount: formatPrice(estimate.medianAmount, currency) })
          : null,
      source: fill(WORDS.sourceValuation, { count: String(valuation.comparableCount ?? 0) }),
      tooFew: estimate
        ? null
        : fill(WORDS.valuationTooFew, {
            count: String(valuation.comparableCount ?? 0),
            minimum: String(valuation.minimumComparables ?? 5),
          }),
    };
  });

  /** The comparison's findings, each naming the listing it is about. */
  protected readonly differences = computed(() => {
    const block = this.block();
    const differences = block.differences;
    if (!differences) {
      return [];
    }
    const cards = block.listings ?? [];
    const named = (id: string | undefined) => {
      const card = cards.find((candidate) => candidate.id === id);
      return card ? [card.make, card.model].filter(Boolean).join(' ') || card.title : null;
    };
    const currency = cards[0]?.currencyCode ?? 'EUR';
    const rows: { term: string; value: string }[] = [];
    const push = (term: string, value: string | null) => {
      if (value) rows.push({ term, value });
    };
    push(WORDS.comparisonCheapest, named(differences.cheapest));
    push(WORDS.comparisonLeastDriven, named(differences.leastDriven));
    push(WORDS.comparisonMostRecent, named(differences.mostRecent));
    push(WORDS.comparisonLowestLease, named(differences.lowestMonthlyLease));
    if (differences.priceSpread) {
      rows.push({
        term: '',
        value: fill(WORDS.comparisonPriceSpread, {
          amount: formatPrice(differences.priceSpread, currency),
        }),
      });
    }
    if (differences.mileageSpread) {
      rows.push({
        term: '',
        value: fill(WORDS.comparisonMileageSpread, { km: kilometres(differences.mileageSpread) }),
      });
    }
    for (const example of differences.monthlyAtExample ?? []) {
      const name = named(example.listingId);
      if (name && example.monthlyAmount !== undefined) {
        rows.push({
          term: `${WORDS.comparisonMonthly} · ${name}`,
          value: fill(WORDS.perMonth, { amount: formatPrice(example.monthlyAmount, currency) }),
        });
      }
    }
    return rows;
  });

  protected readonly help = computed(() =>
    (this.block().help ?? []).map((passage) => ({
      title: [passage.pageTitle, passage.heading].filter(Boolean).join(' › '),
      path: passage.path ?? '/aide',
      fragment: passage.sectionId,
      paragraphs: (passage.texts ?? []).map((text) => guideSegments(text)),
    })),
  );
}

/** « 5,9 », as the simulator writes a rate. */
function decimal(value: number): string {
  return value.toLocaleString('fr-FR', { maximumFractionDigits: 2 });
}

/** See {@link AssistantBlockView.noVerdict}. */
function noVerdictOf(block: AssistantBlock): { text: string; laCote: boolean } | null {
  const facts = block.facts;
  if (block.type !== AssistantBlockType.LISTING_FACTS || !facts || facts.verdict) {
    return null;
  }
  if (facts.condition === 'NEW') {
    return { text: WORDS.noVerdictNew, laCote: false };
  }
  if (facts.offer === OfferType.LEASING) {
    return { text: WORDS.noVerdictLeasing, laCote: false };
  }
  if (facts.damageTypes) {
    return { text: WORDS.noVerdictDamaged, laCote: false };
  }
  return { text: WORDS.noVerdictTooFew, laCote: !!facts.make && !!facts.model };
}
