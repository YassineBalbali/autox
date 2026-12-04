import 'package:autox_api/autox_api.dart'
    show
        AssistantBlock,
        AssistantBlockType,
        AssistantCritAirUnsettled,
        AssistantFinancingMention,
        AssistantHelpPassage,
        AssistantListingCard,
        AssistantMonthlyExample,
        AssistantNoAnswerReason,
        AssistantQuestion,
        AssistantSearchLink,
        CritAir,
        ListingSearchCriteria,
        Make,
        Model,
        OfferType,
        PriceLevel,
        SearchSort;
import 'package:flutter/gestures.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/api/api_providers.dart';
import '../../core/format/listing_text.dart' show labelOf;
import '../../core/format/numbers.dart';
import '../../core/labels/labels.g.dart';
import '../../core/links.dart';
import '../../core/reference/reference_providers.dart';
import '../../core/theme/tokens.dart';
import '../../core/widgets/surfaces.dart';
import '../listing/listing_locations.dart';
import '../listing/listing_text.dart' show creditWarning;
import '../listing/widgets/listing_parts.dart' show CritAirBadge;
import '../messages/messages_screen.dart' show ListingThumb;
import '../search/search_locations.dart';
import '../search/search_query.dart';
import 'assistant_text.dart';

/// Blocks whose heading is not shown: the text says what it is. TalkBack still reads the heading
/// before the text.
const _quietHeadings = {
  AssistantBlockType.NO_ANSWER,
  AssistantBlockType.CLARIFY,
  AssistantBlockType.CONTACT_REMOVED,
  AssistantBlockType.NOT_UNDERSTOOD,
  AssistantBlockType.SEARCH_LINK,
};

/// A way to go on after « hors sujet »: the first words of a message, to finish.
const _starters = [
  ('starterSearch', 'starterSearchText'),
  ('starterFinance', 'starterFinanceText'),
  ('starterCritAir', 'starterCritAirText'),
  ('starterHelp', 'starterHelpText'),
];

/// Opens one of the site's pages in the browser: a help page, La Cote, the privacy page.
void openSitePath(WidgetRef ref, String path) {
  ref.read(linkOpenerProvider)(ref.read(appConfigProvider).site(path));
}

/// One block of an answer (docs/assistant-plan.md, 1.6 and 4), as the web's `assistant-block`:
/// its heading, what the server's tools returned in the site's words, its source line, and the way
/// forward when there is no answer. Every text is the labels'; every figure the server's.
class AssistantBlockView extends ConsumerWidget {
  const AssistantBlockView({super.key, required this.block, required this.onReply, required this.onStarter});

  final AssistantBlock block;

  /// A quick reply, sent as the user's next message.
  final ValueChanged<String> onReply;

