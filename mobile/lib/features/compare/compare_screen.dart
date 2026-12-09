import 'package:autox_api/autox_api.dart' show PublicListingSummary;
import 'package:cached_network_image/cached_network_image.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/api/api_failure.dart';
import '../../core/format/listing_text.dart';
import '../../core/theme/tokens.dart';
import '../../core/widgets/surfaces.dart';
import '../favourites/favourites.dart' show summaryOfDetail;
import '../listing/listing_locations.dart';
import '../listing/listing_providers.dart';
import '../listing/listing_text.dart' show creditWarning, exampleRatePercent;
import '../listing/widgets/listing_tags.dart' show imageCacheKey;
import 'comparison.dart';
import 'comparison_rows.dart';

/// « Comparer »: the listings side by side, a column each, the same rows for all — the web's
/// comparison page. Two columns fill the phone's width and the others are a swipe away, the row
/// names staying put at the left; the swipe stops on a column.
///
/// The best value of a row is marked in words for TalkBack, which reads each cell with its row
/// and its listing. « Seulement les différences » hides the rows where all say the same.
class CompareScreen extends ConsumerStatefulWidget {
  const CompareScreen({super.key});

  /// Every row the same height, so the row names at the left stay level with their cells; taller
  /// as the system text grows ([rowHeightFor]).
  static const double rowHeight = 64;
  static const double headHeight = 236;

  /// The row's height for the text size: its text part grows with the text, up to twice.
  static double rowHeightFor(TextScaler scaler) => rowHeight * scaler.scale(1).clamp(1.0, 2.0);

  /// The column head's: the photo stays, the words and the buttons grow.
  static double headHeightFor(TextScaler scaler) =>
      photoHeight + (headHeight - photoHeight) * scaler.scale(1).clamp(1.0, 2.0);
  static const double labelWidth = 96;
  static const double photoHeight = 88;

  @override
  ConsumerState<CompareScreen> createState() => _CompareScreenState();
}

class _CompareScreenState extends ConsumerState<CompareScreen> {
  bool _onlyDifferences = false;

  static bool _gone(Object error) => switch (ApiFailure.from(error)) {
    ServerFailure(status: 404) => true,
    _ => false,
  };

  @override
  Widget build(BuildContext context) {
    final entries = ref.watch(comparisonProvider);
    final states = [for (final entry in entries) ref.watch(listingDetailProvider(entry.id))];
    final columns = <ComparedColumn>[
      for (var i = 0; i < entries.length; i++)
        (
          id: entries[i].id,
          detail: states[i].value,
          minorUnit: minorUnitOf(ref, states[i].value?.currencyCode ?? entries[i].listing?.currencyCode),
        ),
    ];
    final heads = [
      for (var i = 0; i < entries.length; i++)
        _Head(
          id: entries[i].id,
          listing: states[i].value == null ? entries[i].listing : summaryOfDetail(states[i].value!),
          gone: states[i] is AsyncError && _gone((states[i] as AsyncError).error),
        ),
    ];
    final rows = comparisonRows(columns).where((row) => !_onlyDifferences || row.differs).toList();

    return Scaffold(
      appBar: AppBar(
        title: const Text('Comparer'),
        centerTitle: false,
        actions: [
          if (entries.isNotEmpty)
            IconButton(
              tooltip: 'Tout retirer',
              onPressed: () => ref.read(comparisonProvider.notifier).clear(),
              icon: const Icon(LucideIcons.trash2, size: AppSizes.icon),
            ),
        ],
      ),
      body: entries.isEmpty
          ? const _Empty()
          : ListView(
              padding: const EdgeInsets.fromLTRB(AppSpace.gutter, AppSpace.s2, AppSpace.gutter, AppSpace.s6),
              children: [
                Text(
                  '${entries.length} annonce${entries.length > 1 ? 's' : ''} sur $comparisonLimit au plus, gardées sur ce téléphone.',
                  style: Theme.of(context).textTheme.bodySmall,
                ),
                SwitchListTile(
                  contentPadding: EdgeInsets.zero,
                  title: const Text('Seulement les différences'),
                  value: _onlyDifferences,
                  onChanged: (value) => setState(() => _onlyDifferences = value),
                ),
                const SizedBox(height: AppSpace.s2),
                AppCard(
                  padding: EdgeInsets.zero,
                  child: LayoutBuilder(
                    builder: (context, constraints) => _Table(
                      heads: heads,
                      rows: rows,
                      columnWidth: (constraints.maxWidth - CompareScreen.labelWidth) / 2,
                    ),
                  ),
                ),
                const SizedBox(height: AppSpace.s3),
                Text(
                  'Mensualité estimée : crédit sans apport sur $defaultFinancingMonths mois au taux d’exemple de '
                  '${'$exampleRatePercent'.replaceFirst('.', ',')} %, pas une offre. $creditWarning',
                  style: Theme.of(context).textTheme.bodySmall,
                ),
              ],
            ),
    );
  }
}

