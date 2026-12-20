import 'dart:convert';
import 'dart:typed_data';

import 'package:autox/core/auth/token_store.dart';
import 'package:autox/core/format/numbers.dart';
import 'package:autox/features/sell/sell_form.dart';
import 'package:autox/features/sell/sell_photos.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:image_picker/image_picker.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fake_auth.dart';
import '../../support/fake_http.dart';
import '../../support/listings.dart';
import '../../support/pump_app.dart';

Finder _next() => find.byKey(const ValueKey('sell-next'));

void main() {
  late FakeHttp http;

  setUp(() {
    http = FakeAccountApi().http();
    http.routes['/api/v1/reference/makes/m-peugeot/models'] = const FakeResponse.json(200, peugeotModelsJson);
    http.handlers['/api/v1/listings'] = (request) => request.method == 'POST'
        ? const FakeResponse.json(201, {'id': 'new-1', 'title': 'Peugeot 208 1.2 PureTech 100', 'status': 'DRAFT'})
        : FakeResponse.json(200, pageJson([]));
    http.routes['/api/v1/listings/new-1'] = const FakeResponse.json(200, {'id': 'new-1', 'status': 'DRAFT'});
    http.handlers['/api/v1/listings/new-1/images'] = (request) => request.method == 'POST'
        ? const FakeResponse.json(200, {
            'imageId': 'img-1',
            'uploadUrl': 'https://storage.test/up/img-1',
            'method': 'PUT',
            'requiredHeaders': {'Content-Type': 'image/jpeg'},
          })
        : const FakeResponse.json(200, []);
    http.routes['/up/img-1'] = const FakeResponse.json(200, null);
    http.routes['/api/v1/listings/new-1/images/img-1/confirm'] = const FakeResponse.json(200, {
      'id': 'img-1',
      'position': 0,
      'status': 'READY',
    });
    http.routes['/api/v1/listings/new-1/publish'] = const FakeResponse.json(200, {'id': 'new-1', 'status': 'ACTIVE'});
  });

  Future<void> open(WidgetTester tester, {Map<String, Object> stored = const {}}) async {
    useTallScreen(tester);
    await pumpApp(
      tester,
      http,
      location: '/vendre',
      tokens: MemoryTokenStore('refresh-stored'),
      stored: stored,
      overrides: [
        pickPhotosProvider.overrideWithValue(
          () async => [XFile.fromData(Uint8List.fromList(List.filled(64, 1)), name: 'avant.jpg', path: 'avant.jpg')],
        ),
      ],
    );
    await tester.pumpAndSettle();
  }

  Future<void> choose(WidgetTester tester, String key, String option) async {
    await tester.tap(find.byKey(ValueKey(key)));
    await tester.pumpAndSettle();
    await tester.tap(find.text(option).last);
    await tester.pumpAndSettle();
  }

  Future<void> type(WidgetTester tester, String key, String text) async {
    await tester.enterText(find.byKey(ValueKey(key)), text);
    await tester.pump();
  }

  Future<void> next(WidgetTester tester) async {
    await tester.tap(_next());
    await tester.pumpAndSettle();
  }

  testWidgets('six steps: the draft on the server after « Prix », a photo, then published', (tester) async {
    await open(tester);
    expect(find.text('Étape 1 sur 6'), findsOneWidget);

    await next(tester);
    expect(find.textContaining('Choisissez ou saisissez la marque.'), findsOneWidget, reason: 'each step is checked');

    await choose(tester, 'sell-make', 'Peugeot');
    await choose(tester, 'sell-model', '208');
    await type(tester, 'sell-version', '1.2 PureTech 100');
    await type(tester, 'sell-year', '2021');
    await type(tester, 'sell-mileage', '42000');
    await choose(tester, 'sell-fuel', 'Essence');
    await choose(tester, 'sell-gearbox', 'Manuelle');
    await type(tester, 'sell-power', '100');
    await next(tester);
    expect(find.text('Étape 2 sur 6'), findsOneWidget);

    await next(tester);
    expect(find.text('Étape 3 sur 6'), findsOneWidget);
    await type(tester, 'sell-price', '13900');
    await type(tester, 'sell-postal-code', '69003');
    await type(tester, 'sell-city', 'Lyon');
    // The live preview follows the form.
    expect(
      find.descendant(of: find.byKey(const ValueKey('sell-preview')), matching: find.textContaining('13')),
      findsWidgets,
    );
    await next(tester);

    final created =
        jsonDecode(http.to('/api/v1/listings').where((r) => r.method == 'POST').single.data as String) as Map;
    expect(created['makeId'], 'm-peugeot');
    expect(created['modelId'], 'mo-208');
    expect(created['priceAmount'], 1390000);
    expect(created['title'], 'Peugeot 208 1.2 PureTech 100');
    expect(created['damage'], {'damaged': false});
    expect(find.text('Étape 4 sur 6'), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey('sell-add-photos')));
    await tester.pumpAndSettle();
    final put = http.to('/up/img-1').single;
    expect(put.method, 'PUT');
    expect(put.headers.containsKey('Authorization'), isFalse, reason: 'no token for the storage host');
    expect(http.to('/api/v1/listings/new-1/images/img-1/confirm'), hasLength(1));
    expect(find.text('1 photo · la première est celle des résultats.'), findsOneWidget);

    await next(tester);
    expect(find.text('Étape 5 sur 6'), findsOneWidget);
    await next(tester);
    expect(find.text('Étape 6 sur 6'), findsOneWidget);
    expect(http.to('/api/v1/listings/new-1').where((r) => r.method == 'PATCH'), isNotEmpty);
    // The summary writes amounts as the rest of the app does.
    expect(find.text(formatKm(42000)), findsNWidgets(2), reason: 'the summary row and the preview card');
    expect(find.text('${formatPrice(1390000)}, à débattre'), findsOneWidget);

    await next(tester);
    expect(http.to('/api/v1/listings/new-1/publish'), hasLength(1));
    expect(find.text('Votre annonce est en ligne'), findsOneWidget);
  });

  testWidgets('the draft kept on the phone is found again, by the account that typed it only', (tester) async {
    String draft(String owner) => jsonEncode({
      'owner': owner,
      'step': 'vehicle',
      'form': {'version': 'GT Line', 'year': 2020},
    });
    await open(tester, stored: {sellDraftKey: draft('u1')});
    expect(find.widgetWithText(TextFormField, 'GT Line'), findsOneWidget);
    expect(find.widgetWithText(TextFormField, '2020'), findsOneWidget);

    await tester.pumpWidget(const SizedBox());
    await open(tester, stored: {sellDraftKey: draft('someone-else')});
    expect(find.widgetWithText(TextFormField, 'GT Line'), findsNothing);
  });
}
