import 'dart:async';

import 'package:autox/features/assistant/assistant_screen.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../../support/fake_assistant.dart';
import '../../support/fake_http.dart';
import '../../support/listing_detail.dart';
import '../../support/listings.dart';
import '../../support/pump_app.dart';

/// Assistant AutoX in the app, against a mocked API (nothing calls Groq): where it is offered, the
/// round trip and its state, the conversation in memory only, a busy minute, a spent quota, a slow
/// answer, a conversation over, and what TalkBack hears.

const _composerName = 'Votre message à l’assistant';
Finder _composer() => find.widgetWithText(TextField, _composerName);
Finder _send() => find.byTooltip('Envoyer');
const _retrying = ValueKey('assistant-retrying');

Map<String, FakeResponse> _routes() => {
  '/api/v1/reference/makes': const FakeResponse.json(200, makesJson),
  '/api/v1/listings/count': const FakeResponse.json(200, {'count': 12480, 'capped': false}),
  '/api/v1/listings/l1': FakeResponse.json(200, detailJson()),
  '/api/v1/listings/l1/similar': const FakeResponse.json(200, <Object>[]),
  '/api/v1/listings/l2': FakeResponse.json(200, {
    ...detailJson(id: 'l2'),
    'vehicle': {...detailJson()['vehicle']! as Map<String, Object?>, 'make': 'Renault', 'model': 'Clio'},
  }),
  '/api/v1/listings/l2/similar': const FakeResponse.json(200, <Object>[]),
  '/api/v1/reference/features': const FakeResponse.json(200, featuresJson),
};

