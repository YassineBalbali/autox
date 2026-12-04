import 'package:autox/core/format/numbers.dart';
import 'package:autox/features/listing/listing_screen.dart';
import 'package:autox/features/listing/listing_text.dart' show creditWarning;
import 'package:autox/features/search/results_screen.dart';
import 'package:autox_api/autox_api.dart' show FuelType, SearchSort;
import 'package:flutter/semantics.dart' show SemanticsNode;
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fake_assistant.dart';
import '../../support/fake_http.dart';
import '../../support/listings.dart';
import '../../support/pump_app.dart';

/// Every block type an answer can carry, as the web's `assistant-block.spec.ts`: its heading, its
/// figures in the site's format, its source line and its way forward. Against a mocked API.

const _composerName = 'Votre message à l’assistant';
Finder _composer() => find.widgetWithText(TextField, _composerName);

String _eur(int minor) => formatPrice(minor);

/// The fixture's listing facts with no price indicator, and [facts] changed.
Map<String, Object?> _withoutVerdict(Map<String, Object?> facts) {
  final block = blocks['LISTING_FACTS']!;
  final known = block['facts']! as Map<String, Object?>;
  return {
    ...block,
    'facts': {
      for (final MapEntry(:key, :value) in known.entries)
        if (key != 'verdict') key: value,
      ...facts,
    },
  };
}