class _Head {
  const _Head({required this.id, required this.listing, required this.gone});

  final String id;
  final PublicListingSummary? listing;
  final bool gone;

  String get title {
    final listing = this.listing;
    return listing == null ? 'Annonce' : headlineOfListing(listing).title;
  }
}

/// The row names, fixed, beside the columns, which scroll sideways a column at a time.
class _Table extends ConsumerWidget {
  const _Table({required this.heads, required this.rows, required this.columnWidth});

  final List<_Head> heads;
  final List<ComparedRow> rows;
  final double columnWidth;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final theme = Theme.of(context);
    final scaler = MediaQuery.textScalerOf(context);
    final rowHeight = CompareScreen.rowHeightFor(scaler);
    final headHeight = CompareScreen.headHeightFor(scaler);
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        SizedBox(
          width: CompareScreen.labelWidth,
          child: ExcludeSemantics(
            child: Column(
              children: [
                SizedBox(height: headHeight),
                for (final row in rows)
                  Container(
                    height: rowHeight,
                    width: double.infinity,
                    padding: const EdgeInsets.symmetric(horizontal: AppSpace.s3),
                    alignment: Alignment.centerLeft,
                    decoration: BoxDecoration(
                      border: Border(
                        top: const BorderSide(color: AppColors.line),
                        left: BorderSide(color: row.differs ? AppColors.accent : Colors.transparent, width: 3),
                      ),
                    ),
                    child: Text(
                      row.label,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: theme.textTheme.labelMedium?.copyWith(
                        color: row.differs ? AppColors.ink : AppColors.inkSoft,
                      ),
                    ),
                  ),
              ],
            ),
          ),
        ),
        Expanded(
          child: SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            physics: _ColumnSnap(columnWidth),
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                for (var i = 0; i < heads.length; i++)
                  SizedBox(
                    width: columnWidth,
                    child: Column(
                      children: [
                        _ColumnHead(head: heads[i], height: headHeight),
                        for (final row in rows)
                          _Cell(
                            row: row,
                            cell: row.cells[i],
                            listing: heads[i].title,
                            gone: heads[i].gone,
                            height: rowHeight,
                          ),
                      ],
                    ),
                  ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}

class _ColumnHead extends ConsumerWidget {
  const _ColumnHead({required this.head, required this.height});

  final _Head head;
  final double height;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final theme = Theme.of(context);
    final listing = head.listing;
    final cover = listing == null ? null : coverOf(listing);
    final subtitle = listing == null ? null : headlineOfListing(listing).subtitle;
    return Container(
      height: height,
      padding: const EdgeInsets.all(AppSpace.s2),
      decoration: const BoxDecoration(
        border: Border(left: BorderSide(color: AppColors.line)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          ClipRRect(
            borderRadius: BorderRadius.circular(AppRadius.sm),
            child: SizedBox(
              height: CompareScreen.photoHeight,
              width: double.infinity,
              child: cover == null
                  ? const ColoredBox(
                      color: AppColors.surfaceSunk,
                      child: Icon(LucideIcons.car, color: AppColors.inkFaint),
                    )
                  : Opacity(
                      opacity: head.gone ? 0.5 : 1,
                      child: CachedNetworkImage(
                        imageUrl: cover.url!,
                        cacheKey: imageCacheKey(cover.url!),
                        fit: BoxFit.cover,
                        errorWidget: (_, _, _) => const ColoredBox(color: AppColors.surfaceSunk),
                      ),
                    ),
            ),
          ),
          const SizedBox(height: AppSpace.s1),
          Semantics(
            header: true,
            child: Text(
              head.gone ? 'Indisponible · ${head.title}' : head.title,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: theme.textTheme.titleSmall,
            ),
          ),
          if (subtitle != null)
            Text(subtitle, maxLines: 1, overflow: TextOverflow.ellipsis, style: theme.textTheme.bodySmall),
          const Spacer(),
          Row(
            children: [
              if (!head.gone)
                Expanded(
                  child: Semantics(
                    label: 'Voir l’annonce ${head.title}',
                    button: true,
                    excludeSemantics: true,
                    child: FilledButton(
                      style: FilledButton.styleFrom(
                        minimumSize: const Size(0, AppSizes.touch),
                        padding: const EdgeInsets.symmetric(horizontal: AppSpace.s2),
                      ),
                      onPressed: () => context.push(listingLocation(head.id)),
                      child: const FittedBox(fit: BoxFit.scaleDown, child: Text('Voir', maxLines: 1)),
                    ),
                  ),
                )
              else
                const Spacer(),
              Semantics(
                label: 'Retirer ${head.title} de la comparaison',
                button: true,
                excludeSemantics: true,
                child: IconButton(
                  onPressed: () => ref.read(comparisonProvider.notifier).remove(head.id),
                  icon: const Icon(LucideIcons.x, size: AppSizes.icon),
                ),
              ),
            ],
          ),
        ],
      ),
    );
  }
}

class _Cell extends StatelessWidget {
  const _Cell({required this.row, required this.cell, required this.listing, required this.gone, required this.height});

