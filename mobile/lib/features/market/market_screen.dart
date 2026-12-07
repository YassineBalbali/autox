import 'package:autox_api/autox_api.dart' show MarketModel, MarketModelTrend, MarketOverview;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/format/numbers.dart';
import '../../core/theme/tokens.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/surfaces.dart';
import 'market_charts.dart';
import 'market_providers.dart';
import 'market_text.dart';

/// Tendances du marché (docs/features-plan.md, section 3), the web's `/tendances`: one model's
/// asking prices by year and their spread, and what is on sale by fuel and body type. Under the
/// minimum sizes a sentence says how far off it is; a banner says when demo listings are counted.
class MarketScreen extends ConsumerWidget {
  const MarketScreen({super.key, this.modelId, this.fuel, this.priceEuros});

  final String? modelId;
  final String? fuel;

  /// The listing it was opened from, marked on the spread.
  final int? priceEuros;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final available = ref.watch(marketAvailableProvider);
    return Scaffold(
      appBar: AppBar(title: Text(marketWord('title'))),
      body: available.when(
        loading: () => LoadingView(label: marketWord('title')),
        error: (_, _) => _Notice(marketWord('unavailable')),
        data: (on) =>
            on ? _Body(modelId: modelId, fuel: fuel, priceEuros: priceEuros) : _Notice(marketWord('unavailable')),
      ),
    );
  }
}

class _Notice extends StatelessWidget {
  const _Notice(this.text);

  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.all(AppSpace.gutter),
    child: Text(text, key: const Key('market-notice'), style: Theme.of(context).textTheme.bodyLarge),
  );
}

class _Body extends ConsumerWidget {
  const _Body({this.modelId, this.fuel, this.priceEuros});

  final String? modelId;
  final String? fuel;
  final int? priceEuros;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final theme = Theme.of(context);
    final overview = ref.watch(marketOverviewProvider);
    final models = ref.watch(marketModelsProvider);
    final id = modelId;
    final trend = id == null ? null : ref.watch(marketTrendProvider((modelId: id, fuel: fuelOf(fuel))));
    final demo = [overview.value?.demoCount ?? 0, trend?.value?.demoCount ?? 0].reduce((a, b) => a > b ? a : b);

    return RefreshIndicator(
      onRefresh: () async {
        ref
          ..invalidate(marketOverviewProvider)
          ..invalidate(marketModelsProvider);
        if (id != null) {
          ref.invalidate(marketTrendProvider((modelId: id, fuel: fuelOf(fuel))));
        }
      },
      child: ListView(
        padding: const EdgeInsets.fromLTRB(AppSpace.gutter, AppSpace.s3, AppSpace.gutter, AppSpace.s6),
        children: [
          Text(marketWord('lead'), style: theme.textTheme.bodyMedium?.copyWith(color: AppColors.inkSoft)),
          if (demo > 0) ...[const SizedBox(height: AppSpace.s3), const _DemoBanner()],
          const SizedBox(height: AppSpace.s4),
          Text(marketWord('modelTitle'), style: theme.textTheme.titleLarge),
          const SizedBox(height: AppSpace.s2),
          ...models.when(
            loading: () => [LoadingView(label: marketWord('pickModel'))],
            error: (error, _) => [FailureView(error: error, onRetry: () => ref.invalidate(marketModelsProvider))],
            data: (models) => models.isEmpty
                ? [
                    Text(marketFill('noModels', {'model': '10', 'point': '5'}), key: const Key('market-no-models')),
                  ]
                : [
                    _ModelPicker(models: models, selected: id),
                    const SizedBox(height: AppSpace.s1),
                    Text(marketWord('pickNote'), key: const Key('market-pick-note'), style: theme.textTheme.bodySmall),
                  ],
          ),
          if (trend != null)
            ...trend.when(
              loading: () => [LoadingView(label: marketWord('yearsTitle'))],
              error: (error, _) => [Text(marketWord('loadError'))],
              data: (trend) => [_ModelTrend(trend: trend, fuel: fuel, priceEuros: priceEuros)],
            ),
          const SizedBox(height: AppSpace.s5),
          ...overview.when(
            loading: () => const [],
            error: (_, _) => const [],
            data: (overview) => [_Overview(overview: overview)],
          ),
        ],
      ),
    );
  }
}

