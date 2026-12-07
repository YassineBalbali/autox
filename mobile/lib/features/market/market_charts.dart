import 'dart:math' as math;

import 'package:autox_api/autox_api.dart' show MarketPriceBin, MarketYearPoint;
import 'package:fl_chart/fl_chart.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/format/numbers.dart';
import '../../core/theme/tokens.dart';
import 'market_text.dart';

/// Round steps for a euro axis.
const _steps = [100, 200, 250, 500, 1000, 2000, 2500, 5000, 10000, 20000, 25000, 50000, 100000];

/// About four round ticks covering [low] to [high], in euros: the web's `euroTicks`.
List<double> euroTicks(double low, double high, {int count = 4}) {
  final span = math.max(high - low, 1);
  final step = _steps.firstWhere((candidate) => span / candidate <= count, orElse: () => _steps.last).toDouble();
  final first = (low / step).floorToDouble() * step;
  final last = (high / step).ceilToDouble() * step;
  final ticks = <double>[for (var tick = first; tick <= last + step / 2; tick += step) tick];
  return ticks.length >= 2 ? ticks : [first, first + step];
}

/// The median by year, joined by a line over the quartile band; a missing year breaks both.
/// Hidden from TalkBack, which reads the table under it.
class YearChart extends StatelessWidget {
  const YearChart({super.key, required this.points});

  final List<MarketYearPoint> points;

