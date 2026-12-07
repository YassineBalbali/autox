import 'package:intl/intl.dart';

import '../../core/format/listing_text.dart' show labelOf;
import '../../core/format/numbers.dart';
import '../../core/forms/validation.dart' show fill;
import '../../core/labels/labels.g.dart';

/// Tendances du marché's French, as the web has it (`features/market/market.ts`): every fixed text
/// from `frontend/labels.fr.json`, through `labels.g.dart`.

/// The site's path for the page, which the app uses too.
const marketLocation = '/tendances';

/// One of the page's words (`market.*` in the labels).
String marketWord(String key) => marketTexts[key]!;

/// [marketWord] with its `{placeholders}` filled.
String marketFill(String key, Map<String, String> values) => fill(marketWord(key), values);

/// « 5 décembre 2026 ».
String marketDate(DateTime? date) => DateFormat('d MMMM y', 'fr_FR').format((date ?? DateTime.now()).toLocal());

/// A fuel's or a body type's label; `OTHER` is « Autres ».
String marketShareLabel(String code, {required bool fuel}) {
  if (code == 'OTHER') {
    return marketWord('other');
  }
  final label = labelOf(fuel ? fuelTypeLabels : bodyTypeLabels, code);
  return label.isEmpty ? code : label;
}

/// A bin in words: « Moins de 9 000 € », « 9 000 € à 10 500 € », « 19 500 € et plus ». Amounts in cents.
String marketBinLabel(int? from, int? to) {
  if (from == null && to == null) {
    return marketWord('colPrices');
  }
  if (from == null) {
    return marketFill('binUnder', {'amount': formatPrice(to!)});
  }
  if (to == null) {
    return marketFill('binOver', {'amount': formatPrice(from)});
  }
  return marketFill('binBetween', {'from': formatPrice(from), 'to': formatPrice(to)});
}

/// « 12 k€ », « 8,5 k€ »: an amount in euros short enough for an axis.
String compactEuros(double euros) {
  if (euros.abs() < 1000) {
    return '${formatInteger(euros.round())} €';
  }
  final thousands = euros / 1000;
  final text = thousands == thousands.roundToDouble()
      ? '${thousands.round()}'
      : NumberFormat('0.#', 'fr_FR').format(thousands);
  return '$text k€';
}

/// « 1 annonce », « 71 annonces ».
String marketListings(int count) =>
    marketFill(count >= 2 ? 'listingsMany' : 'listingsOne', {'count': formatInteger(count)});