class _DemoBanner extends StatelessWidget {
  const _DemoBanner();

  @override
  Widget build(BuildContext context) => Container(
    key: const Key('market-demo'),
    padding: const EdgeInsets.all(AppSpace.s3),
    decoration: BoxDecoration(
      color: AppColors.warnSoft,
      border: Border.all(color: AppColors.warn),
      borderRadius: BorderRadius.circular(AppRadius.md),
    ),
    child: Text.rich(
      TextSpan(
        children: [
          TextSpan(
            text: '${marketWord('demoTitle')} ',
            style: const TextStyle(fontWeight: FontWeight.w700),
          ),
          TextSpan(text: marketWord('demoBody')),
        ],
      ),
      style: Theme.of(context).textTheme.bodySmall?.copyWith(color: AppColors.ink),
    ),
  );
}

class _ModelPicker extends StatelessWidget {
  const _ModelPicker({required this.models, required this.selected});

  final List<MarketModel> models;
  final String? selected;

  @override
  Widget build(BuildContext context) {
    final known = models.any((model) => model.modelId == selected);
    return DropdownButtonFormField<String>(
      key: const Key('market-model-picker'),
      initialValue: known ? selected : null,
      isExpanded: true,
      decoration: InputDecoration(labelText: marketWord('pickModel')),
      hint: Text(marketWord('pickPrompt')),
      items: [
        for (final model in models) DropdownMenuItem(value: model.modelId, child: Text('${model.make} ${model.model}')),
      ],
      onChanged: (id) {
        if (id != null) {
          context.replace(marketLocationFor(modelId: id));
        }
      },
    );
  }
}

class _ModelTrend extends StatelessWidget {
  const _ModelTrend({required this.trend, required this.fuel, required this.priceEuros});

  final MarketModelTrend trend;
  final String? fuel;
  final int? priceEuros;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final name = '${trend.make} ${trend.model}';
    final minimums = trend.minimums;
    final fuels = trend.fuels.where((share) => share.code != 'OTHER').toList();
    final histogram = trend.histogram;
    final count = formatInteger(trend.listingCount);
    final values = {'count': count, 'date': marketDate(trend.generatedAt), 'demo': formatInteger(trend.demoCount)};
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (fuels.length > 1) ...[
          const SizedBox(height: AppSpace.s3),
          Wrap(
            spacing: AppSpace.s2,
            runSpacing: AppSpace.s1,
            children: [
              ChoiceChip(
                label: Text(marketWord('allFuels')),
                selected: fuelOf(fuel) == null,
                onSelected: (_) => context.replace(marketLocationFor(modelId: trend.modelId, priceEuros: priceEuros)),
              ),
              for (final share in fuels)
                ChoiceChip(
                  label: Text(marketShareLabel(share.code, fuel: true)),
                  selected: fuelOf(fuel)?.name == share.code,
                  onSelected: (_) => context.replace(
                    marketLocationFor(modelId: trend.modelId, fuel: share.code, priceEuros: priceEuros),
                  ),
                ),
            ],
          ),
        ],
        const SizedBox(height: AppSpace.s3),
        AppCard(
          key: const Key('market-years'),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text('${marketWord('yearsTitle')} · $name', style: theme.textTheme.titleMedium),
              const SizedBox(height: AppSpace.s3),
              if (trend.enough) ...[
                YearChart(points: trend.years),
                const SizedBox(height: AppSpace.s2),
                Text(
                  '${marketWord('yearsHint')} ${marketFill('yearsGap', {'point': '${minimums.point}'})}',
                  style: theme.textTheme.bodySmall,
                ),
                _DataTable(
                  headers: [
                    marketWord('colYear'),
                    marketWord('colMedian'),
                    marketWord('colLow'),
                    marketWord('colHigh'),
                    marketWord('colCount'),
                  ],
                  rows: [
                    for (final point in trend.years)
                      [
                        '${point.year}',
                        formatPrice(point.medianAmount),
                        formatPrice(point.lowAmount),
                        formatPrice(point.highAmount),
                        formatInteger(point.count),
                      ],
                  ],
                ),
              ] else
                Text(
                  marketFill('notEnoughModel', {
                    'count': count,
                    'minimum': '${minimums.model}',
                    'point': '${minimums.point}',
                  }),
                  key: const Key('market-not-enough'),
                ),
            ],
          ),
        ),
        const SizedBox(height: AppSpace.s3),
        AppCard(
          key: const Key('market-histogram'),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text('${marketWord('histogramTitle')} · $name', style: theme.textTheme.titleMedium),
              const SizedBox(height: AppSpace.s3),
              if (histogram != null && histogram.isNotEmpty) ...[
                HistogramChart(bins: histogram, markerCents: priceEuros == null ? null : priceEuros! * 100),
                if (priceEuros != null) ...[
                  const SizedBox(height: AppSpace.s2),
                  Text(
                    marketFill('histogramYours', {'amount': formatPrice(priceEuros! * 100)}),
                    key: const Key('market-marker'),
                    style: theme.textTheme.bodySmall,
                  ),
                ],
                _DataTable(
                  headers: [marketWord('colPrices'), marketWord('colCount')],
                  rows: [
                    for (final bin in histogram)
                      [marketBinLabel(bin.fromAmount, bin.toAmount), formatInteger(bin.count)],
                  ],
                ),
              ] else
                Text(
                  marketFill('histogramTooFew', {'count': count, 'minimum': '${minimums.histogram}'}),
                  key: const Key('market-too-few'),
                ),
            ],
          ),
        ),
        const SizedBox(height: AppSpace.s2),
        Text(
          '${marketFill(trend.demoCount > 0 ? 'sourceDemo' : 'source', values)} ${marketWord('askingNotSold')}',
          key: const Key('market-source'),
          style: theme.textTheme.bodySmall,
        ),
        const SizedBox(height: AppSpace.s1),
        Text(marketWord('indicatorNote'), style: theme.textTheme.bodySmall),
      ],
    );
  }
}

