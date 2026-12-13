import 'dart:convert';

import 'package:autox/core/auth/auth_state.dart';
import 'package:autox/core/auth/token_store.dart';
import 'package:autox/features/account/account_locations.dart';
import 'package:autox/features/account/decisions_screen.dart';
import 'package:autox_api/autox_api.dart' show Restriction, StatementOfReasons;
import 'package:flutter_test/flutter_test.dart';
import 'package:intl/date_symbol_data_local.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fake_auth.dart';
import '../../support/fake_http.dart';
import '../../support/pump_app.dart';

const _statement = {
  'id': 's1',
  'restriction': 'LISTING_REMOVED',
  'subjectId': 'l1',
  'subjectLabel': 'Peugeot 208 1.2 PureTech',
  'summary': 'Votre annonce « Peugeot 208 1.2 PureTech » a été retirée du site.',
  'reasonCode': 'SUSPECTED_FRAUD',
  'reasonLabel': 'Suspicion de fraude',
  'facts': 'Le paiement est demandé par mandat.',
  'trigger': 'Un signalement reçu le 2 décembre 2026. La décision a été prise par une personne.',
  'ground': 'CONTRACTUAL',
  'rule': 'Article 4 des conditions d’utilisation : les annonces frauduleuses sont interdites.',
  'source': 'USER_NOTICE',
  'automatedDetection': false,
  'automatedDecision': false,
  'decidedAt': '2026-12-03T10:00:00Z',
  'contestableUntil': '2027-06-03T10:00:00Z',
};