  /// The first words of a message, put in the composer for the user to finish.
  final ValueChanged<String> onStarter;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final type = block.type;
    final heading = blockHeading(type);
    final content = _content(context, ref, heading);
    if (_quietHeadings.contains(type) || type == AssistantBlockType.unknownDefaultOpenApi) {
      return Column(crossAxisAlignment: CrossAxisAlignment.start, children: content);
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Semantics(
          container: true,
          header: true,
          child: Text(heading, style: Theme.of(context).textTheme.titleSmall?.copyWith(fontWeight: AppType.bold)),
        ),
        const SizedBox(height: AppSpace.s2),
        ...content,
      ],
    );
  }

  List<Widget> _content(BuildContext context, WidgetRef ref, String heading) {
    final listingId = block.listingId;
    Widget seeListing() =>
        _Link(label: assistantWord('seeListing'), onTap: () => context.push(listingLocation(listingId!)));
    switch (block.type) {
      case AssistantBlockType.LISTINGS:
        return _cards(block.listings);
      case AssistantBlockType.LISTING_FACTS:
        return [
          ..._cards(block.listings),
          if (_facts(block).isNotEmpty) ...[const SizedBox(height: AppSpace.s2), _Rows(rows: _facts(block))],
          ..._noVerdict(ref),
          const SizedBox(height: AppSpace.s2),
          _Source(assistantWord('sourceListing')),
        ];
      case AssistantBlockType.COMPARISON:
        final differences = _differences(block);
        return [
          ..._cards(block.listings),
          if (differences.isNotEmpty) ...[const SizedBox(height: AppSpace.s2), _Rows(rows: differences)],
          const SizedBox(height: AppSpace.s2),
          _Source(assistantWord('sourceComparison')),
        ];
      case AssistantBlockType.SEARCH_LINK:
        final search = block.search;
        return search == null ? const [] : [_SearchLink(search: search)];
      case AssistantBlockType.FINANCING:
        return _financing(context, seeListing);
      case AssistantBlockType.CRIT_AIR:
        final estimate = block.critAir;
        if (estimate == null) {
          return const [];
        }
        final critAir = estimate.critAir;
        final unsettled = switch (estimate.unsettled) {
          AssistantCritAirUnsettled.NEEDS_MONTH => assistantWord('critAirNeedsMonth'),
          AssistantCritAirUnsettled.NOT_SETTLED_BY_DATE => assistantWord('critAirNotSettled'),
          _ => null,
        };
        return [
          // The app's own vignette, with its source line and the low-emission zones' caveat.
          if (critAir != null && critAir != CritAir.unknownDefaultOpenApi)
            CritAirBadge(critAir: critAir)
          else ...[
            if (unsettled != null) _Text(unsettled),
            const SizedBox(height: AppSpace.s1),
            _Source(assistantWord('sourceCritAir')),
          ],
          if (listingId != null) seeListing(),
        ];
      case AssistantBlockType.VALUATION:
        return _valuation(context, ref);
      case AssistantBlockType.HELP_PASSAGE:
        return [
          for (final (index, passage) in (block.help ?? const <AssistantHelpPassage>[]).indexed) ...[
            if (index > 0) const SizedBox(height: AppSpace.s3),
            _Passage(passage: passage),
          ],
        ];
      case AssistantBlockType.NOT_UNDERSTOOD:
        final quotes = (block.notUnderstood ?? const <String>[]).map((quote) => '« $quote »').join(', ');
        return [_QuietText(heading, '${assistantWord('notUnderstood')} $quotes', soft: true)];
      case AssistantBlockType.CONTACT_REMOVED:
        return [_QuietText(heading, assistantWord('contactRemoved'), soft: true)];
      case AssistantBlockType.CLARIFY:
        return [
          _QuietText(heading, questionText(block.question)),
          if (block.question == AssistantQuestion.OFFER_TYPE)
            _Choices(
              children: [
                _Choice(label: assistantWord('replyBuy'), onTap: () => onReply(assistantWord('replyBuy'))),
                _Choice(label: assistantWord('replyLease'), onTap: () => onReply(assistantWord('replyLease'))),
              ],
            ),
        ];
      case AssistantBlockType.NO_ANSWER:
        return [
          _QuietText(heading, reasonText(block.reason)),
          ...switch (block.reason) {
            AssistantNoAnswerReason.OUT_OF_SCOPE => [
              const SizedBox(height: AppSpace.s2),
              _Text(assistantWord('canDo'), soft: true),
              _Choices(
                children: [
                  for (final (label, text) in _starters)
                    _Choice(label: assistantWord(label), onTap: () => onStarter(assistantWord(text))),
                ],
              ),
            ],
            AssistantNoAnswerReason.NOT_IN_HELP => [
              _Link(label: assistantWord('helpCentre'), external: true, onTap: () => openSitePath(ref, '/aide')),
            ],
            AssistantNoAnswerReason.SELLER_CONTACT when listingId != null => [
              _Link(
                label: assistantWord('contactSeller'),
                onTap: () => context.push('${listingLocation(listingId)}?ecrire=1'),
              ),
            ],
            AssistantNoAnswerReason.ONLY_IN_DESCRIPTION when listingId != null => [seeListing()],
            AssistantNoAnswerReason.NOT_COMPUTABLE => [
              _Link(label: assistantWord('valuationMore'), external: true, onTap: () => openSitePath(ref, '/la-cote')),
            ],
            _ => const <Widget>[],
          },
        ];
      case AssistantBlockType.unknownDefaultOpenApi:
        return const [];
    }
  }

  static List<Widget> _cards(List<AssistantListingCard>? cards) => [
    for (final (index, card) in (cards ?? const <AssistantListingCard>[]).indexed) ...[
      if (index > 0) const SizedBox(height: AppSpace.s2),
      AssistantCard(listing: card),
    ],
  ];

  static List<(String, String)> _facts(AssistantBlock block) {
    final facts = block.facts;
    if (facts == null) {
      return const [];
    }
    final currency = facts.currencyCode ?? 'EUR';
    final year = facts.year;
    final monthly = facts.leasing?.monthlyPayment;
    return [
      if (year != null)
        (assistantWord('factYear'), facts.month == null ? '$year' : '${'${facts.month}'.padLeft(2, '0')}/$year'),
      if (facts.mileageKm != null) (assistantWord('factMileage'), kilometres(facts.mileageKm!)),
      if (labelOf(fuelTypeLabels, facts.fuelType).isNotEmpty)
        (assistantWord('factFuel'), labelOf(fuelTypeLabels, facts.fuelType)),
      if (labelOf(gearboxLabels, facts.gearbox).isNotEmpty)
        (assistantWord('factGearbox'), labelOf(gearboxLabels, facts.gearbox)),
      if (facts.powerHp != null) (assistantWord('factPower'), assistantFill('power', {'power': '${facts.powerHp}'})),
      if (monthly != null)
        (assistantWord('factPrice'), perMonth(formatPrice(monthly, currency: currency)))
      else if (facts.priceAmount != null)
        (assistantWord('factPrice'), formatPrice(facts.priceAmount!, currency: currency)),
      if ((facts.city ?? '').isNotEmpty) (assistantWord('factCity'), facts.city!),
      if (labelOf(userRoleLabels, facts.sellerRole).isNotEmpty)
        (assistantWord('factSeller'), labelOf(userRoleLabels, facts.sellerRole)),
    ];
  }

  /// Why a listing's facts carry no price indicator, in the indicator's own terms
  /// (docs/price-indicator.md): a new car, a lease and a damaged car are never judged; any other
  /// car had too few comparables, and La Cote, which can widen the comparison, is offered when the
  /// make and model come from the catalogue it needs. Nothing when there is a verdict.
  List<Widget> _noVerdict(WidgetRef ref) {
    final facts = block.facts;
    if (facts == null || (facts.verdict != null && facts.verdict != PriceLevel.unknownDefaultOpenApi)) {
      return const [];
    }
    Widget note(String key) =>
        KeyedSubtree(key: const Key('assistant-no-verdict'), child: _Text(assistantWord(key), soft: true));
    final List<Widget> said;
    if (facts.condition == 'NEW') {
      said = [note('noVerdictNew')];
    } else if (facts.offer == OfferType.LEASING) {
      said = [note('noVerdictLeasing')];
    } else if (facts.damageTypes != null) {
      said = [note('noVerdictDamaged')];
    } else {
      said = [
        note('noVerdictTooFew'),
        if (facts.make != null && facts.model != null)
          _Link(label: assistantWord('noVerdictLaCote'), external: true, onTap: () => openSitePath(ref, '/la-cote')),
      ];
    }
    return [const SizedBox(height: AppSpace.s2), ...said];
  }

  /// The comparison's findings, each naming the listing it is about.
  static List<(String, String)> _differences(AssistantBlock block) {
    final differences = block.differences;
    if (differences == null) {
      return const [];
    }
    final cards = block.listings ?? const <AssistantListingCard>[];
    String? named(String? id) {
      for (final card in cards) {
        if (card.id == id) {
          final vehicle = [card.make, card.model].whereType<String>().where((part) => part.isNotEmpty).join(' ');
          return vehicle.isEmpty ? card.title : vehicle;
        }
      }
      return null;
    }

    final currency = cards.isEmpty ? 'EUR' : cards.first.currencyCode;
    final rows = <(String, String)>[];
    void push(String key, String? id) {
      final name = named(id);
      if (name != null) {
        rows.add((assistantWord(key), name));
      }
    }

    push('comparisonCheapest', differences.cheapest);
    push('comparisonLeastDriven', differences.leastDriven);
    push('comparisonMostRecent', differences.mostRecent);
    push('comparisonLowestLease', differences.lowestMonthlyLease);
    if ((differences.priceSpread ?? 0) > 0) {
      rows.add((
        '',
        assistantFill('comparisonPriceSpread', {'amount': formatPrice(differences.priceSpread!, currency: currency)}),
      ));
    }
    if ((differences.mileageSpread ?? 0) > 0) {
      rows.add(('', assistantFill('comparisonMileageSpread', {'km': kilometres(differences.mileageSpread!)})));
    }
    for (final example in differences.monthlyAtExample ?? const <AssistantMonthlyExample>[]) {
      final name = named(example.listingId);
      if (name != null && example.monthlyAmount != null) {
        rows.add((
          '${assistantWord('comparisonMonthly')} · $name',
          perMonth(formatPrice(example.monthlyAmount!, currency: currency)),
        ));
      }
    }
    return rows;
  }

  List<Widget> _financing(BuildContext context, Widget Function() seeListing) {
    final financing = block.financing;
    if (financing == null) {
      return const [];
    }
    final currency = financing.currencyCode ?? 'EUR';
    String? money(int? amount) => amount == null ? null : formatPrice(amount, currency: currency);
    final rate = financing.annualRatePercent;
    final rateText = rate == null
        ? null
        : (financing.rateIsExample ?? false)
        ? assistantFill('financingRateExample', {'rate': decimalFr(rate)})
        : '${decimalFr(rate)} %';
    final rows = <(String, String)>[
      for (final (key, value) in [
        ('financingPrice', money(financing.priceAmount)),
        ('financingDownPayment', money(financing.downPayment)),
        ('financingBorrowed', money(financing.borrowedAmount)),
        (
          'financingDuration',
          financing.months == null ? null : assistantFill('financingMonths', {'months': '${financing.months}'}),
        ),
        ('financingRate', rateText),
        ('financingCost', money(financing.creditCost)),
        ('financingTotal', money(financing.totalRepaid)),
      ])
        if (value != null) (assistantWord(key), value),
    ];
    final mentions = financing.mentions ?? const <AssistantFinancingMention>[];
    final monthly = money(financing.monthlyAmount);
    final theme = Theme.of(context);
    return [
      if (monthly != null)
        Semantics(
          container: true,
          label: '${assistantWord('financingMonthly')} : $monthly',
          excludeSemantics: true,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(assistantWord('financingMonthly'), style: theme.textTheme.labelMedium),
              Text(monthly, style: AppText.priceLarge.copyWith(color: AppColors.accentStrong)),
            ],
          ),
        ),
      const SizedBox(height: AppSpace.s2),
      _Rows(rows: rows),
      if (mentions.contains(AssistantFinancingMention.CREDIT_WARNING)) ...[
        const SizedBox(height: AppSpace.s2),
        Text(
          creditWarning,
          style: theme.textTheme.bodySmall?.copyWith(fontWeight: AppType.bold, color: AppColors.ink),
        ),
      ],
      if (mentions.contains(AssistantFinancingMention.INDICATIVE_SIMULATION)) ...[
        const SizedBox(height: AppSpace.s1),
        _Source(assistantWord('indicativeSimulation')),
      ],
      if (block.listingId != null) seeListing(),
    ];
  }

  List<Widget> _valuation(BuildContext context, WidgetRef ref) {
    final valuation = block.valuation;
    if (valuation == null) {
      return const [];
    }
    final estimate = valuation.estimate;
    final currency = estimate?.currencyCode ?? 'EUR';
    final count = '${valuation.comparableCount ?? 0}';
    final low = estimate?.lowAmount;
    final high = estimate?.highAmount;
    final median = estimate?.medianAmount;
    final more = _Link(
      label: assistantWord('valuationMore'),
      external: true,
      onTap: () => openSitePath(ref, '/la-cote'),
    );
    if (estimate == null || low == null || high == null) {
      return [
        _Text(assistantFill('valuationTooFew', {'count': count, 'minimum': '${valuation.minimumComparables ?? 5}'})),
        more,
      ];
    }
    return [
      Text(
        assistantFill('valuationRange', {
          'low': formatPrice(low, currency: currency),
          'high': formatPrice(high, currency: currency),
        }),
        style: AppText.price.copyWith(color: AppColors.accentStrong),
      ),
      if (median != null) ...[
        const SizedBox(height: AppSpace.s1),
        _Text(assistantFill('valuationMedian', {'amount': formatPrice(median, currency: currency)})),
      ],
      const SizedBox(height: AppSpace.s1),
      _Source(assistantFill('sourceValuation', {'count': count})),
      more,
    ];
  }
}