/// A chart's figures as a table, folded under « Voir les données ».
class _DataTable extends StatelessWidget {
  const _DataTable({required this.headers, required this.rows});

  final List<String> headers;
  final List<List<String>> rows;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    Widget cell(String text, {bool head = false, bool first = false}) => Padding(
      padding: const EdgeInsets.symmetric(vertical: AppSpace.s1, horizontal: AppSpace.s1),
      child: Text(
        text,
        textAlign: first ? TextAlign.start : TextAlign.end,
        style: head ? theme.textTheme.labelMedium : theme.textTheme.bodySmall,
      ),
    );
    // Two columns fit a phone at any text size, as a table. More do not: each row becomes a block,
    // its first value as a heading and the others under it, label and value on a line.
    final Widget data = headers.length <= 2
        ? Table(
            columnWidths: const {0: FlexColumnWidth(), 1: IntrinsicColumnWidth()},
            border: const TableBorder(horizontalInside: BorderSide(color: AppColors.line)),
            children: [
              TableRow(children: [for (final (i, header) in headers.indexed) cell(header, head: true, first: i == 0)]),
              for (final row in rows)
                TableRow(children: [for (final (i, value) in row.indexed) cell(value, first: i == 0)]),
            ],
          )
        : Column(
            key: const Key('market-data-stacked'),
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              for (final (index, row) in rows.indexed) ...[
                if (index > 0) const Divider(height: AppSpace.s3, color: AppColors.line),
                MergeSemantics(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Text('${headers.first} ${row.first}', style: theme.textTheme.labelLarge),
                      for (var i = 1; i < row.length && i < headers.length; i++)
                        Padding(
                          padding: const EdgeInsets.only(top: AppSpace.s1),
                          child: Wrap(
                            alignment: WrapAlignment.spaceBetween,
                            spacing: AppSpace.s2,
                            children: [
                              Text(headers[i], style: theme.textTheme.bodySmall),
                              Text(row[i], style: theme.textTheme.bodySmall?.copyWith(color: AppColors.ink)),
                            ],
                          ),
                        ),
                    ],
                  ),
                ),
              ],
            ],
          );
    return Theme(
      data: theme.copyWith(dividerColor: Colors.transparent),
      child: ExpansionTile(
        tilePadding: EdgeInsets.zero,
        childrenPadding: const EdgeInsets.only(bottom: AppSpace.s2),
        title: Text(marketWord('showData'), style: theme.textTheme.labelLarge?.copyWith(color: AppColors.accentStrong)),
        children: [data],
      ),
    );
  }
}