void main() {
  late FakeAccountApi api;
  late FakeHttp http;

  setUpAll(() => initializeDateFormatting('fr_FR'));

  setUp(() {
    api = FakeAccountApi();
    http = api.http();
  });

  group('the words', () {
    test('every restriction has a title, from the shared labels', () {
      for (final restriction in Restriction.values.where((r) => r != Restriction.unknownDefaultOpenApi)) {
        expect(decisionTitle(restriction), isNot('Décision de modération'), reason: restriction.name);
      }
      expect(decisionTitle(Restriction.LISTING_REMOVED), 'Annonce retirée');
      expect(decisionTitle(null), 'Décision de modération');
    });

    test('a decision can be contested within its 6 months, unless it was reversed', () {
      final until = DateTime.utc(2027, 6, 3);
      final decision = StatementOfReasons(contestableUntil: until);
      expect(contestable(decision, DateTime.utc(2027, 6, 2)), isTrue);
      expect(contestable(decision, DateTime.utc(2027, 6, 4)), isFalse);
      expect(
        contestable(
          StatementOfReasons(contestableUntil: until, reversedAt: DateTime.utc(2026, 12, 5)),
          DateTime.utc(2026, 12, 6),
        ),
        isFalse,
      );
    });
  });

  test('signed out, the decisions ask to sign in and come back', () {
    expect(
      accountRedirect(const SignedOut(), Uri.parse('/compte/decisions/s1')),
      AccountLocations.signInFor('/compte/decisions/s1'),
    );
  });

  testWidgets('from the account to the list, then to one decision and its five parts', (tester) async {
    http.handlers['/api/v1/me/decisions'] = (_) => const FakeResponse.json(200, [_statement]);
    http.handlers['/api/v1/me/decisions/s1'] = (_) => const FakeResponse.json(200, _statement);
    await pumpApp(tester, http, location: '/compte', tokens: MemoryTokenStore('refresh-stored'));
    await tester.pumpAndSettle();

    await tester.scrollUntilVisible(find.text('Décisions de modération'), 200);
    await tester.tap(find.text('Décisions de modération'));
    await tester.pumpAndSettle();

    expect(find.text('Annonce retirée'), findsOneWidget);
    expect(find.text('Peugeot 208 1.2 PureTech'), findsOneWidget);
    expect(find.text('Suspicion de fraude · 3 décembre 2026'), findsOneWidget);

    await tester.tap(find.text('Annonce retirée'));
    await tester.pumpAndSettle();

    expect(find.text('Décision du 3 décembre 2026'), findsOneWidget);
    for (final part in [
      'Ce que nous avons fait',
      'Pourquoi',
      'Ce qui a conduit à cette décision',
      'La règle appliquée',
      'Contester la décision',
    ]) {
      expect(find.text(part), findsOneWidget, reason: part);
    }
    expect(find.text(_statement['summary']! as String), findsOneWidget);
    expect(find.text('Motif : Suspicion de fraude.\n\nLe paiement est demandé par mandat.'), findsOneWidget);
    expect(find.textContaining('article 21'), findsOneWidget);
  });

  testWidgets('says so when no decision concerns the person', (tester) async {
    http.handlers['/api/v1/me/decisions'] = (_) => const FakeResponse.json(200, <Object>[]);
    await pumpApp(tester, http, location: '/compte/decisions', tokens: MemoryTokenStore('refresh-stored'));
    await tester.pumpAndSettle();

    expect(find.text('Aucune décision de modération ne vous concerne.'), findsOneWidget);
  });

  testWidgets('a reversed decision says so, and that there is nothing to contest', (tester) async {
    http.handlers['/api/v1/me/decisions/s1'] = (_) =>
        const FakeResponse.json(200, {..._statement, 'reversedAt': '2026-12-05T09:00:00Z'});
    await pumpApp(tester, http, location: '/compte/decisions/s1', tokens: MemoryTokenStore('refresh-stored'));
    await tester.pumpAndSettle();

    expect(find.text('Cette décision a été annulée le 5 décembre 2026.'), findsOneWidget);
    expect(find.textContaining('il n’y a rien à contester'), findsOneWidget);
  });

  testWidgets('a failure is said in words, with a way to try again', (tester) async {
    http.handlers['/api/v1/me/decisions'] = (_) => const FakeResponse.json(503, {'status': 503});
    await pumpApp(tester, http, location: '/compte/decisions', tokens: MemoryTokenStore('refresh-stored'));
    await tester.pumpAndSettle();

    expect(find.widgetWithText(OutlinedButton, 'Réessayer'), findsOneWidget);
  });

  testWidgets('contests through the form, then shows the appeal as under review', (tester) async {
    http.handlers['/api/v1/me/decisions/s1'] = (_) => const FakeResponse.json(200, _statement);
    http.handlers['/api/v1/me/decisions/s1/appeal'] = (_) =>
        const FakeResponse.json(200, {'status': 'PENDING', 'submittedAt': '2026-12-04T08:00:00Z'});
    await pumpApp(tester, http, location: '/compte/decisions/s1', tokens: MemoryTokenStore('refresh-stored'));
    await tester.pumpAndSettle();

    final send = find.widgetWithText(FilledButton, 'Contester');
    await tester.ensureVisible(send);
    await tester.pumpAndSettle();
    expect(tester.widget<FilledButton>(send).onPressed, isNull);
    await tester.enterText(find.byKey(const Key('appeal-text')), 'La voiture a de la grêle, d’où le prix.');
    await tester.pump();
    expect(tester.widget<FilledButton>(send).onPressed, isNotNull);
    await tester.tap(send);
    await tester.pumpAndSettle();

    final call = http.to('/api/v1/me/decisions/s1/appeal').single;
    expect(call.method, 'POST');
    expect(jsonDecode(call.data as String), {'text': 'La voiture a de la grêle, d’où le prix.'});
    expect(find.byKey(const Key('appeal-text')), findsNothing);
    expect(find.text('En cours d’examen'), findsOneWidget);
    expect(find.text('Contestation envoyée le 4 décembre 2026'), findsOneWidget);
  });

  testWidgets('a decided appeal shows the answer and its reasons, with no form', (tester) async {
    http.handlers['/api/v1/me/decisions/s1'] = (_) => const FakeResponse.json(200, {
      ..._statement,
      'appeal': {
        'status': 'UPHELD',
        'submittedAt': '2026-12-04T08:00:00Z',
        'decidedAt': '2026-12-06T09:00:00Z',
        'reasons': 'Le paiement par mandat est interdit.',
      },
    });
    await pumpApp(tester, http, location: '/compte/decisions/s1', tokens: MemoryTokenStore('refresh-stored'));
    await tester.pumpAndSettle();

    expect(find.byKey(const Key('appeal-text')), findsNothing);
    expect(find.text('Décision maintenue'), findsOneWidget);
    expect(find.text('Décidé le 6 décembre 2026.'), findsOneWidget);
    expect(find.text('Le paiement par mandat est interdit.'), findsOneWidget);
  });
}
