import 'dart:convert';

import 'package:autox/features/favourites/favourites.dart';
import 'package:autox/features/listing/widgets/listing_card.dart';
import 'package:autox/features/recommendations/recently_viewed.dart';
import 'package:autox/features/recommendations/recommendations.dart';
import 'package:autox/features/search/recent_searches.dart' show sharedPreferencesProvider;
import 'package:autox_api/autox_api.dart' show PublicListingSummary;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fake_http.dart';
import '../../support/listing_detail.dart';
import '../../support/listings.dart';
import '../../support/pump_app.dart';

PublicListingSummary _summary(String id) =>
    PublicListingSummary(id: id, title: 'Annonce $id', priceAmount: 1200000, currencyCode: 'EUR');

Map<String, Object?> _pick(String id) => {
  'listing': listingJson(id: id, model: '208'),
  'becauseListingId': 'fav',
  'reason': 'Comme la Peugeot 208 que vous avez aimée',
};

Map<String, FakeResponse> _routes({bool on = true, int picks = 3}) => {
  '/api/v1/reference/makes': const FakeResponse.json(200, makesJson),
  '/api/v1/listings/count': const FakeResponse.json(200, {'count': 12480, 'capped': false}),
  '/api/v1/listings/recommendations/capabilities': FakeResponse.json(200, {'available': on}),
  '/api/v1/listings/recommendations': FakeResponse.json(200, {
    'listings': [for (var i = 0; i < picks; i++) _pick('r$i')],
  }),
  '/api/v1/listings/recommendations/clicks': const FakeResponse.json(204, null),
};

void main() {
  group('RecentlyViewed', () {
    Future<ProviderContainer> container([Map<String, Object> stored = const {}]) async {
      final preferences = await testPreferences(stored);
      final container = ProviderContainer(overrides: fakeApiOverrides(FakeHttp({}), preferences: preferences));
      addTearDown(container.dispose);
      return container;
    }

    test('most recent first, once each, the last 20 only, and remembered', () async {
      final c = await container();
      final viewed = c.read(recentlyViewedProvider.notifier);
      for (var i = 0; i < recentlyViewedLimit + 3; i++) {
        viewed.record(_summary('l$i'), now: DateTime.utc(2026, 12, 1, 10, i));
      }
      viewed.record(_summary('l5'), now: DateTime.utc(2026, 12, 2));

      final ids = c.read(recentlyViewedProvider.notifier).ids;
      expect(ids, hasLength(recentlyViewedLimit));
      expect(ids.first, 'l5');
      expect(ids.where((id) => id == 'l5'), hasLength(1));
      expect(ids, isNot(contains('l0')));

      final stored = c.read(sharedPreferencesProvider).getString(recentlyViewedKey);
      final again = await container({recentlyViewedKey: ?stored});
      expect(again.read(recentlyViewedProvider.notifier).ids, ids);
    });

    test('« Effacer l’historique » forgets them all; what cannot be read is ignored', () async {
      final c = await container({
        recentlyViewedKey: jsonEncode([
          {'id': 'a', 'viewedAt': '2026-12-01T10:00:00Z', 'listing': _summary('a').toJson()},
          {'id': 7},
          'x',
        ]),
      });
      expect(c.read(recentlyViewedProvider.notifier).ids, ['a']);
      c.read(recentlyViewedProvider.notifier).clear();
      expect(c.read(recentlyViewedProvider), isEmpty);
    });
  });

  group('« Pour vous »', () {
    Future<(ProviderContainer, FakeHttp)> container({bool on = true, int picks = 3}) async {
      final http = FakeHttp(_routes(on: on, picks: picks));
      final container = ProviderContainer(
        overrides: fakeApiOverrides(http, preferences: await testPreferences()),
        retry: (_, _) => null,
      );
      addTearDown(container.dispose);
      return (container, http);
    }

    test('asks with the favourites and the recent views, and keeps the reasons', () async {
      final (c, http) = await container();
      c.read(favouritesProvider.notifier).toggle(_summary('fav'));
      c.read(recentlyViewedProvider.notifier).record(_summary('seen'));

      final picks = await c.read(forYouProvider.future);

      final body = jsonDecode(http.to('/api/v1/listings/recommendations').single.data as String);
      expect(body, {
        'favourites': ['fav'],
        'viewed': ['seen'],
      });
      expect(picks.map((pick) => pick.reason).toSet(), {'Comme la Peugeot 208 que vous avez aimée'});
    });

    test('none under three, none with neither list, none while the server has it off', () async {
      var (c, http) = await container(picks: 2);
      c.read(favouritesProvider.notifier).toggle(_summary('fav'));
      expect(await c.read(forYouProvider.future), isEmpty);

      (c, http) = await container();
      expect(await c.read(forYouProvider.future), isEmpty);
      expect(http.to('/api/v1/listings/recommendations'), isEmpty);

      (c, http) = await container(on: false);
      c.read(favouritesProvider.notifier).toggle(_summary('fav'));
      expect(await c.read(forYouProvider.future), isEmpty);
      expect(http.to('/api/v1/listings/recommendations'), isEmpty);
    });
  });

  testWidgets(
    'the Rechercher home: « Pour vous » with its reasons, counted when opened; « Vus récemment » and its clearing',
    (tester) async {
      useTallScreen(tester);
      final http = FakeHttp({
        ..._routes(),
        '/api/v1/listings/r0': FakeResponse.json(200, detailJson(id: 'r0')),
        '/api/v1/listings/r0/similar': const FakeResponse.json(200, []),
        '/api/v1/reference/features': const FakeResponse.json(200, []),
      });
      final seen = jsonEncode([
        {'id': 'seen', 'viewedAt': '2026-10-20T10:00:00Z', 'listing': _summary('seen').toJson()},
      ]);
      await pumpApp(tester, http, stored: {recentlyViewedKey: seen});
      await tester.pumpAndSettle();

      expect(find.text('Pour vous'), findsOneWidget);
      expect(find.text('Comme la Peugeot 208 que vous avez aimée'), findsNWidgets(3));
      expect(find.text('Vus récemment'), findsOneWidget);

      await tester.tap(
        find.descendant(of: find.byKey(const ValueKey('for-you')), matching: find.byType(ListingCard)).first,
      );
      await tester.pumpAndSettle();
      final click = jsonDecode(http.to('/api/v1/listings/recommendations/clicks').single.data as String);
      expect(click, {'surface': 'FOR_YOU'});

      await tester.tap(find.byTooltip('Retour'));
      await tester.pumpAndSettle();
      expect(
        find.descendant(of: find.byKey(const ValueKey('recently-viewed')), matching: find.byType(ListingCard)),
        findsNWidgets(2),
        reason: 'the listing just opened joined « Vus récemment »',
      );
      await tester.tap(find.byKey(const ValueKey('clear-history')));
      await tester.pumpAndSettle();
      expect(find.text('Vus récemment'), findsNothing);
    },
  );
}
