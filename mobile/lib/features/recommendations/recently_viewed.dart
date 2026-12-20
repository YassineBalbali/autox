import 'dart:convert';

import 'package:autox_api/autox_api.dart' show PublicListingSummary;
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../search/recent_searches.dart' show sharedPreferencesProvider;

/// The storage key, the web's (`autox.recent.viewed`), though the two never share storage.
const recentlyViewedKey = 'autox.recent.viewed';

/// How many listings are remembered: the last 20 opened (docs/features-plan.md, 6.1), as on the web.
const recentlyViewedLimit = 20;

/// One listing opened: when, and the card as it was then, to show « Vus récemment » at once.
class RecentlyViewedEntry {
  const RecentlyViewedEntry({required this.id, required this.viewedAt, required this.listing});

  final String id;
  final DateTime viewedAt;
  final PublicListingSummary listing;

  Map<String, Object?> toJson() => {
    'id': id,
    'viewedAt': viewedAt.toUtc().toIso8601String(),
    'listing': listing.toJson(),
  };

  /// Null for anything that is not an entry this code wrote.
  static RecentlyViewedEntry? fromJson(Object? json) {
    if (json is! Map) {
      return null;
    }
    final id = json['id'];
    final viewedAt = json['viewedAt'] is String ? DateTime.tryParse(json['viewedAt'] as String) : null;
    final listing = json['listing'];
    if (id is! String || id.isEmpty || viewedAt == null || listing is! Map) {
      return null;
    }
    try {
      return RecentlyViewedEntry(
        id: id,
        viewedAt: viewedAt,
        listing: PublicListingSummary.fromJson(listing.cast<String, dynamic>()),
      );
    } on Object {
      return null;
    }
  }
}

/// « Vus récemment »: the last [recentlyViewedLimit] listings opened on this phone, most recent
/// first — the web's `RecentlyViewed`. On the phone only: nothing is sent, except as the ids
/// « Pour vous » asks with, which the server does not keep. « Effacer l'historique » forgets them.
class RecentlyViewed extends Notifier<List<RecentlyViewedEntry>> {
  @override
  List<RecentlyViewedEntry> build() => _read();

  List<String> get ids => [for (final entry in state) entry.id];

  /// A listing's page was opened: it goes to the front.
  void record(PublicListingSummary listing, {DateTime? now}) {
    final id = listing.id;
    if (id == null || id.isEmpty) {
      return;
    }
    final entry = RecentlyViewedEntry(id: id, viewedAt: now ?? DateTime.now(), listing: listing);
    _write([entry, ...state.where((kept) => kept.id != id)].take(recentlyViewedLimit).toList());
  }

  /// « Effacer l'historique ».
  void clear() {
    state = const [];
    ref.read(sharedPreferencesProvider).remove(recentlyViewedKey).ignore();
  }

  List<RecentlyViewedEntry> _read() {
    final raw = ref.read(sharedPreferencesProvider).getString(recentlyViewedKey);
    if (raw == null) {
      return const [];
    }
    try {
      final parsed = jsonDecode(raw);
      if (parsed is! List) {
        return const [];
      }
      final seen = <String>{};
      final entries = [
        for (final item in parsed.map(RecentlyViewedEntry.fromJson))
          if (item != null && seen.add(item.id)) item,
      ]..sort((a, b) => b.viewedAt.compareTo(a.viewedAt));
      return List.unmodifiable(entries.take(recentlyViewedLimit));
    } on FormatException {
      return const [];
    }
  }

  void _write(List<RecentlyViewedEntry> entries) {
    state = List.unmodifiable(entries);
    ref
        .read(sharedPreferencesProvider)
        .setString(recentlyViewedKey, jsonEncode([for (final entry in entries) entry.toJson()]))
        .ignore();
  }
}

final recentlyViewedProvider = NotifierProvider<RecentlyViewed, List<RecentlyViewedEntry>>(RecentlyViewed.new);
