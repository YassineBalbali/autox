import 'dart:convert';
import 'dart:io';

import 'package:autox/features/compare/compare_bar.dart';
import 'package:autox/features/compare/compare_button.dart';
import 'package:autox/features/compare/compare_screen.dart';
import 'package:autox/features/compare/comparison.dart';
import 'package:autox/features/compare/comparison_rows.dart';
import 'package:autox/features/search/recent_searches.dart' show sharedPreferencesProvider;
import 'package:autox_api/autox_api.dart' show PublicListingDetail, PublicListingSummary;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import '../../support/fake_http.dart';
import '../../support/listing_detail.dart';
import '../../support/listings.dart';
import '../../support/pump_app.dart';

PublicListingSummary _summary(String id) => PublicListingSummary.fromJson(listingJson(id: id));

PublicListingDetail _detail(String id, {int price = 2249000, String? critAir = 'TWO'}) =>
    PublicListingDetail.fromJson(detailJson(id: id, priceAmount: price, critAir: critAir));

String _stored(List<String> ids) =>
    jsonEncode([for (final id in ids) Compared(id: id, listing: _summary(id)).toJson()]);

const _gone = FakeResponse.json(404, {'status': 404, 'code': 'NOT_FOUND'});

void main() {
  test('the limit is the web’s, read from comparison.ts', () {
    final source = File('../frontend/src/app/shared/listing/comparison.ts').readAsStringSync();
    final match = RegExp(r'COMPARISON_LIMIT\s*=\s*(\d+)').firstMatch(source);
    expect(match, isNotNull, reason: 'comparison.ts no longer declares COMPARISON_LIMIT');
    expect(comparisonLimit, int.parse(match!.group(1)!));
  });

  group('the store', () {
    Future<ProviderContainer> store([Map<String, Object> stored = const {}]) async {
      final preferences = await testPreferences(stored);
      final container = ProviderContainer(overrides: [sharedPreferencesProvider.overrideWithValue(preferences)]);
      addTearDown(container.dispose);
      return container;
    }

    test('adds in order, refuses a fifth, removes and empties', () async {
      final container = await store();
      final comparison = container.read(comparisonProvider.notifier);
      for (final id in ['a', 'b', 'c', 'd']) {
        expect(comparison.toggle(_summary(id)), isTrue);
      }
      expect(comparison.toggle(_summary('e')), isFalse);
      expect(container.read(comparisonProvider).map((entry) => entry.id), ['a', 'b', 'c', 'd']);

      comparison.toggle(_summary('b'));
      expect(container.read(isComparedProvider('b')), isFalse);
      comparison.clear();
      expect(container.read(comparisonProvider), isEmpty);
    });

    test('reads what is stored defensively, and no more than the limit', () async {
      final container = await store({
        comparisonKey: jsonEncode([
          {'id': 'a'},
          'b',
          null,
          {'id': 'a'},
          {'id': 'c'},
          {'id': 'd'},
          {'id': 'e'},
          {'id': 'f'},
        ]),
      });

      expect(container.read(comparisonProvider).map((entry) => entry.id), ['a', 'c', 'd', 'e']);
    });
  });

  group('the rows', () {
    test('the best of each row, where they differ, and an unavailable listing as dashes', () {
      final rows = comparisonRows([
        (id: 'a', detail: _detail('a'), minorUnit: 2),
        (id: 'b', detail: _detail('b', price: 1990000, critAir: 'ONE'), minorUnit: 2),
        (id: 'gone', detail: null, minorUnit: 2),
      ]);
      ComparedRow row(String key) => rows.firstWhere((row) => row.key == key);

      expect(row('price').cells.map((cell) => cell.best), [false, true, false]);
      expect(row('critAir').cells.map((cell) => cell.best), [false, true, false]);
      expect(row('price').cells.last.text, '—');
      expect(row('price').differs, isTrue);
      expect(row('fuel').differs, isFalse);
      expect(row('fuel').cells.any((cell) => cell.best), isFalse);
    });

    test('the monthly estimate is the web’s: 15 000 € over 48 months at 5,9 %', () {
      expect(monthlyEstimate(_detail('a', price: 1500000)), 35159);
    });
  });

  group('the screens', () {
    FakeHttp http() => FakeHttp({
      '/api/v1/reference/makes': const FakeResponse.json(200, makesJson),
      '/api/v1/listings/count': const FakeResponse.json(200, {'count': 1, 'capped': false}),
      '/api/v1/listings': FakeResponse.json(200, pageJson([listingJson(id: 'l1')])),
      '/api/v1/listings/l1': FakeResponse.json(200, detailJson()),
      '/api/v1/listings/l2': FakeResponse.json(200, detailJson(id: 'l2', priceAmount: 1990000)),
      '/api/v1/listings/gone': _gone,
    });

    testWidgets('« Comparer » on a result: a toggle named after it, and the bar above the tabs', (tester) async {
      final semantics = tester.ensureSemantics();
      await pumpApp(tester, http(), location: '/recherche/resultats');
      await tester.pumpAndSettle();

      final chip = find.bySemanticsLabel('Comparer Peugeot 3008');
      expect(chip, findsOneWidget);
      expect(tester.getSize(find.byType(CompareChip)).height, greaterThanOrEqualTo(48));
      await tester.tap(find.byType(CompareChip));
      await tester.pump();
      expect(find.text('Ajoutée à la comparaison (1/4)'), findsOneWidget);
      expect(
        tester
            .getSemantics(find.bySemanticsLabel('Retirer Peugeot 3008 de la comparaison'))
            .flagsCollection
            .isToggled
            .toBoolOrNull(),
        isTrue,
      );

      await tester.pumpAndSettle();
      await tester.tap(find.descendant(of: find.byType(CompareBar), matching: find.text('Comparer (1)')));
      await tester.pumpAndSettle();
      expect(find.byType(CompareScreen), findsOneWidget);
      semantics.dispose();
    });

    testWidgets('the comparison: a column each, the best marked, an unavailable one said so', (tester) async {
      useTallScreen(tester);
      final semantics = tester.ensureSemantics();
      await pumpApp(
        tester,
        http(),
        location: comparisonLocation,
        stored: {
          comparisonKey: _stored(['l1', 'l2', 'gone']),
        },
      );
      await tester.pumpAndSettle();

      expect(find.text('3 annonces sur 4 au plus, gardées sur ce téléphone.'), findsOneWidget);
      expect(find.textContaining('Indisponible'), findsOneWidget);
      expect(find.bySemanticsLabel(RegExp(r'^Prix, Peugeot 3008 : 19.900.€, le meilleur$')), findsOneWidget);
      expect(find.textContaining('Un crédit vous engage'), findsOneWidget);

      await tester.tap(find.text('Seulement les différences'));
      await tester.pumpAndSettle();
      expect(find.bySemanticsLabel(RegExp(r'^Énergie,')), findsNothing);

      await tester.tap(find.bySemanticsLabel('Retirer Peugeot 3008 de la comparaison').first);
      await tester.pumpAndSettle();
      expect(find.text('2 annonces sur 4 au plus, gardées sur ce téléphone.'), findsOneWidget);
      semantics.dispose();
    });

    testWidgets('empty: says how to add one', (tester) async {
      await pumpApp(tester, http(), location: comparisonLocation);
      await tester.pumpAndSettle();

      expect(find.text('Rien à comparer pour l’instant'), findsOneWidget);
    });
  });
}
