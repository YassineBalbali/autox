import 'package:autox/core/auth/token_store.dart';
import 'package:autox/core/push/push_service.dart';
import 'package:autox/features/account/notification_settings.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fake_auth.dart';
import '../../support/fake_http.dart';
import '../../support/fake_push.dart';
import '../../support/pump_app.dart';

void main() {
  late FakeHttp http;
  late FakePushService push;

  setUp(() {
    http = FakeAccountApi().http();
    push = FakePushService();
    http.routes['/api/v1/push/capabilities'] = const FakeResponse.json(200, {'available': true});
    http.routes['/api/v1/me/notifications'] = const FakeResponse.json(200, {
      'messagesPush': true,
      'priceDropPush': true,
      'priceDropEmail': false,
    });
    http.routes['/api/v1/me/devices'] = const FakeResponse.json(204, null);
  });

  Future<void> open(WidgetTester tester, {String location = '/compte'}) async {
    useTallScreen(tester);
    await pumpApp(
      tester,
      http,
      location: location,
      tokens: MemoryTokenStore('refresh-stored'),
      overrides: [pushServiceProvider.overrideWithValue(push)],
    );
    await tester.pumpAndSettle();
  }

  testWidgets('Compte shows « Nouveaux messages », off until the phone allows notifications', (tester) async {
    await open(tester);
    expect(find.text(NotificationText.group), findsOneWidget);
    final toggle = tester.widget<SwitchListTile>(find.widgetWithText(SwitchListTile, NotificationText.messages));
    expect(toggle.value, isFalse);

    await tester.tap(find.text(NotificationText.messages));
    await tester.pumpAndSettle();
    expect(push.prompts, 1);
    expect(tester.widget<SwitchListTile>(find.byType(SwitchListTile)).value, isTrue);
    expect(http.to('/api/v1/me/devices'), hasLength(1));
  });

  testWidgets('Notifications is the first group under the profile, before Données personnelles', (tester) async {
    await open(tester);
    final notifications = tester.getTopLeft(find.text(NotificationText.group)).dy;
    expect(notifications, lessThan(tester.getTopLeft(find.text('Données personnelles')).dy));
    expect(notifications, lessThan(tester.getTopLeft(find.text('Vendre un véhicule')).dy));
  });

  testWidgets('not yet allowed: it says so, and « Autoriser les notifications » asks Android', (tester) async {
    await open(tester);
    expect(find.text(NotificationText.notAllowed), findsOneWidget);

    await tester.tap(find.text(NotificationText.allow));
    await tester.pumpAndSettle();
    expect(push.prompts, 1);
    expect(find.text(NotificationText.notAllowed), findsNothing);
    expect(find.text(NotificationText.allow), findsNothing);
    expect(http.to('/api/v1/me/devices'), hasLength(1));
  });

  testWidgets('refused: « Ouvrir les réglages », and allowing it there counts once back in the app', (tester) async {
    push.answer = PushPermission.denied;
    await open(tester);
    await tester.tap(find.text(NotificationText.allow));
    await tester.pumpAndSettle();
    expect(find.text(NotificationText.blocked), findsOneWidget);

    await tester.tap(find.text(NotificationText.openSettings));
    await tester.pumpAndSettle();
    expect(push.settingsOpened, 1);

    push.permissionNow = PushPermission.granted;
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await tester.pumpAndSettle();
    expect(find.text(NotificationText.blocked), findsNothing);
    expect(tester.widget<SwitchListTile>(find.widgetWithText(SwitchListTile, NotificationText.messages)).value, isTrue);
    expect(http.to('/api/v1/me/devices'), hasLength(1));
  });

  testWidgets('already allowed by the phone: no prompt, no notice, the switches on', (tester) async {
    push.permissionNow = PushPermission.granted;
    await open(tester);
    expect(push.prompts, 0);
    expect(find.text(NotificationText.notAllowed), findsNothing);
    expect(tester.widget<SwitchListTile>(find.widgetWithText(SwitchListTile, NotificationText.messages)).value, isTrue);
  });

  testWidgets('refused, the switch says where Android keeps the setting', (tester) async {
    push.answer = PushPermission.denied;
    await open(tester);
    await tester.tap(find.text(NotificationText.messages));
    await tester.pumpAndSettle();
    expect(find.text(NotificationText.blocked), findsOneWidget);
  });

  testWidgets('a release built without the Firebase values: push hidden, the rest of the account works', (
    tester,
  ) async {
    http.routes['/api/v1/favourites/capabilities'] = const FakeResponse.json(200, {'available': true, 'limit': 200});
    http.routes['/api/v1/me/favourites'] = const FakeResponse.json(200, []);
    http.routes['/api/v1/me/favourites/merge'] = const FakeResponse.json(200, []);
    useTallScreen(tester);
    // No push service override: the app's default when main.dart is given no Firebase values.
    await pumpApp(tester, http, location: '/compte', tokens: MemoryTokenStore('refresh-stored'));
    await tester.pumpAndSettle();

    expect(find.text(NotificationText.messages), findsNothing);
    expect(find.text(NotificationText.priceDrops), findsNothing);
    expect(find.text(NotificationText.priceDropEmail), findsOneWidget);
    expect(find.text('Vendre un véhicule'), findsOneWidget);
    expect(http.to('/api/v1/me/devices'), isEmpty);
  });

  testWidgets('without push on the server, no Notifications section', (tester) async {
    http.routes['/api/v1/push/capabilities'] = const FakeResponse.json(200, {'available': false});
    await open(tester);
    expect(find.text(NotificationText.group), findsNothing);
  });

  testWidgets('a tapped message notification opens its conversation', (tester) async {
    await open(tester, location: '/recherche');
    push.taps.add(const PushEvent(kind: 'MESSAGE', conversationId: 'c42'));
    await tester.pumpAndSettle();
    expect(http.to('/api/v1/conversations/c42'), isNotEmpty);
  });
}
