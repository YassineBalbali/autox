import 'dart:convert';

import 'package:autox_api/autox_api.dart' show PublicListingSummary;
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../search/recent_searches.dart' show sharedPreferencesProvider;

/// The storage key, the web's (`autox.compare`), though the two never share storage.
const comparisonKey = 'autox.compare';

/// Most listings compared at once: the web's `COMPARISON_LIMIT`, which
/// `test/features/compare/comparison_test.dart` reads from `comparison.ts`.
const comparisonLimit = 4;

/// One listing in the comparison: the listing as it was when added, shown until the API answers.
class Compared {
  const Compared({required this.id, this.listing});

  final String id;
  final PublicListingSummary? listing;

  Map<String, Object?> toJson() => {'id': id, 'listing': listing?.toJson()};

  /// Null for anything that is not an entry this code wrote.
  static Compared? fromJson(Object? json) {
    if (json is! Map) {
      return null;
    }
    final id = json['id'];
    if (id is! String || id.isEmpty) {
      return null;
    }
    final listing = json['listing'];
    PublicListingSummary? summary;
    if (listing is Map) {
      try {
        summary = PublicListingSummary.fromJson(listing.cast<String, dynamic>());
      } on Object {
        summary = null;
      }
    }
    return Compared(id: id, listing: summary);
  }
}

/// The listings put side by side, on this phone only — the web's `Comparison`. In the order they
/// were added, so the columns stay where the person put them. No account, nothing sent to the API.
class Comparison extends Notifier<List<Compared>> {
  @override
  List<Compared> build() => _read();

  bool has(String id) => state.any((entry) => entry.id == id);

  bool get full => state.length >= comparisonLimit;

  /// Adds [listing] or takes it out. Returns false, changing nothing, when adding to a full one.
  bool toggle(PublicListingSummary listing) {
    final id = listing.id;
    if (id == null || id.isEmpty) {
      return false;
    }
    if (has(id)) {
      remove(id);
      return true;
    }
    if (full) {
      return false;
    }
    _write([...state, Compared(id: id, listing: listing)]);
    return true;
  }

  void remove(String id) => _write(state.where((entry) => entry.id != id).toList());

  void clear() => _write(const []);

  List<Compared> _read() {
    final raw = ref.read(sharedPreferencesProvider).getString(comparisonKey);
    if (raw == null) {
      return const [];
    }
    try {
      final parsed = jsonDecode(raw);
      if (parsed is! List) {
        return const [];
      }
      // Validated, not trusted: written by an earlier version, or by hand.
      final seen = <String>{};
      return List.unmodifiable(
        [
          for (final item in parsed.map(Compared.fromJson))
            if (item != null && seen.add(item.id)) item,
        ].take(comparisonLimit),
      );
    } on FormatException {
      return const [];
    }
  }

  void _write(List<Compared> entries) {
    state = List.unmodifiable(entries);
    // Not awaited: the screen is already right; a failed write only costs remembering it.
    ref
        .read(sharedPreferencesProvider)
        .setString(comparisonKey, jsonEncode([for (final entry in entries) entry.toJson()]))
        .ignore();
  }
}

final comparisonProvider = NotifierProvider<Comparison, List<Compared>>(Comparison.new);

/// Whether the listing [id] is in the comparison, for one button.
final isComparedProvider = Provider.family<bool, String>(
  (ref, id) => ref.watch(comparisonProvider).any((entry) => entry.id == id),
);

/// Where the comparison is, outside the tabs like a listing.
const comparisonLocation = '/comparer';