/// One listing in an answer: a compact row with the results' facts (photo, make and model, year,
/// mileage, fuel, gearbox, price or monthly rent and its verdict, Crit'Air, place). The whole row
/// opens the listing's page, and TalkBack reads it as one button.
class AssistantCard extends StatelessWidget {
  const AssistantCard({super.key, required this.listing});

  final AssistantListingCard listing;

  String get _name {
    final vehicle = [listing.make, listing.model].whereType<String>().where((part) => part.isNotEmpty).join(' ');
    return vehicle.isEmpty ? listing.title : vehicle;
  }

  String get _facts => [
    if (listing.year != null) '${listing.year}',
    if (listing.mileageKm != null) kilometres(listing.mileageKm!),
    labelOf(fuelTypeLabels, listing.fuelType),
    labelOf(gearboxLabels, listing.gearbox),
  ].where((part) => part.isNotEmpty).join(' · ');

  String? get _price {
    if (listing.offer == OfferType.LEASING && listing.leasingMonthly != null) {
      final kind = listing.leasingType == null ? '' : '${leasingTypeLabel(listing.leasingType!)} · ';
      return '$kind${perMonth(formatPrice(listing.leasingMonthly!, currency: listing.currencyCode))}';
    }
    final price = listing.priceAmount;
    return price == null ? null : formatPrice(price, currency: listing.currencyCode);
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final verdict = listing.verdict;
    final critAir = listing.critAir;
    final price = _price;
    return MergeSemantics(
      child: Semantics(
        button: true,
        child: AppCard(
          onTap: () => context.push(listingLocation(listing.id)),
          padding: const EdgeInsets.all(AppSpace.s2),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              ListingThumb(url: listing.photoUrl),
              const SizedBox(width: AppSpace.s3),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(_name, style: theme.textTheme.titleSmall?.copyWith(fontWeight: AppType.bold)),
                    if (_facts.isNotEmpty) Text(_facts, style: theme.textTheme.bodySmall),
                    const SizedBox(height: AppSpace.s1),
                    Wrap(
                      spacing: AppSpace.s2,
                      runSpacing: AppSpace.s1,
                      crossAxisAlignment: WrapCrossAlignment.center,
                      children: [
                        if (price != null)
                          Text(price, style: theme.textTheme.titleSmall?.copyWith(fontWeight: AppType.heavy)),
                        if (verdict != null && verdict != PriceLevel.unknownDefaultOpenApi)
                          Text(
                            priceLevelLabel(verdict),
                            style: theme.textTheme.labelMedium?.copyWith(
                              fontWeight: AppType.bold,
                              color: switch (verdict) {
                                PriceLevel.GOOD_DEAL => AppColors.success,
                                PriceLevel.ABOVE_MARKET => AppColors.warn,
                                _ => AppColors.accentStrong,
                              },
                            ),
                          ),
                        if (critAir != null && critAir != CritAir.unknownDefaultOpenApi)
                          SpecChip(critAirLabel(critAir)),
                      ],
                    ),
                    if ((listing.city ?? '').isNotEmpty || (listing.damaged ?? false))
                      Text(
                        [
                          if ((listing.city ?? '').isNotEmpty) listing.city!,
                          if (listing.damaged ?? false) assistantWord('factDamaged'),
                        ].join(' · '),
                        style: theme.textTheme.bodySmall,
                      ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// « Voir les N résultats »: the search the answer ran, opened on the results screen with the
/// criteria the server validated, as the smart search hands them over.
class _SearchLink extends ConsumerWidget {
  const _SearchLink({required this.search});

  final AssistantSearchLink search;

  String get _label {
    final count = search.count ?? 0;
    if (search.capped ?? false) {
      return assistantFill('seeResultsCapped', {'count': formatInteger(count)});
    }
    return count == 1 ? assistantWord('seeResult') : assistantFill('seeResults', {'count': formatInteger(count)});
  }

  Future<void> _open(BuildContext context, WidgetRef ref) async {
    final criteria = search.criteria ?? ListingSearchCriteria();
    final makes = await ref.read(makesProvider.future).catchError((Object _) => const <Make>[]);
    final makeId = criteria.makeId;
    final models = makeId == null
        ? const <Model>[]
        : await ref.read(modelsProvider(makeId).future).catchError((Object _) => const <Model>[]);
    var query = queryFromCriteria(criteria, makes: makes, models: models);
    final sort = search.sort;
    if (sort != null && sort != SearchSort.unknownDefaultOpenApi) {
      query = query.copyWith(sort: sort);
    }
    if (context.mounted) {
      await context.push(resultsLocation(query));
    }
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) => _Link(label: _label, onTap: () => _open(context, ref));
}

/// A help passage: where it comes from, as a link to the site's page, then its paragraphs.
class _Passage extends ConsumerWidget {
  const _Passage({required this.passage});

  final AssistantHelpPassage passage;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final title = [passage.pageTitle, passage.heading].whereType<String>().where((part) => part.isNotEmpty).join(' › ');
    final fragment = passage.sectionId;
    final path = '${passage.path ?? '/aide'}${fragment == null ? '' : '#$fragment'}';
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        _Source(assistantWord('sourceHelp')),
        _Link(label: title, external: true, onTap: () => openSitePath(ref, path)),
        for (final text in passage.texts ?? const <String>[])
          Padding(
            padding: const EdgeInsets.only(bottom: AppSpace.s2),
            child: _GuideText(text: text, onOpen: (path) => openSitePath(ref, path)),
          ),
      ],
    );
  }
}

/// A help paragraph with its bold words and links; each link its own node for TalkBack.
class _GuideText extends StatefulWidget {
  const _GuideText({required this.text, required this.onOpen});

  final String text;
  final ValueChanged<String> onOpen;

  @override
  State<_GuideText> createState() => _GuideTextState();
}

class _GuideTextState extends State<_GuideText> {
  final _recognizers = <TapGestureRecognizer>[];

  void _clear() {
    for (final recognizer in _recognizers) {
      recognizer.dispose();
    }
    _recognizers.clear();
  }

  @override
  void dispose() {
    _clear();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    _clear();
    final theme = Theme.of(context);
    final style = theme.textTheme.bodyMedium;
    return Text.rich(
      TextSpan(
        style: style,
        children: [
          for (final segment in guideSegments(widget.text))
            TextSpan(
              text: segment.text,
              style: TextStyle(
                fontWeight: segment.strong ? AppType.bold : null,
                color: segment.path != null ? theme.colorScheme.primary : (segment.contact ? AppColors.warn : null),
                decoration: segment.path != null ? TextDecoration.underline : null,
                decorationColor: theme.colorScheme.primary,
              ),
              recognizer: segment.path == null ? null : _opening(segment.path!),
            ),
        ],
      ),
    );
  }

  TapGestureRecognizer _opening(String path) {
    final recognizer = TapGestureRecognizer()..onTap = () => widget.onOpen(path);
    _recognizers.add(recognizer);
    return recognizer;
  }
}

/// Terms and values, one per line, each read by TalkBack as « terme : valeur ». A value without a
/// term (a spread) is a line of its own.
class _Rows extends StatelessWidget {
  const _Rows({required this.rows});

  final List<(String, String)> rows;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Column(
      children: [
        for (final (index, (term, value)) in rows.indexed) ...[
          if (index > 0) const Divider(height: AppSpace.s3),
          Semantics(
            container: true,
            label: term.isEmpty ? value : '$term : $value',
            excludeSemantics: true,
            child: term.isEmpty
                ? SizedBox(
                    width: double.infinity,
                    child: Text(value, style: theme.textTheme.bodyMedium),
                  )
                : Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Expanded(flex: 2, child: Text(term, style: theme.textTheme.bodySmall)),
                      const SizedBox(width: AppSpace.s2),
                      Expanded(
                        flex: 3,
                        child: Text(
                          value,
                          textAlign: TextAlign.end,
                          style: theme.textTheme.bodyMedium?.copyWith(fontWeight: AppType.semibold),
                        ),
                      ),
                    ],
                  ),
          ),
        ],
      ],
    );
  }
}