  final double height;

  final ComparedRow row;
  final ComparedCell cell;
  final String listing;
  final bool gone;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Semantics(
      container: true,
      label: '${row.label}, $listing : ${cell.text}${cell.best ? ', le meilleur' : ''}',
      excludeSemantics: true,
      child: Container(
        height: height,
        width: double.infinity,
        padding: const EdgeInsets.symmetric(horizontal: AppSpace.s2),
        alignment: Alignment.centerLeft,
        decoration: BoxDecoration(
          color: cell.best ? AppColors.successSoft : null,
          border: const Border(
            top: BorderSide(color: AppColors.line),
            left: BorderSide(color: AppColors.line),
          ),
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              cell.text,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: theme.textTheme.bodyMedium?.copyWith(
                color: gone ? AppColors.inkFaint : AppColors.ink,
                fontWeight: cell.best ? AppType.bold : null,
              ),
            ),
            if (cell.best)
              Row(
                children: [
                  const Icon(LucideIcons.check, size: AppSizes.iconTiny, color: AppColors.success),
                  const SizedBox(width: AppSpace.s0),
                  Flexible(
                    child: Text(
                      'Le meilleur',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: AppText.tag.copyWith(color: AppColors.success, fontWeight: AppType.bold),
                    ),
                  ),
                ],
              ),
          ],
        ),
      ),
    );
  }
}

/// Sideways scrolling that comes to rest on a column's edge.
class _ColumnSnap extends ScrollPhysics {
  const _ColumnSnap(this.extent, {super.parent});

  final double extent;

  @override
  _ColumnSnap applyTo(ScrollPhysics? ancestor) => _ColumnSnap(extent, parent: buildParent(ancestor));

  @override
  Simulation? createBallisticSimulation(ScrollMetrics position, double velocity) {
    if ((velocity <= 0 && position.pixels <= position.minScrollExtent) ||
        (velocity >= 0 && position.pixels >= position.maxScrollExtent)) {
      return super.createBallisticSimulation(position, velocity);
    }
    final page =
        position.pixels / extent + (velocity.abs() > toleranceFor(position).velocity ? velocity.sign * 0.5 : 0);
    final target = (page.round() * extent).clamp(position.minScrollExtent, position.maxScrollExtent);
    if ((target - position.pixels).abs() < toleranceFor(position).distance) {
      return null;
    }
    return ScrollSpringSimulation(spring, position.pixels, target, velocity, tolerance: toleranceFor(position));
  }

  @override
  bool get allowImplicitScrolling => false;
}

class _Empty extends StatelessWidget {
  const _Empty();

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.all(AppSpace.s5),
      child: Column(
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          const IconTile(icon: LucideIcons.gitCompareArrows, size: AppSizes.touch + AppSpace.s4),
          const SizedBox(height: AppSpace.s4),
          Text('Rien à comparer pour l’instant', style: theme.textTheme.titleLarge, textAlign: TextAlign.center),
          const SizedBox(height: AppSpace.s2),
          Text(
            'Touchez « Comparer » sur une annonce pour la mettre ici, jusqu’à $comparisonLimit.',
            style: theme.textTheme.bodyMedium?.copyWith(color: AppColors.inkSoft),
            textAlign: TextAlign.center,
          ),
          const SizedBox(height: AppSpace.s5),
          FilledButton.icon(
            style: FilledButton.styleFrom(minimumSize: const Size(0, AppSizes.control)),
            onPressed: () => context.go('/recherche'),
            icon: const Icon(LucideIcons.search, size: AppSizes.icon),
            label: const Text('Rechercher une voiture'),
          ),
        ],
      ),
    );
  }
}