void main() {
  late FakeAssistant assistant;
  late FakeHttp http;
  late List<Uri> opened;

  setUp(() {
    assistant = FakeAssistant();
    http = FakeHttp(_routes(), handlers: assistant.handlers);
    opened = [];
  });

  Future<void> open(WidgetTester tester, {String location = assistantLocation}) async {
    useTallScreen(tester);
    await pumpApp(tester, http, location: location, opened: opened);
    await tester.pumpAndSettle();
  }

  Future<void> ask(WidgetTester tester, String text, {bool settle = true}) async {
    await tester.enterText(_composer(), text);
    await tester.pump();
    await tester.tap(_send());
    if (settle) {
      await tester.pumpAndSettle();
    } else {
      await tester.pump();
      await tester.pump();
    }
  }

  IconButton sendButton(WidgetTester tester) =>
      tester.widget<IconButton>(find.ancestor(of: find.byTooltip('Envoyer'), matching: find.byType(IconButton)).first);

  group('where it is offered', () {
    for (final (name, body) in [
      ('off (DISABLED)', capabilities(available: false, reason: 'DISABLED')),
      ('spent for the day (BUSY)', capabilities(available: false, reason: 'BUSY')),
      ('no answer (404)', null),
    ]) {
      testWidgets('nothing on the Rechercher home nor on a listing when the server says $name', (tester) async {
        assistant.capabilitiesBody = body;
        await open(tester, location: '/recherche');
        expect(find.text('Décrivez ce que vous cherchez à l’assistant'), findsNothing);

        await open(tester, location: '/annonces/l1');
        expect(find.text('Une question sur cette annonce ?'), findsNothing);
      });
    }

    testWidgets('a card on the Rechercher home opens the assistant, its notice first', (tester) async {
      await open(tester, location: '/recherche');
      await tester.tap(find.text('Décrivez ce que vous cherchez à l’assistant'));
      await tester.pumpAndSettle();

      expect(find.byType(AssistantScreen), findsOneWidget);
      expect(find.text('Assistant AutoX'), findsOneWidget);
      expect(find.text('Assistant automatique (IA)'), findsOneWidget);
      expect(find.textContaining('il peut se tromper', findRichText: true), findsOneWidget);
      // No suggestions: they are about a listing.
      expect(find.text('Expliquer ce prix'), findsNothing);
    });

    testWidgets('« En savoir plus » opens the privacy page’s assistant section on the site', (tester) async {
      await open(tester);
      await tester.tapOnText(find.textRange.ofSubstring('En savoir plus'));
      await tester.pumpAndSettle();
      expect(opened, [Uri.parse('http://api.test-site/confidentialite#assistant')]);
    });

    testWidgets('from a listing: the row opens it with three suggestions, and the listing is the context', (
      tester,
    ) async {
      assistant.answer([blocks['FINANCING']!]);
      await open(tester, location: '/annonces/l1');
      await tester.tap(find.text('Une question sur cette annonce ?'));
      await tester.pumpAndSettle();

      // Above the composer, outside the thread: which listing, and its three questions.
      final context = find.byKey(const ValueKey('assistant-listing-context'));
      expect(find.descendant(of: context, matching: find.text('À propos de : Peugeot 3008')), findsOneWidget);
      expect(find.descendant(of: find.byType(SingleChildScrollView).first, matching: context), findsNothing);
      for (final suggestion in ['Expliquer ce prix', 'Simuler un financement', 'Annonces similaires']) {
        expect(find.descendant(of: context, matching: find.widgetWithText(OutlinedButton, suggestion)), findsOneWidget);
      }
      await tester.tap(find.widgetWithText(OutlinedButton, 'Simuler un financement'));
      await tester.pumpAndSettle();

      expect(assistant.sent.single, {
        'message': 'Simuler un financement',
        'context': {'listingId': 'l1'},
      });
      expect(find.text('Simulation de financement'), findsOneWidget);
      // Used once sent; the listing stays the context.
      expect(find.text('Expliquer ce prix'), findsNothing);
      expect(find.text('À propos de : Peugeot 3008'), findsOneWidget);
    });

    testWidgets('from another listing, a conversation under way: the history kept, that listing in context, its '
        'suggestions', (tester) async {
      assistant
        ..answer([blocks['LISTING_FACTS']!])
        ..answer([blocks['FINANCING']!]);
      await open(tester, location: '/annonces/l1');
      await tester.tap(find.text('Une question sur cette annonce ?'));
      await tester.pumpAndSettle();
      await tester.tap(find.widgetWithText(OutlinedButton, 'Expliquer ce prix'));
      await tester.pumpAndSettle();
      await tester.tap(find.byType(BackButton));
      await tester.pumpAndSettle();

      GoRouter.of(tester.element(find.text('Une question sur cette annonce ?'))).go('/annonces/l2');
      await tester.pumpAndSettle();
      await tester.tap(find.text('Une question sur cette annonce ?'));
      await tester.pumpAndSettle();

      // The earlier exchange, about the 3008, is still there.
      expect(find.text('L’annonce'), findsOneWidget);
      expect(
        find.descendant(of: find.byType(SingleChildScrollView).first, matching: find.text('Expliquer ce prix')),
        findsOneWidget,
      );
      expect(find.text('À propos de : Renault Clio'), findsOneWidget);
      expect(find.text('À propos de : Peugeot 3008'), findsNothing);
      await tester.tap(find.widgetWithText(OutlinedButton, 'Simuler un financement'));
      await tester.pumpAndSettle();

      // The new listing is the turn's context; the server makes it the focus.
      expect(assistant.sent.last, {
        'message': 'Simuler un financement',
        'state': serverState(1),
        'context': {'listingId': 'l2'},
      });
    });

    testWidgets('names « cette annonce » until the listing is read', (tester) async {
      http = FakeHttp({
        ..._routes(),
        '/api/v1/listings/l3': const FakeResponse.json(404, {'status': 404}),
      }, handlers: assistant.handlers);
      await open(tester, location: assistantAboutListing('l3'));
      expect(find.text('À propos de cette annonce'), findsOneWidget);
      expect(find.widgetWithText(OutlinedButton, 'Expliquer ce prix'), findsOneWidget);
    });
  });

  group('the conversation', () {
    testWidgets('sends the state back exactly as the server returned it, focus and newer fields included', (
      tester,
    ) async {
      assistant
        ..answer([blocks['LISTINGS']!])
        ..answer([blocks['LISTING_FACTS']!]);
      await open(tester);

      await ask(tester, '  Une   208 ');
      expect(assistant.sent.first, {'message': 'Une 208'});
      expect(find.text('Une 208'), findsOneWidget);
      expect(find.text('Peugeot 208'), findsOneWidget);

      await ask(tester, 'Explique-moi la première');
      expect(assistant.sent.last, {'message': 'Explique-moi la première', 'state': serverState(1)});
      expect(find.text('L’annonce'), findsOneWidget);
    });

    testWidgets('is kept in memory only: it survives leaving the screen, writes nothing on the phone', (tester) async {
      final before = (await SharedPreferences.getInstance()).getKeys();
      assistant.answer([blocks['LISTINGS']!]);
      await open(tester, location: '/recherche');
      await tester.tap(find.text('Décrivez ce que vous cherchez à l’assistant'));
      await tester.pumpAndSettle();
      await ask(tester, 'Une 208');

      await tester.tap(find.byType(BackButton));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Décrivez ce que vous cherchez à l’assistant'));
      await tester.pumpAndSettle();

      expect(find.text('Une 208'), findsOneWidget);
      expect(find.text('Peugeot 208'), findsOneWidget);
      expect((await SharedPreferences.getInstance()).getKeys(), before);
    });

    testWidgets('« Nouvelle conversation » forgets it: the notice again, and no state sent', (tester) async {
      assistant.answer([blocks['LISTINGS']!]);
      await open(tester);
      IconButton newButton() => tester.widget<IconButton>(
        find.ancestor(of: find.byTooltip('Nouvelle conversation'), matching: find.byType(IconButton)).first,
      );
      expect(newButton().onPressed, isNull);
      await ask(tester, 'Une 208');

      await tester.tap(find.byTooltip('Nouvelle conversation'));
      await tester.pumpAndSettle();
      expect(find.text('Une 208'), findsNothing);
      expect(find.textContaining('il peut se tromper', findRichText: true), findsOneWidget);

      await ask(tester, 'Un SUV');
      expect(assistant.sent.last, {'message': 'Un SUV'});
    });

    testWidgets('over: the composer closes, and only a new conversation follows', (tester) async {
      assistant.answer([blocks['NO_ANSWER_CONVERSATION_OVER']!]);
      await open(tester);
      await ask(tester, 'Encore une question');

      expect(find.textContaining('Cette conversation est terminée'), findsOneWidget);
      expect(tester.widget<TextField>(_composer()).enabled, isFalse);
      await tester.tap(find.widgetWithText(FilledButton, 'Nouvelle conversation'));
      await tester.pumpAndSettle();
      expect(tester.widget<TextField>(_composer()).enabled, isTrue);
    });
  });

  group('a busy minute', () {
    testWidgets('of 30 s or less is counted down, then the same message goes again by itself', (tester) async {
      assistant
        ..fail(FakeAssistant.busy(3))
        ..answer([blocks['LISTINGS']!]);
      await open(tester);
      await ask(tester, 'Une 208 essence');

      expect(
        find.descendant(
          of: find.byKey(_retrying),
          matching: find.text('L’assistant est très demandé : nouvel essai dans 3 s.'),
        ),
        findsOneWidget,
      );
      expect(find.textContaining('Réessayez'), findsNothing);
      expect(sendButton(tester).onPressed, isNull);

      await tester.pump(const Duration(seconds: 1));
      expect(find.text('L’assistant est très demandé : nouvel essai dans 2 s.'), findsOneWidget);
      expect(assistant.sent, hasLength(1));

      await tester.pump(const Duration(seconds: 2));
      await tester.pumpAndSettle();
      expect(assistant.sent, hasLength(2));
      expect(assistant.sent.last, assistant.sent.first);
      expect(find.text('Une 208 essence'), findsOneWidget);
      expect(find.text('Peugeot 208'), findsOneWidget);
      expect(find.byKey(_retrying), findsNothing);
    });

    testWidgets('can be cancelled: nothing is sent, and the message comes back to the composer', (tester) async {
      assistant.fail(FakeAssistant.busy(5));
      await open(tester);
      await ask(tester, 'Une 208 essence');

      await tester.tap(find.descendant(of: find.byKey(_retrying), matching: find.text('Annuler')));
      await tester.pump(const Duration(seconds: 10));
      await tester.pumpAndSettle();

      expect(assistant.sent, hasLength(1));
      expect(find.byKey(_retrying), findsNothing);
      expect(tester.widget<TextField>(_composer()).controller!.text, 'Une 208 essence');
      expect(find.textContaining('il peut se tromper', findRichText: true), findsOneWidget);
    });

    testWidgets('longer than 30 s is one sentence with its time, and the user tries again', (tester) async {
      assistant.fail(FakeAssistant.busy(45));
      await open(tester);
      await ask(tester, 'Une 208');

      expect(find.text('L’assistant est très demandé en ce moment. Réessayez dans 45 secondes.'), findsOneWidget);
      expect(find.byKey(_retrying), findsNothing);
      expect(tester.widget<TextField>(_composer()).enabled, isTrue);
    });
  });

  group('failures', () {
    testWidgets('a spent quota: the sentence, the banner with the ordinary search, the composer closed', (
      tester,
    ) async {
      assistant.fail(FakeAssistant.failure(429, 'ASSISTANT_QUOTA'));
      await open(tester);
      await ask(tester, 'Une 208');

      expect(find.textContaining('a atteint sa limite pour aujourd’hui'), findsOneWidget);
      expect(find.text('L’assistant est très demandé aujourd’hui.'), findsOneWidget);
      expect(tester.widget<TextField>(_composer()).enabled, isFalse);
    });

    testWidgets('a slow answer: the sentence, and the ordinary search offered', (tester) async {
      assistant.fail(FakeAssistant.failure(503, 'ASSISTANT_SLOW'));
      await open(tester, location: '/recherche');
      await tester.tap(find.text('Décrivez ce que vous cherchez à l’assistant'));
      await tester.pumpAndSettle();
      await ask(tester, 'Une 208');

      expect(find.text('L’assistant met trop de temps à répondre. Réessayez dans un instant.'), findsOneWidget);
      await tester.tap(find.widgetWithText(TextButton, 'Utiliser la recherche classique'));
      await tester.pumpAndSettle();
      expect(find.text('Trouvez votre voiture'), findsOneWidget);
    });

    testWidgets('signed out, a turn carries no token; a 401 to it is not « session expired »', (tester) async {
      assistant.fail(const FakeResponse.json(401, {'status': 401, 'code': 'INVALID_TOKEN', 'title': 'Unauthorized'}));
      await open(tester);
      await ask(tester, 'Une 208');

      expect(http.to(turnPath).single.headers['Authorization'], isNull);
      expect(find.textContaining('session'), findsNothing);
      expect(
        find.text('L’assistant est indisponible pour le moment. Vous pouvez utiliser la recherche classique.'),
        findsOneWidget,
      );
      expect(find.widgetWithText(TextButton, 'Utiliser la recherche classique'), findsOneWidget);
    });

    testWidgets('the phone’s own timeout is said too, and the composer stays open', (tester) async {
      assistant.fail(const FakeResponse.error(DioExceptionType.receiveTimeout));
      await open(tester);
      await ask(tester, 'Une 208');

      expect(find.textContaining('Le serveur met du temps à répondre'), findsOneWidget);
      expect(tester.widget<TextField>(_composer()).enabled, isTrue);
    });

    testWidgets('a quiet hint after five seconds of waiting: the server may be starting', (tester) async {
      assistant.answer([blocks['LISTINGS']!]);
      await open(tester);
      assistant.gate = Completer();
      await ask(tester, 'Une 208', settle: false);

      expect(find.text('L’assistant prépare sa réponse…'), findsOneWidget);
      await tester.pump(const Duration(seconds: 6));
      expect(find.textContaining('Le serveur démarre'), findsOneWidget);
      assistant.gate!.complete();
      await tester.pumpAndSettle();
      expect(find.text('Peugeot 208'), findsOneWidget);
    });
  });

  group('TalkBack', () {
    testWidgets('the composer, the send button and « Nouvelle conversation » are named; 48 dp targets', (tester) async {
      final semantics = tester.ensureSemantics();
      await open(tester, location: '/annonces/l1');
      await tester.tap(find.text('Une question sur cette annonce ?'));
      await tester.pumpAndSettle();

      expect(find.semantics.byLabel(_composerName), findsAny);
      expect(find.semantics.byLabel('Envoyer'), findsAny);
      expect(find.byTooltip('Nouvelle conversation'), findsOneWidget);
      expect(tester.getSize(_send()).height, greaterThanOrEqualTo(48));
      for (final suggestion in ['Expliquer ce prix', 'Simuler un financement', 'Annonces similaires']) {
        expect(tester.getSize(find.widgetWithText(OutlinedButton, suggestion)).height, greaterThanOrEqualTo(48));
      }
      semantics.dispose();
    });

    testWidgets('a message says who; a new answer is announced by its headings, politely', (tester) async {
      final semantics = tester.ensureSemantics();
      assistant.answer([blocks['LISTINGS']!, blocks['SEARCH_LINK']!]);
      await open(tester);
      await ask(tester, 'Une 208');

      expect(find.semantics.byLabel('Vous : Une 208'), findsOne);
      final announcer = find.semantics.byLabel('Réponse de l’assistant : Annonces, Recherche.');
      expect(announcer, findsOne);
      expect(announcer.evaluate().single.flagsCollection.isLiveRegion, isTrue);
      semantics.dispose();
    });

    testWidgets('a countdown is announced once, with its length, not each second', (tester) async {
      final semantics = tester.ensureSemantics();
      assistant.fail(FakeAssistant.busy(3));
      await open(tester);
      await ask(tester, 'Une 208');

      const announced = 'L’assistant est très demandé : nouvel essai automatique dans 3 secondes.';
      expect(find.semantics.byLabel(announced), findsOne);
      await tester.pump(const Duration(seconds: 1));
      expect(find.semantics.byLabel(announced), findsOne);
      await tester.tap(find.text('Annuler'));
      await tester.pumpAndSettle();
      semantics.dispose();
    });
  });
}
