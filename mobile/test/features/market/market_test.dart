import 'package:autox/core/theme/tokens.dart';
import 'package:autox/features/market/market_charts.dart';
import 'package:autox/features/market/market_screen.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:intl/date_symbol_data_local.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fake_http.dart';
import '../../support/listing_detail.dart';
import '../../support/listings.dart';
import '../../support/market.dart';
import '../../support/pump_app.dart';

/// Tendances du marché in the app, as the web's `market-page.spec.ts`: off it is nowhere; on, the
/// figures under the minimum sizes, the demo said, and the ways in.
void main() {
  setUpAll(() => initializeDateFormatting('fr_FR'));

  Map<String, FakeResponse> home() => {
    '/api/v1/reference/makes': const FakeResponse.json(200, makesJson),
    '/api/v1/listings/count': const FakeResponse.json(200, {'count': 176, 'capped': false}),
  };

  Map<String, FakeResponse> listing() => {
    '/api/v1/listings/l1': FakeResponse.json(200, detailJson(modelId: 'm3008')),
    '/api/v1/listings/l1/similar': const FakeResponse.json(200, <Object>[]),
    '/api/v1/reference/features': const FakeResponse.json(200, featuresJson),
  };

  group('off on the server', () {
    testWidgets('no card on the Rechercher home', (tester) async {
      useTallScreen(tester);
      await pumpApp(tester, FakeHttp({...home(), ...marketRoutes(on: false)}));
      await tester.pumpAndSettle();
      expect(find.byKey(const Key('market-home-card')), findsNothing);
    });

    testWidgets('no link under a listing’s price', (tester) async {
      useTallScreen(tester);
      await pumpApp(tester, FakeHttp({...listing(), ...marketRoutes(on: false)}), location: '/annonces/l1');
      await tester.pumpAndSettle();
      expect(find.byKey(const Key('market-listing-link')), findsNothing);
    });

    testWidgets('the page, reached by its address, says so and asks for no figure', (tester) async {
      useTallScreen(tester);
      final http = FakeHttp(marketRoutes(on: false));
      await pumpApp(tester, http, location: '/tendances');
      await tester.pumpAndSettle();
      expect(find.text('Les tendances du marché ne sont pas disponibles pour le moment.'), findsOneWidget);
      expect(http.to('/api/v1/market/overview'), isEmpty);
    });
  });

  group('on', () {
    testWidgets('the Rechercher home’s card opens the page: the demo said, what is on sale, a model to choose', (
      tester,
    ) async {
      useTallScreen(tester);
      await pumpApp(tester, FakeHttp({...home(), ...marketRoutes()}));
      await tester.pumpAndSettle();
      await tester.scrollUntilVisible(find.byKey(const Key('market-home-card')), 300);
      await tester.tap(find.byKey(const Key('market-home-card')));
      await tester.pumpAndSettle();

      expect(find.byType(MarketScreen), findsOneWidget);
      expect(find.byKey(const Key('market-demo')), findsOneWidget);
      expect(find.byKey(const Key('market-model-picker')), findsOneWidget);
      expect(
        find.text('Seuls les modèles qui ont assez d’annonces en ligne pour leurs tendances sont proposés.'),
        findsOneWidget,
      );
      await tester.scrollUntilVisible(find.byKey(const Key('market-overview-source')), 300);
      expect(find.text('Diesel'), findsOneWidget);
      expect(find.text('Autres'), findsOneWidget);
      expect(find.textContaining('100 annonces · 57'), findsOneWidget);
      expect(find.text('D’après 176 annonces en vente le 5 décembre 2026, dont 175 de démonstration.'), findsOneWidget);
    });

    testWidgets('a model: medians by year with their table, the spread with the listing’s price, the source', (
      tester,
    ) async {
      useTallScreen(tester);
      await pumpApp(tester, FakeHttp(marketRoutes()), location: '/tendances?modele=m3008&prix=22490');
      await tester.pumpAndSettle();

      expect(find.text('Prix médian par année de mise en circulation · Peugeot 3008'), findsOneWidget);
      expect(find.byKey(const Key('market-marker')), findsOneWidget);
      // Two fuels: a choice of one.
      expect(find.widgetWithText(ChoiceChip, 'Toutes énergies'), findsOneWidget);
      expect(find.widgetWithText(ChoiceChip, 'Diesel'), findsOneWidget);

      await tester.tap(find.text('Voir les données').first);
      await tester.pumpAndSettle();
      expect(find.text('2023'), findsWidgets);
      await tester.scrollUntilVisible(
        find.byKey(const Key('market-source')),
        300,
        scrollable: find.byType(Scrollable).first,
      );
      expect(
        find.text(
          'D’après les prix demandés de 24 annonces en ligne le 5 décembre 2026. Ce sont des prix demandés par les vendeurs, pas des prix de vente.',
        ),
        findsOneWidget,
      );
    });

    testWidgets('under the minimum sizes, sentences instead of charts', (tester) async {
      useTallScreen(tester);
      await pumpApp(
        tester,
        FakeHttp(marketRoutes(trend: marketTrendJson(enough: false, count: 7, histogram: false))),
        location: '/tendances?modele=m3008',
      );
      await tester.pumpAndSettle();

      expect(
        find.text(
          'Pas assez d’annonces pour les tendances de ce modèle : 7 sur 10, et il faut deux années d’au moins 5 annonces.',
        ),
        findsOneWidget,
      );
      expect(find.text('Pas assez d’annonces pour une répartition des prix (7 sur 20).'), findsOneWidget);
    });

    testWidgets('a listing of a model with a page links to it, carrying its price', (tester) async {
      useTallScreen(tester);
      final http = FakeHttp({...listing(), ...marketRoutes()});
      await pumpApp(tester, http, location: '/annonces/l1');
      await tester.pumpAndSettle();

      final link = find.byKey(const Key('market-listing-link'));
      await tester.scrollUntilVisible(link, 200);
      expect(find.text('Les prix des Peugeot 3008 sur AutoX'), findsOneWidget);
      await tester.tap(link);
      await tester.pumpAndSettle();
      expect(tester.widget<MarketScreen>(find.byType(MarketScreen)).priceEuros, 22490);
      expect(http.to('/api/v1/market/models/m3008'), hasLength(1));
    });

    testWidgets('a listing of a model without a page has no link', (tester) async {
      useTallScreen(tester);
      await pumpApp(
        tester,
        FakeHttp({
          ...listing(),
          '/api/v1/listings/l1': FakeResponse.json(200, detailJson(modelId: 'm208')),
          ...marketRoutes(),
        }),
        location: '/annonces/l1',
      );
      await tester.pumpAndSettle();
      expect(find.byKey(const Key('market-listing-link')), findsNothing);
    });
  });

  testWidgets('each share is a bar its count long, the largest full width', (tester) async {
    await tester.pumpWidget(
      const MaterialApp(
        home: Scaffold(
          body: SizedBox(width: 300, child: ShareBars(rows: [('Essence', 4), ('Diesel', 1)])),
        ),
      ),
    );
    final fills = find.byWidgetPredicate((widget) => widget is ColoredBox && widget.color == AppColors.accent);
    final sizes = [for (var i = 0; i < 2; i++) tester.getSize(fills.at(i))];
    expect(sizes.map((size) => size.height), everyElement(10));
    expect(sizes[1].width, closeTo(sizes[0].width / 4, 0.5));
  });

  testWidgets('360 dp wide, text at 200 %: nothing overflows, from the picker to the overview', (tester) async {
    tester.view.physicalSize = const Size(1080, 2400);
    tester.view.devicePixelRatio = 3;
    tester.platformDispatcher.textScaleFactorTestValue = 2;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    await pumpApp(tester, FakeHttp(marketRoutes()), location: '/tendances?modele=m3008&prix=22490');
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
    for (var i = 0; i < 20; i++) {
      final position = tester.state<ScrollableState>(find.byType(Scrollable).first).position;
      if (position.pixels >= position.maxScrollExtent) {
        break;
      }
      await tester.drag(find.byType(Scrollable).first, const Offset(0, -600));
      await tester.pumpAndSettle();
      expect(tester.takeException(), isNull);
    }
  });

  testWidgets('360 dp wide, text at 200 %: each year’s figures fit, stacked, with nothing cut off', (tester) async {
    tester.view.physicalSize = const Size(1080, 2400);
    tester.view.devicePixelRatio = 3;
    tester.platformDispatcher.textScaleFactorTestValue = 2;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    await pumpApp(tester, FakeHttp(marketRoutes()), location: '/tendances?modele=m3008');
    await tester.pumpAndSettle();

    final page = find.byType(Scrollable).first;
    final years = find.byKey(const Key('market-years'));
    await tester.scrollUntilVisible(years, 300, scrollable: page);
    final toggle = find.descendant(of: years, matching: find.text('Voir les données'));
    await tester.ensureVisible(toggle);
    await tester.pumpAndSettle();
    await tester.tap(toggle);
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);

    final stacked = find.byKey(const Key('market-data-stacked'));
    expect(stacked, findsOneWidget);
    expect(find.byType(Table), findsNothing, reason: 'no table wider than the phone');
    final screen = tester.view.physicalSize.width / tester.view.devicePixelRatio;
    // Every header and every figure, whole and inside the screen.
    for (final text in [
      'Année 2020',
      'Année 2023',
      'Prix médian',
      'Quart le moins cher',
      'Quart le plus cher',
      'Annonces',
    ]) {
      expect(
        find.descendant(of: stacked, matching: find.textContaining(text)),
        findsWidgets,
        reason: text,
      );
    }
    for (final element in find.descendant(of: stacked, matching: find.byType(Text)).evaluate()) {
      final box = element.renderObject! as RenderBox;
      final right = box.localToGlobal(Offset(box.size.width, 0)).dx;
      expect(right, lessThanOrEqualTo(screen + 0.5), reason: (element.widget as Text).data);
    }
  });
}