void main() {
  late FakeAssistant assistant;
  late FakeHttp http;
  late List<Uri> opened;

  setUp(() {
    assistant = FakeAssistant();
    http = FakeHttp({
      '/api/v1/reference/makes': const FakeResponse.json(200, makesJson),
      '/api/v1/listings': FakeResponse.json(200, pageJson([listingJson()])),
      '/api/v1/listings/count': const FakeResponse.json(200, {'count': 12, 'capped': false}),
    }, handlers: assistant.handlers);
    opened = [];
  });

  /// The assistant, answering [answer] to one message.
  Future<void> answeredWith(WidgetTester tester, List<Map<String, Object?>> answer) async {
    useTallScreen(tester);
    assistant.answer(answer);
    await pumpApp(tester, http, location: '/assistant', opened: opened);
    await tester.pumpAndSettle();
    await tester.enterText(_composer(), 'Une question');
    await tester.pump();
    await tester.tap(find.byTooltip('Envoyer'));
    await tester.pumpAndSettle();
  }

  /// The assistant, answering [names] (from the fixture) to one message.
  Future<void> answered(WidgetTester tester, List<String> names, {SemanticsHandle? semantics}) =>
      answeredWith(tester, [for (final name in names) blocks[name]!]);

  FinderBase<SemanticsNode> label(Pattern text) => find.semantics.byLabel(text);

  testWidgets('listings: compact cards with the results’ facts; a card opens its listing', (tester) async {
    final semantics = tester.ensureSemantics();
    await answered(tester, ['LISTINGS']);

    expect(find.text('Annonces'), findsOneWidget);
    expect(find.text('Peugeot 208'), findsOneWidget);
    expect(find.text('2020 · ${formatKm(40000)} · Essence · Manuelle'), findsOneWidget);
    expect(find.text(_eur(1299000)), findsOneWidget);
    expect(find.text('Bonne affaire'), findsOneWidget);
    expect(find.text('Crit’Air 1'), findsNWidgets(2));
    expect(find.text('Lyon'), findsOneWidget);
    // One button per card, read whole.
    expect(find.semantics.byLabel(RegExp(r'^Peugeot 208\n')), findsOne);

    await tester.tap(find.text('Renault Clio'));
    await tester.pumpAndSettle();
    expect(tester.widget<ListingScreen>(find.byType(ListingScreen)).id, '01a2');
    semantics.dispose();
  });

  testWidgets('a search: « Voir les 12 résultats » opens the results with the criteria and the sort', (tester) async {
    await answered(tester, ['SEARCH_LINK']);

    await tester.tap(find.text('Voir les 12 résultats'));
    await tester.pumpAndSettle();
    final results = tester.widget<ResultsScreen>(find.byType(ResultsScreen));
    expect(results.query.fuel, [FuelType.PETROL]);
    expect(results.query.sort, SearchSort.PRICE_ASC);
  });

  testWidgets('a listing’s facts, each read as « terme : valeur », and where they come from', (tester) async {
    final semantics = tester.ensureSemantics();
    await answered(tester, ['LISTING_FACTS']);

    expect(find.text('L’annonce'), findsOneWidget);
    for (final fact in [
      'Année : 07/2020',
      'Kilométrage : ${formatKm(40000)}',
      'Carburant : Essence',
      'Boîte : Manuelle',
      'Puissance : 100 ch',
      'Prix : ${_eur(1299000)}',
      'Ville : Lyon',
      'Vendeur : Professionnel',
    ]) {
      expect(label(fact), findsOne, reason: fact);
    }
    expect(find.text('D’après l’annonce'), findsOneWidget);
    expect(find.byKey(const Key('assistant-no-verdict')), findsNothing);
    semantics.dispose();
  });

  testWidgets('no price indicator: why, and La Cote when it can value the car', (tester) async {
    await answeredWith(tester, [_withoutVerdict({})]);
    expect(
      find.text('Pas d’indicateur de prix : il n’y a pas assez d’annonces comparables en ligne pour situer ce prix.'),
      findsOneWidget,
    );
    await tester.tap(find.text('Estimer ce modèle sur La Cote'));
    expect(opened, [Uri.parse('http://api.test-site/la-cote')]);
  });

  testWidgets('no price indicator on a new car, a lease or a damaged car, and no La Cote', (tester) async {
    await answeredWith(tester, [
      _withoutVerdict({'condition': 'NEW'}),
      _withoutVerdict({'offer': 'LEASING'}),
      _withoutVerdict({
        'damageTypes': ['BODYWORK'],
      }),
      _withoutVerdict({'model': null}),
    ]);
    expect(find.textContaining('Pas d’indicateur de prix pour une voiture neuve'), findsOneWidget);
    expect(find.textContaining('Pas d’indicateur de prix pour une location'), findsOneWidget);
    expect(find.textContaining('Pas d’indicateur de prix pour une voiture endommagée'), findsOneWidget);
    // A model typed as text: too few comparables, but La Cote needs the catalogue's.
    expect(find.textContaining('pas assez d’annonces comparables en ligne'), findsOneWidget);
    expect(find.text('Estimer ce modèle sur La Cote'), findsNothing);
  });

  testWidgets('a comparison names the listing of each finding, with the spreads', (tester) async {
    final semantics = tester.ensureSemantics();
    await answered(tester, ['COMPARISON']);

    expect(find.text('Comparaison'), findsOneWidget);
    expect(label('La moins chère : Renault Clio'), findsOne);
    expect(label('La moins kilométrée : Peugeot 208'), findsOne);
    expect(label('La plus récente : Peugeot 208'), findsOne);
    expect(label('Écart de prix : ${_eur(209000)}'), findsOne);
    expect(label('Écart de kilométrage : ${formatKm(22500)}'), findsOne);
    expect(find.text('D’après les annonces'), findsOneWidget);
    semantics.dispose();
  });

  testWidgets('a simulation: the monthly payment, the figures, the legal warning, the listing', (tester) async {
    final semantics = tester.ensureSemantics();
    await answered(tester, ['FINANCING']);

    expect(find.text('Simulation de financement'), findsOneWidget);
    expect(label('Mensualité : ${_eur(23413)}'), findsOne);
    expect(label('Apport : ${_eur(300000)}'), findsOne);
    expect(label('Montant emprunté : ${_eur(999000)}'), findsOne);
    expect(label('Durée : 48 mois'), findsOne);
    expect(label('Taux annuel : 5,9 % (taux d’exemple, pas une offre de crédit)'), findsOne);
    expect(label('Coût du crédit : ${_eur(124824)}'), findsOne);
    expect(label('Montant total dû : ${_eur(1123824)}'), findsOne);
    expect(find.text(creditWarning), findsOneWidget);
    expect(find.textContaining('Simulation indicative'), findsOneWidget);

    await tester.tap(find.text('Voir l’annonce'));
    await tester.pumpAndSettle();
    expect(tester.widget<ListingScreen>(find.byType(ListingScreen)).id, '01a1');
    semantics.dispose();
  });

  testWidgets('Crit’Air: the app’s vignette, read once; unsettled, what decides it', (tester) async {
    final semantics = tester.ensureSemantics();
    await answered(tester, ['CRIT_AIR', 'CRIT_AIR_UNSETTLED']);

    expect(find.text('Vignette Crit’Air'), findsNWidgets(2));
    // The vignette is a picture of the class, hidden from TalkBack: the class is read once.
    expect(find.semantics.byLabel(RegExp('Crit’Air ?2')), findsOne);
    expect(find.text('Le mois de première immatriculation décide entre deux vignettes : précisez-le.'), findsOneWidget);
    expect(find.textContaining('seul le certificat officiel fait foi'), findsOneWidget);
    semantics.dispose();
  });

  testWidgets('a valuation: the range, the median, the comparables; too few, how many', (tester) async {
    await answered(tester, ['VALUATION', 'VALUATION_TOO_FEW']);

    expect(find.text('Entre ${_eur(1180000)} et ${_eur(1350000)}'), findsOneWidget);
    expect(find.text('Cote médiane : ${_eur(1260000)}'), findsOneWidget);
    expect(find.text('D’après 23 annonces comparables sur AutoX'), findsOneWidget);
    expect(find.text('Pas assez d’annonces comparables pour une cote : 3 sur 5 nécessaires.'), findsOneWidget);

    await tester.tap(find.text('Affiner sur La Cote').first);
    expect(opened, [Uri.parse('http://api.test-site/la-cote')]);
  });

  testWidgets('a help passage: from which page, its words with their bold and links', (tester) async {
    await answered(tester, ['HELP_PASSAGE']);

    expect(find.text('Pages d’aide'), findsOneWidget);
    expect(find.text('D’après nos pages d’aide :'), findsOneWidget);
    expect(
      find.textContaining('Dans Mes recherches, suspendez l’alerte ou supprimez la recherche.', findRichText: true),
      findsOneWidget,
    );

    await tester.tap(find.text('Centre d’aide › Comment arrêter les alertes ?'));
    await tester.tapOnText(find.textRange.ofSubstring('Mes recherches'));
    expect(opened, [
      Uri.parse('http://api.test-site/aide#comment-arreter-les-alertes'),
      Uri.parse('http://api.test-site/mes-recherches'),
    ]);
  });

  testWidgets('what was set aside, and the contact details removed, each read after its heading', (tester) async {
    final semantics = tester.ensureSemantics();
    await answered(tester, ['NOT_UNDERSTOOD', 'CONTACT_REMOVED']);

    expect(label('Non pris en compte : Je n’ai pas tenu compte de : « couleur pistache »'), findsOne);
    expect(label(RegExp(r'^Coordonnées retirées : Votre message contenait une adresse e-mail')), findsOne);
    semantics.dispose();
  });

  testWidgets('a question: buying or leasing answered with a tap, sent as the next message', (tester) async {
    await answered(tester, ['CLARIFY_OFFER_TYPE', 'CLARIFY_WHAT_CAR']);

    expect(find.text('Vous souhaitez acheter, ou louer (LOA, LLD) ?'), findsOneWidget);
    expect(find.textContaining('Quelle voiture cherchez-vous ?'), findsOneWidget);
    final buy = find.widgetWithText(OutlinedButton, 'Acheter');
    expect(tester.getSize(buy).height, greaterThanOrEqualTo(48));
    await tester.tap(buy);
    await tester.pumpAndSettle();
    expect(assistant.sent.last['message'], 'Acheter');
  });

  testWidgets('out of scope: what it can do, each a start of a message to finish', (tester) async {
    await answered(tester, ['NO_ANSWER_OUT_OF_SCOPE']);

    expect(find.textContaining('Je ne peux répondre qu’aux questions sur les annonces AutoX'), findsOneWidget);
    expect(find.text('Je peux vous aider à :'), findsOneWidget);
    for (final starter in [
      'Trouver une voiture',
      'Simuler un financement',
      'Connaître une vignette Crit’Air',
      'Répondre sur le site',
    ]) {
      expect(find.widgetWithText(OutlinedButton, starter), findsOneWidget, reason: starter);
    }
    await tester.tap(find.widgetWithText(OutlinedButton, 'Trouver une voiture'));
    await tester.pump();
    expect(tester.widget<TextField>(_composer()).controller!.text, 'Je cherche ');
    expect(assistant.sent, hasLength(1));
  });

  testWidgets('a seller’s details refused: « Contacter le vendeur » on the listing', (tester) async {
    await answered(tester, ['NO_ANSWER_SELLER_CONTACT']);

    expect(find.textContaining('Je ne communique pas les coordonnées des vendeurs'), findsOneWidget);
    await tester.tap(find.text('Contacter le vendeur'));
    await tester.pumpAndSettle();
    final listing = tester.widget<ListingScreen>(find.byType(ListingScreen));
    expect((listing.id, listing.write), ('01a1', true));
  });

  testWidgets('not in the help pages: the help centre, on the site', (tester) async {
    await answered(tester, ['NO_ANSWER_NOT_IN_HELP']);

    expect(find.text('Je n’ai pas trouvé la réponse dans nos pages d’aide.'), findsOneWidget);
    await tester.tap(find.text('Centre d’aide'));
    expect(opened, [Uri.parse('http://api.test-site/aide')]);
  });
}