class _Text extends StatelessWidget {
  const _Text(this.text, {this.soft = false});

  final String text;
  final bool soft;

  @override
  Widget build(BuildContext context) =>
      Text(text, style: Theme.of(context).textTheme.bodyMedium?.copyWith(color: soft ? AppColors.inkSoft : null));
}

/// The text of a block whose heading is not shown; TalkBack reads the heading first.
class _QuietText extends StatelessWidget {
  const _QuietText(this.heading, this.text, {this.soft = false});

  final String heading;
  final String text;
  final bool soft;

  @override
  Widget build(BuildContext context) => Semantics(
    container: true,
    label: '$heading : $text',
    excludeSemantics: true,
    child: _Text(text, soft: soft),
  );
}

/// Where a figure comes from, in small type.
class _Source extends StatelessWidget {
  const _Source(this.text);

  final String text;

  @override
  Widget build(BuildContext context) => Text(text, style: Theme.of(context).textTheme.labelSmall);
}

/// A way on from a block: a 48 dp text button, an arrow after it; an outward arrow for a page of
/// the site, which opens in the browser.
class _Link extends StatelessWidget {
  const _Link({required this.label, required this.onTap, this.external = false});

  final String label;
  final VoidCallback onTap;
  final bool external;

  @override
  Widget build(BuildContext context) => Align(
    alignment: Alignment.centerLeft,
    child: TextButton(
      style: TextButton.styleFrom(
        minimumSize: const Size(AppSizes.touch, AppSizes.touch),
        padding: const EdgeInsets.symmetric(horizontal: AppSpace.s1),
        alignment: Alignment.centerLeft,
      ),
      onPressed: onTap,
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Flexible(child: Text(label)),
          const SizedBox(width: AppSpace.s1),
          Icon(external ? LucideIcons.externalLink : LucideIcons.arrowRight, size: AppSizes.iconSmall),
        ],
      ),
    ),
  );
}

/// Quick replies and starters, as chips that wrap.
class _Choices extends StatelessWidget {
  const _Choices({required this.children});

  final List<Widget> children;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(top: AppSpace.s2),
    child: Wrap(spacing: AppSpace.s2, runSpacing: AppSpace.s2, children: children),
  );
}

class _Choice extends StatelessWidget {
  const _Choice({required this.label, required this.onTap});

  final String label;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => OutlinedButton(
    style: OutlinedButton.styleFrom(minimumSize: const Size(AppSizes.touch, AppSizes.touch)),
    onPressed: onTap,
    child: Text(label),
  );
}
