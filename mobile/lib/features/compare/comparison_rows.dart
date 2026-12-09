import 'package:autox_api/autox_api.dart' show PublicListingDetail;

import '../../core/format/listing_text.dart' show labelOf;
import '../../core/format/numbers.dart';
import '../../core/labels/labels.g.dart';
import '../listing/listing_text.dart' show exampleRatePercent, simulateCredit;

/// The financing the monthly estimate assumes: the listing's simulator as it opens — no down
/// payment, 48 months, its example rate (the web's `DEFAULT_FINANCING`).
const defaultFinancingMonths = 48;

/// One column: a listing as it is now, or null for one no longer online (or not answered yet).
typedef ComparedColumn = ({String id, PublicListingDetail? detail, int minorUnit});

typedef ComparedCell = ({String text, bool best});

typedef ComparedRow = ({String key, String label, List<ComparedCell> cells, bool differs});

const _none = '—';

/// The crit'air classes as numbers, 0 best; unclassified is none.
const _critAirNumber = {'ZERO': 0, 'ONE': 1, 'TWO': 2, 'THREE': 3, 'FOUR': 4, 'FIVE': 5};

/// The price indicator's levels, best first.
const _levelRank = {'GOOD_DEAL': 0, 'MARKET': 1, 'ABOVE_MARKET': 2};

enum _Best { lowest, highest }

class _Row {
  const _Row(this.key, this.label, this.text, {this.best, this.score});

  final String key;
  final String label;
  final String? Function(PublicListingDetail listing, int minorUnit) text;
  final _Best? best;
  final num? Function(PublicListingDetail listing)? score;
}

/// The monthly payment of the default financing on a sale's price; null for a lease.
int? monthlyEstimate(PublicListingDetail listing) {
  final price = listing.priceAmount;
  if (listing.leasing != null || price == null) {
    return null;
  }
  return simulateCredit(
    principal: price,
    annualRatePercent: exampleRatePercent,
    months: defaultFinancingMonths,
  )?.monthly;
}

String? _label(Map<String, String> labels, String? value) => value == null ? null : labelOf(labels, value);

final _rows = <_Row>[
  _Row(
    'price',
    'Prix',
    (listing, minorUnit) {
      final currency = listing.currencyCode ?? 'EUR';
      final monthly = listing.leasing?.monthlyPayment;
      if (monthly != null) {
        return '${formatPrice(monthly, currency: currency, minorUnit: minorUnit)} / mois (location)';
      }
      final price = listing.priceAmount;
      return price == null ? null : formatPrice(price, currency: currency, minorUnit: minorUnit);
    },
    best: _Best.lowest,
    // A lease's cash price is not what its customer pays: not ranked against sales.
    score: (listing) => listing.leasing != null ? null : listing.priceAmount,
  ),
  _Row(
    'indicator',
    'Indicateur de prix',
    (listing, _) => _label(priceLevelLabels, listing.priceIndicator?.level?.value),
    best: _Best.lowest,
    score: (listing) => _levelRank[listing.priceIndicator?.level?.value],
  ),
  _Row(
    'year',
    'Année',
    (listing, _) => listing.vehicle?.firstRegistrationYear?.toString(),
    best: _Best.highest,
    score: (listing) => listing.vehicle?.firstRegistrationYear,
  ),
  _Row(
    'mileage',
    'Kilométrage',
    (listing, _) => listing.mileageKm == null ? null : formatKm(listing.mileageKm!),
    best: _Best.lowest,
    score: (listing) => listing.mileageKm,
  ),
  _Row('fuel', 'Énergie', (listing, _) => _label(fuelTypeLabels, listing.vehicle?.fuelType?.value)),
  _Row('gearbox', 'Boîte', (listing, _) => _label(gearboxLabels, listing.vehicle?.gearbox?.value)),
  _Row(
    'power',
    'Puissance',
    (listing, _) => listing.vehicle?.powerHp == null ? null : '${formatInteger(listing.vehicle!.powerHp!)}${nbsp}ch',
    best: _Best.highest,
    score: (listing) => listing.vehicle?.powerHp,
  ),
  _Row(
    'critAir',
    'Crit’Air (estimé)',
    (listing, _) => _label(critAirLabels, listing.critAir?.value),
    best: _Best.lowest,
    score: (listing) => _critAirNumber[listing.critAir?.value],
  ),
  _Row('body', 'Carrosserie', (listing, _) => _label(bodyTypeLabels, listing.vehicle?.bodyType?.value)),
  _Row('city', 'Ville', (listing, _) {
    final city = listing.location?.city;
    if (city == null || city.isEmpty) {
      return null;
    }
    return [listing.location?.postalCode, city].whereType<String>().where((part) => part.isNotEmpty).join(' ');
  }),
  _Row('seller', 'Vendeur', (listing, _) => _label(userRoleLabels, listing.seller?.role)),
  _Row(
    'monthly',
    'Mensualité estimée',
    (listing, minorUnit) {
      final monthly = monthlyEstimate(listing);
      return monthly == null
          ? null
          : '${formatPrice(monthly, currency: listing.currencyCode ?? 'EUR', minorUnit: minorUnit)} / mois';
    },
    best: _Best.lowest,
    score: monthlyEstimate,
  ),
];

/// The comparison's rows, a cell per column in the columns' order — the web's `comparisonRows`.
///
/// A row's best is marked only where it means something: two listings at least that say, not all
/// the same. A listing no longer online has « — » everywhere and is never best.
List<ComparedRow> comparisonRows(List<ComparedColumn> columns) => [for (final row in _rows) _rowOf(row, columns)];

ComparedRow _rowOf(_Row row, List<ComparedColumn> columns) {
  final texts = [
    for (final column in columns) column.detail == null ? null : row.text(column.detail!, column.minorUnit),
  ];
  final scores = [
    for (final column in columns) column.detail == null || row.score == null ? null : row.score!(column.detail!),
  ];
  final known = scores.whereType<num>().toList();
  num? winner;
  if (row.best != null && known.length >= 2 && known.toSet().length > 1) {
    winner = row.best == _Best.lowest ? known.reduce((a, b) => a < b ? a : b) : known.reduce((a, b) => a > b ? a : b);
  }
  final said = texts.whereType<String>().toSet();
  return (
    key: row.key,
    label: row.label,
    cells: [
      for (var i = 0; i < columns.length; i++) (text: texts[i] ?? _none, best: winner != null && scores[i] == winner),
    ],
    differs: said.length > 1,
  );
}