  @override
  Widget build(BuildContext context) {
    final sorted = [...points]..sort((a, b) => a.year.compareTo(b.year));
    final runs = <List<MarketYearPoint>>[];
    for (final point in sorted) {
      if (runs.isNotEmpty && point.year == runs.last.last.year + 1) {
        runs.last.add(point);
      } else {
        runs.add([point]);
      }
    }
    final ticks = euroTicks(
      sorted.map((p) => p.lowAmount / 100).reduce(math.min),
      sorted.map((p) => p.highAmount / 100).reduce(math.max),
    );
    final style = Theme.of(context).textTheme.labelSmall?.copyWith(color: AppColors.inkSoft);
    LineChartBarData line(List<MarketYearPoint> run, double Function(MarketYearPoint) value, {required bool median}) =>
        LineChartBarData(
          spots: [for (final p in run) FlSpot(p.year.toDouble(), value(p))],
          color: median ? AppColors.accent : Colors.transparent,
          barWidth: median ? 2 : 0,
          dotData: FlDotData(
            show: median,
            getDotPainter: (_, _, _, _) =>
                FlDotCirclePainter(radius: 4, color: AppColors.surface, strokeWidth: 2, strokeColor: AppColors.accent),
          ),
        );
    final bars = <LineChartBarData>[];
    final between = <BetweenBarsData>[];
    for (final run in runs) {
      final first = bars.length;
      bars
        ..add(line(run, (p) => p.lowAmount / 100, median: false))
        ..add(line(run, (p) => p.highAmount / 100, median: false))
        ..add(line(run, (p) => p.medianAmount / 100, median: true));
      between.add(BetweenBarsData(fromIndex: first, toIndex: first + 1, color: AppColors.accentSoft));
    }
    final years = sorted.map((p) => p.year).toSet();
    return ExcludeSemantics(
      child: SizedBox(
        height: 220,
        child: LineChart(
          LineChartData(
            minX: sorted.first.year - 0.5,
            maxX: sorted.last.year + 0.5,
            minY: ticks.first,
            maxY: ticks.last,
            lineBarsData: bars,
            betweenBarsData: between,
            lineTouchData: const LineTouchData(enabled: false),
            borderData: FlBorderData(show: false),
            gridData: FlGridData(
              drawVerticalLine: false,
              horizontalInterval: ticks[1] - ticks[0],
              getDrawingHorizontalLine: (_) => const FlLine(color: AppColors.line, strokeWidth: 1),
            ),
            titlesData: FlTitlesData(
              topTitles: const AxisTitles(),
              rightTitles: const AxisTitles(),
              leftTitles: AxisTitles(
                sideTitles: SideTitles(
                  showTitles: true,
                  reservedSize: 52,
                  interval: ticks[1] - ticks[0],
                  getTitlesWidget: (value, meta) => SideTitleWidget(
                    meta: meta,
                    child: Text(compactEuros(value), style: style),
                  ),
                ),
              ),
              bottomTitles: AxisTitles(
                sideTitles: SideTitles(
                  showTitles: true,
                  interval: 1,
                  reservedSize: 28,
                  getTitlesWidget: (value, meta) => years.contains(value.round()) && value == value.roundToDouble()
                      ? SideTitleWidget(
                          meta: meta,
                          child: Text('${value.round()}', style: style),
                        )
                      : const SizedBox.shrink(),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// The spread of prices, its count over each bar; the bar holding [markerCents] (a listing's own
/// price) is drawn solid. Hidden from TalkBack, which reads the table under it.
class HistogramChart extends StatelessWidget {
  const HistogramChart({super.key, required this.bins, this.markerCents});

  final List<MarketPriceBin> bins;
  final int? markerCents;

  int get marked {
    final marker = markerCents;
    if (marker == null) {
      return -1;
    }
    return bins.indexWhere(
      (bin) =>
          (bin.fromAmount == null || marker >= bin.fromAmount!) && (bin.toAmount == null || marker < bin.toAmount!),
    );
  }

  @override
  Widget build(BuildContext context) {
    final style = Theme.of(context).textTheme.labelSmall?.copyWith(color: AppColors.inkSoft);
    final most = bins.map((bin) => bin.count).fold<int>(1, math.max);
    final every = bins.length > 5 ? 2 : 1;
    return ExcludeSemantics(
      child: SizedBox(
        height: 200,
        child: BarChart(
          BarChartData(
            maxY: most * 1.15,
            alignment: BarChartAlignment.spaceAround,
            barTouchData: const BarTouchData(enabled: false),
            borderData: FlBorderData(
              show: true,
              border: const Border(bottom: BorderSide(color: AppColors.lineStrong)),
            ),
            gridData: const FlGridData(show: false),
            barGroups: [
              for (final (index, bin) in bins.indexed)
                BarChartGroupData(
                  x: index,
                  barRods: [
                    BarChartRodData(
                      toY: bin.count.toDouble(),
                      width: 22,
                      color: index == marked ? AppColors.accent : AppColors.accentSoft,
                      borderSide: const BorderSide(color: AppColors.accent),
                      borderRadius: const BorderRadius.vertical(top: Radius.circular(2)),
                    ),
                  ],
                ),
            ],
            titlesData: FlTitlesData(
              leftTitles: const AxisTitles(),
              rightTitles: const AxisTitles(),
              topTitles: AxisTitles(
                sideTitles: SideTitles(
                  showTitles: true,
                  reservedSize: 22,
                  getTitlesWidget: (value, meta) => SideTitleWidget(
                    meta: meta,
                    child: Text(formatInteger(bins[value.toInt()].count), style: style?.copyWith(color: AppColors.ink)),
                  ),
                ),
              ),
              bottomTitles: AxisTitles(
                sideTitles: SideTitles(
                  showTitles: true,
                  reservedSize: 28,
                  getTitlesWidget: (value, meta) {
                    final bin = bins[value.toInt()];
                    final from = bin.fromAmount;
                    return value.toInt() % every == 0 && from != null
                        ? SideTitleWidget(
                            meta: meta,
                            child: Text('≥ ${compactEuros(from / 100)}', style: style),
                          )
                        : const SizedBox.shrink();
                  },
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// Counts as horizontal bars, each with its number and, when [percent], its share of the total.
class ShareBars extends StatelessWidget {
  const ShareBars({super.key, required this.rows, this.percent = true});

  final List<(String, int)> rows;
  final bool percent;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final total = rows.fold<int>(0, (sum, row) => sum + row.$2);
    final most = rows.fold<int>(1, (top, row) => math.max(top, row.$2));
    return Column(
      children: [
        for (final (label, count) in rows)
          Padding(
            padding: const EdgeInsets.symmetric(vertical: AppSpace.s1),
            child: MergeSemantics(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Expanded(child: Text(label, style: theme.textTheme.bodyMedium)),
                      const SizedBox(width: AppSpace.s2),
                      Flexible(
                        child: Text(
                          percent && total > 0
                              ? '${marketListings(count)} · ${(count * 100 / total).round()} %'
                              : marketListings(count),
                          textAlign: TextAlign.end,
                          style: theme.textTheme.bodySmall,
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: AppSpace.s1),
                  ExcludeSemantics(
                    child: ClipRRect(
                      borderRadius: BorderRadius.circular(AppRadius.sm),
                      child: Container(
                        height: 10,
                        width: double.infinity,
                        color: AppColors.surfaceSunk,
                        alignment: Alignment.centerLeft,
                        child: FractionallySizedBox(
                          widthFactor: count / most,
                          heightFactor: 1,
                          child: const ColoredBox(color: AppColors.accent),
                        ),
                      ),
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