class _Overview extends StatelessWidget {
  const _Overview({required this.overview});

  final MarketOverview overview;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final values = {
      'count': formatInteger(overview.listingCount),
      'date': marketDate(overview.generatedAt),
      'demo': formatInteger(overview.demoCount),
      'minimum': formatInteger(overview.minimums.shares),
    };
    return Column(
      key: const Key('market-overview'),
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(marketWord('overviewTitle'), style: theme.textTheme.titleLarge),
        const SizedBox(height: AppSpace.s2),
        AppCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(marketWord('fuelTitle'), style: theme.textTheme.titleMedium),
              const SizedBox(height: AppSpace.s2),
              ShareBars(
                rows: [for (final s in overview.fuels) (marketShareLabel(s.code, fuel: true), s.count)],
                percent: overview.sharesShown,
              ),
            ],
          ),
        ),
        const SizedBox(height: AppSpace.s3),
        AppCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(marketWord('bodyTitle'), style: theme.textTheme.titleMedium),
              const SizedBox(height: AppSpace.s2),
              ShareBars(
                rows: [for (final s in overview.bodyTypes) (marketShareLabel(s.code, fuel: false), s.count)],
                percent: overview.sharesShown,
              ),
            ],
          ),
        ),
        const SizedBox(height: AppSpace.s2),
        if (!overview.sharesShown) Text(marketFill('sharesHidden', values), style: theme.textTheme.bodySmall),
        Text(
          marketFill(overview.demoCount > 0 ? 'sourceOverviewDemo' : 'sourceOverview', values),
          key: const Key('market-overview-source'),
          style: theme.textTheme.bodySmall,
        ),
      ],
    );
  }
}

/// The Rechercher home's way to the page, while the server has it on.
class MarketHomeCard extends ConsumerWidget {
  const MarketHomeCard({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    if (!(ref.watch(marketAvailableProvider).value ?? false)) {
      return const SizedBox.shrink();
    }
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.only(top: AppSpace.s3),
      child: MergeSemantics(
        child: Semantics(
          button: true,
          child: AppCard(
            key: const Key('market-home-card'),
            onTap: () => context.push(marketLocationFor()),
            child: Row(
              children: [
                const IconTile(icon: LucideIcons.chartColumn),
                const SizedBox(width: AppSpace.s3),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(marketWord('homeTitle'), style: theme.textTheme.titleMedium),
                      Text(marketWord('homeBody'), style: theme.textTheme.bodySmall),
                    ],
                  ),
                ),
                const SizedBox(width: AppSpace.s2),
                const Icon(LucideIcons.chevronRight, size: AppSizes.icon, color: AppColors.inkFaint),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// Under a listing's price: its model's trends, when the server has them and the model has a page,
/// so the link never leads to « pas assez d'annonces ». The price is carried to the spread.
class MarketListingLink extends ConsumerWidget {
  const MarketListingLink({super.key, required this.modelId, this.priceAmount});

  final String? modelId;

  /// In cents.
  final int? priceAmount;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final id = modelId;
    if (id == null || !(ref.watch(marketAvailableProvider).value ?? false)) {
      return const SizedBox.shrink();
    }
    final models = ref.watch(marketModelsProvider).value ?? const <MarketModel>[];
    final model = models.where((model) => model.modelId == id).firstOrNull;
    if (model == null) {
      return const SizedBox.shrink();
    }
    final price = priceAmount;
    return Align(
      alignment: Alignment.centerLeft,
      child: TextButton.icon(
        key: const Key('market-listing-link'),
        style: TextButton.styleFrom(
          minimumSize: const Size(AppSizes.touch, AppSizes.touch),
          padding: const EdgeInsets.symmetric(horizontal: AppSpace.s1),
        ),
        icon: const Icon(LucideIcons.chartColumn, size: AppSizes.iconSmall),
        label: Text(marketFill('listingLink', {'model': '${model.make} ${model.model}'})),
        onPressed: () =>
            context.push(marketLocationFor(modelId: id, priceEuros: price == null ? null : (price / 100).round())),
      ),
    );
  }
}
