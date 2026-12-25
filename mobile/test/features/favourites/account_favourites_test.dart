import 'dart:convert';

import 'package:autox/core/auth/session.dart';
import 'package:autox/features/favourites/account_favourites.dart';
import 'package:autox/features/favourites/favourites.dart';
import 'package:autox/features/search/recent_searches.dart' show sharedPreferencesProvider;
import 'package:autox_api/autox_api.dart' show LeasingView, PublicListingSummary;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import '../../support/fake_auth.dart';
import '../../support/fake_http.dart';

PublicListingSummary _summary(String id, int price) =>
    PublicListingSummary(id: id, title: 'Annonce $id', priceAmount: price, currencyCode: 'EUR');

void main() {
  late FakeAccountApi api;
  late FakeHttp http;
  late Map<String, Object?> settings;

  setUp(() {
    api = FakeAccountApi();
    http = api.http();
    settings = {'messagesPush': true, 'priceDropPush': true, 'priceDropEmail': false};
    http.routes['/api/v1/favourites/capabilities'] = const FakeResponse.json(200, {'available': true, 'limit': 200});
    http.routes['/api/v1/me/favourites'] = const FakeResponse.json(200, [
      {'listingId': 'a', 'savedAt': '2026-11-20T10:00:00Z', 'savedPriceAmount': 1600000, 'savedCurrencyCode': 'EUR'},
    ]);
    http.routes['/api/v1/me/favourites/merge'] = const FakeResponse.json(200, [
      {'listingId': 'c', 'savedAt': '2026-12-03T10:00:00Z', 'savedPriceAmount': 900000, 'savedCurrencyCode': 'EUR'},
      {'listingId': 'b', 'savedAt': '2026-12-02T10:00:00Z', 'savedPriceAmount': 1000000, 'savedCurrencyCode': 'EUR'},
      {'listingId': 'a', 'savedAt': '2026-11-20T10:00:00Z', 'savedPriceAmount': 1600000, 'savedCurrencyCode': 'EUR'},
    ]);
    http.routes['/api/v1/me/favourites/x'] = const FakeResponse.json(200, {
      'listingId': 'x',
      'savedAt': '2026-12-04T10:00:00Z',
      'savedPriceAmount': 1,
      'savedCurrencyCode': 'EUR',
    });
    http.handlers['/api/v1/me/notifications'] = (request) {
      if (request.method == 'PUT') {
        final body = request.data is String ? jsonDecode(request.data as String) : request.data;
        settings = {...settings, ...(body as Map).cast<String, Object?>()};
      }
      return FakeResponse.json(200, settings);
    };
  });

  Future<ProviderContainer> container({Map<String, Object> stored = const {}}) async {
    final preferences = await testPreferences(stored);
    final container = ProviderContainer(
      overrides: fakeApiOverrides(http, preferences: preferences),
      retry: (_, _) => null,
    );
    addTearDown(container.dispose);
    container.read(accountFavouritesProvider);
    return container;
  }

  Future<void> signIn(ProviderContainer container) async {
    await container.read(sessionProvider.notifier).login(email: 'jean@exemple.fr', password: 'secret-123');
    await pumpEventQueue();
  }

  test('at sign-in the phone’s favourites join the account’s, which become the phone’s, with one line', () async {
    final c = await container();
    final favourites = c.read(favouritesProvider.notifier);
    favourites.toggle(_summary('a', 1500000), now: DateTime.utc(2026, 12, 1, 10));
    favourites.toggle(_summary('b', 1000000), now: DateTime.utc(2026, 12, 2, 10));
    expect(http.to('/api/v1/me/favourites/a'), isEmpty, reason: 'signed out, nothing is sent');

    await signIn(c);

    final merge = jsonDecode(http.to('/api/v1/me/favourites/merge').single.data as String) as Map;
    expect(merge['items'], [
      {
        'listingId': 'b',
        'savedAt': '2026-12-02T10:00:00.000Z',
        'savedPriceAmount': 1000000,
        'savedCurrencyCode': 'EUR',
      },
      {
        'listingId': 'a',
        'savedAt': '2026-12-01T10:00:00.000Z',
        'savedPriceAmount': 1500000,
        'savedCurrencyCode': 'EUR',
      },
    ]);
    final entries = c.read(favouritesProvider);
    expect(entries.map((f) => f.id), ['c', 'b', 'a']);
    expect(entries.last.listing.title, 'Annonce a', reason: 'what the phone kept of a listing stays');
    expect(entries.first.listing.priceAmount, 900000, reason: 'one saved elsewhere starts with the account’s price');
    final state = c.read(accountFavouritesProvider);
    expect(state.synced, isTrue);
    expect(state.notice, 'Le favori de ce téléphone a rejoint votre compte.');
  });

  test('then each heart follows to the account, and the e-mail switch is saved', () async {
    final c = await container();
    await signIn(c);
    c.read(favouritesProvider.notifier).toggle(_summary('x', 100));
    await pumpEventQueue();
    expect(http.to('/api/v1/me/favourites/x').single.method, 'PUT');
    c.read(favouritesProvider.notifier).remove('x');
    await pumpEventQueue();
    expect(http.to('/api/v1/me/favourites/x').last.method, 'DELETE');

    expect(c.read(accountFavouritesProvider).priceDropEmail, isFalse);
    await c.read(accountFavouritesProvider.notifier).setPriceDropEmail(true);
    expect(settings['priceDropEmail'], isTrue);
    expect(c.read(accountFavouritesProvider).priceDropEmail, isTrue);
  });

  test('nothing while the server keeps favourites on devices only', () async {
    http.routes['/api/v1/favourites/capabilities'] = const FakeResponse.json(200, {'available': false, 'limit': 200});
    final c = await container();
    await signIn(c);
    expect(http.to('/api/v1/me/favourites/merge'), isEmpty);
    expect(c.read(accountFavouritesProvider).notice, isNull);
  });

  group('two accounts on one phone', () {
    List<Object?> mergedIds(int call) {
      final body = jsonDecode(http.to('/api/v1/me/favourites/merge')[call].data as String) as Map;
      return [for (final item in body['items'] as List) (item as Map)['listingId']];
    }

    Future<void> signOut(ProviderContainer container) async {
      await container.read(sessionProvider.notifier).logout();
      await pumpEventQueue();
    }

    test('sign out of A, sign in as B: B is not given A’s favourites, and the phone keeps none', () async {
      final c = await container();
      await signIn(c);
      c.read(favouritesProvider.notifier).toggle(_summary('x', 100));
      await pumpEventQueue();
      expect(c.read(favouritesProvider).map((f) => f.id), contains('x'));

      await signOut(c);
      expect(c.read(favouritesProvider), isEmpty, reason: 'the list was A’s, and A keeps it');
      expect(c.read(sharedPreferencesProvider).getString(favouritesKey), isNull);

      api.userId = 'u2';
      await signIn(c);
      expect(mergedIds(1), isEmpty);
    });

    test('a favourite saved after A signed out is the one B’s account receives', () async {
      final c = await container();
      await signIn(c);
      await signOut(c);
      c.read(favouritesProvider.notifier).toggle(_summary('g', 100));

      api.userId = 'u2';
      await signIn(c);
      expect(mergedIds(1), ['g']);
    });

    test('when A’s list never became the account’s, B still gets only the favourites nobody owned', () async {
      http.routes['/api/v1/me/favourites/merge'] = const FakeResponse.json(503, {'status': 503});
      final c = await container();
      final favourites = c.read(favouritesProvider.notifier);
      favourites.toggle(_summary('g', 100), now: DateTime.utc(2026, 12, 1));
      await signIn(c);
      expect(c.read(accountFavouritesProvider).synced, isFalse);
      favourites.toggle(_summary('a1', 100), now: DateTime.utc(2026, 12, 2));
      final stored = jsonDecode(c.read(sharedPreferencesProvider).getString(favouritesKey)!) as List;
      expect([for (final entry in stored) (entry as Map)['owner']], ['u1', null]);

      await signOut(c);
      expect(c.read(favouritesProvider).map((f) => f.id), ['a1', 'g'], reason: 'not cleared: never on the account');

      http.routes['/api/v1/me/favourites/merge'] = const FakeResponse.json(200, []);
      api.userId = 'u2';
      await signIn(c);
      expect(mergedIds(1), ['g']);
    });

    test('an entry stored before favourites had owners is never merged: it may be an earlier account’s', () async {
      final c = await container(
        stored: {
          favouritesKey: jsonEncode([
            {'id': 'old', 'savedAt': '2026-11-01T10:00:00Z', 'listing': _summary('old', 100).toJson()},
          ]),
        },
      );
      expect(c.read(favouritesProvider).single.owner, Favourite.unknownOwner);

      api.userId = 'u2';
      await signIn(c);
      expect(mergedIds(0), isEmpty);
    });

    test('A signing in again still gets the favourites A saved while the merge was failing', () async {
      http.routes['/api/v1/me/favourites/merge'] = const FakeResponse.json(503, {'status': 503});
      final c = await container();
      await signIn(c);
      c.read(favouritesProvider.notifier).toggle(_summary('a1', 100));
      await signOut(c);

      http.routes['/api/v1/me/favourites/merge'] = const FakeResponse.json(200, []);
      await signIn(c);
      expect(mergedIds(1), ['a1']);
    });
  });

  group('« Prix en baisse »', () {
    test('at least 2 % and at least 100 €', () {
      expect(priceDrop(_summary('a', 1500000), _summary('a', 1390000)), (was: 1500000, now: 1390000));
      expect(priceDrop(_summary('a', 1500000), _summary('a', 1480000)), isNull, reason: '−200 €, 1.3 %');
      expect(priceDrop(_summary('a', 300000), _summary('a', 292000)), isNull, reason: '−80 €, 2.7 %');
      expect(priceDrop(_summary('a', 300000), _summary('a', 290000)), isNotNull);
    });

    test('never for a lease', () {
      final lease = PublicListingSummary(
        id: 'l',
        priceAmount: 3000000,
        currencyCode: 'EUR',
        leasing: LeasingView(monthlyPayment: 29900),
      );
      expect(priceDrop(lease, _summary('l', 2000000)), isNull);
    });
  });
}
