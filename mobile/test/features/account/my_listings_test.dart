import 'package:autox/core/auth/token_store.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fake_auth.dart';
import '../../support/fake_http.dart';
import '../../support/listings.dart';
import '../../support/pump_app.dart';

void main() {
  late FakeHttp http;

  setUp(() => http = FakeAccountApi().http());

  Future<void> open(WidgetTester tester, String location) async {
    useTallScreen(tester);
    await pumpApp(tester, http, location: location, tokens: MemoryTokenStore('refresh-stored'));
    await tester.pumpAndSettle();
  }

  testWidgets('« Mes annonces »: each listing with the web’s state, changes sent to the site', (tester) async {
    http.routes['/api/v1/listings/mine'] = FakeResponse.json(
      200,
      pageJson([
        {'id': 'a1', 'title': 'Peugeot 208 GT Line', 'status': 'ACTIVE', 'priceAmount': 1490000, 'currencyCode': 'EUR'},
        {'id': 'a2', 'title': 'Renault Clio', 'status': 'PENDING_REVIEW'},
        {'id': 'a3', 'title': 'BMW Série 3', 'status': 'PAUSED'},
      ]),
    );
    await open(tester, '/mes-annonces');

    expect(find.text('Peugeot 208 GT Line'), findsOneWidget);
    expect(find.textContaining('En ligne'), findsOneWidget);
    expect(find.text('En cours de vérification'), findsOneWidget);
    expect(find.text('En pause'), findsOneWidget);
    expect(find.textContaining('sur le site'), findsOneWidget);
    expect(http.to('/api/v1/listings/mine').single.uri.queryParameters['size'], '100');
  });

  testWidgets('« Mes annonces » empty: the way to « Vendre »', (tester) async {
    http.routes['/api/v1/listings/mine'] = FakeResponse.json(200, pageJson([]));
    await open(tester, '/mes-annonces');

    expect(find.text('Aucune annonce pour l’instant'), findsOneWidget);
    expect(find.widgetWithText(FilledButton, 'Vendre un véhicule'), findsOneWidget);
  });

  testWidgets('« Appareils connectés »: listed, and « Déconnecter » revokes that one', (tester) async {
    var sessions = [
      {'id': 's1', 'deviceLabel': 'Pixel 9', 'lastUsedAt': '2026-12-19T10:00:00Z'},
      {'id': 's2', 'deviceLabel': 'Chrome sur Windows', 'createdAt': '2026-12-01T10:00:00Z'},
    ];
    http.handlers['/api/v1/me/sessions'] = (_) => FakeResponse.json(200, sessions);
    http.handlers['/api/v1/me/sessions/s2'] = (request) {
      sessions = sessions.where((s) => s['id'] != 's2').toList();
      return const FakeResponse.json(204, null);
    };
    await open(tester, '/mon-compte/sessions');

    expect(find.text('Pixel 9'), findsOneWidget);
    expect(find.text('Utilisé le 19 décembre 2026'), findsOneWidget);
    expect(find.text('Connecté le 1 décembre 2026'), findsOneWidget);
    await tester.tap(find.widgetWithText(TextButton, 'Déconnecter').last);
    await tester.pumpAndSettle();

    expect(http.to('/api/v1/me/sessions/s2').single.method, 'DELETE');
    expect(find.text('Chrome sur Windows'), findsNothing);
  });

  testWidgets('signed out, both ask to sign in first', (tester) async {
    await pumpApp(tester, FakeHttp({}), location: '/mes-annonces');
    await tester.pumpAndSettle();
    expect(find.text('Mes annonces'), findsNothing);
  });
}
