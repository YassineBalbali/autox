import 'dart:convert';

import 'package:autox/core/auth/session.dart';
import 'package:autox/core/push/firebase_push_service.dart';
import 'package:autox/core/push/push_controller.dart';
import 'package:autox/core/push/push_service.dart';
import 'package:autox/features/search/recent_searches.dart' show sharedPreferencesProvider;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import '../../support/fake_auth.dart';
import '../../support/fake_http.dart';
import '../../support/fake_push.dart';

void main() {
  late FakeAccountApi account;
  late FakeHttp http;
  late FakePushService push;
  late Map<String, Object?> settings;

  setUp(() {
    account = FakeAccountApi();
    http = account.http();
    push = FakePushService();
    settings = {'messagesPush': true, 'priceDropPush': true, 'priceDropEmail': false};
    http.routes['/api/v1/push/capabilities'] = const FakeResponse.json(200, {'available': true});
    http.routes['/api/v1/me/devices'] = const FakeResponse.json(204, null);
    http.routes['/api/v1/me/devices/remove'] = const FakeResponse.json(204, null);
    http.handlers['/api/v1/me/notifications'] = (request) {
      if (request.method == 'PUT') {
        final body = request.data is String ? jsonDecode(request.data as String) : request.data;
        settings = {...settings, ...(body as Map).cast<String, Object?>()};
      }
      return FakeResponse.json(200, settings);
    };
  });

  Future<ProviderContainer> signedIn({Map<String, Object> stored = const {}}) async {
    final preferences = await testPreferences(stored);
    final container = ProviderContainer(
      overrides: [
        ...fakeApiOverrides(http, preferences: preferences),
        pushServiceProvider.overrideWithValue(push),
      ],
      retry: (_, _) => null,
    );
    addTearDown(container.dispose);
    container.read(pushControllerProvider);
    await container.read(sessionProvider.notifier).login(email: 'jean@exemple.fr', password: 'secret-123');
    await pumpEventQueue();
    return container;
  }

  Map<String, Object?> body(String path, [int index = 0]) {
    final Object? data = http.to(path)[index].data;
    final Object? decoded = data is String ? jsonDecode(data) : data;
    return (decoded! as Map).cast<String, Object?>();
  }

  test('nothing is registered before the person allows notifications, and nothing is asked at sign-in', () async {
    final container = await signedIn();
    expect(container.read(pushControllerProvider).available, isTrue);
    expect(push.prompts, 0);
    expect(http.to('/api/v1/me/devices'), isEmpty);
  });

  test('allowed already: the phone is registered after sign-in, and again when its token changes', () async {
    push.permissionNow = PushPermission.granted;
    final container = await signedIn();
    expect(body('/api/v1/me/devices'), {'token': 'fcm-token-1', 'appVersion': 'dev'});
    expect(container.read(sharedPreferencesProviderForTest), 'fcm-token-1');

    push.refreshes.add('fcm-token-2');
    await pumpEventQueue();
    expect(body('/api/v1/me/devices', 1)['token'], 'fcm-token-2');
  });

  test('after the first message the prompt is shown once; granted, the phone is registered', () async {
    final container = await signedIn();
    await container.read(pushControllerProvider.notifier).afterMessageSent();
    expect(push.prompts, 1);
    expect(http.to('/api/v1/me/devices'), hasLength(1));

    await container.read(pushControllerProvider.notifier).afterMessageSent();
    expect(push.prompts, 1);
  });

  test('refused at the prompt: not asked again after messages, and the switch says where to turn it on', () async {
    push.answer = PushPermission.denied;
    final container = await signedIn();
    await container.read(pushControllerProvider.notifier).afterMessageSent();
    expect(container.read(pushControllerProvider).blocked, isTrue);
    expect(http.to('/api/v1/me/devices'), isEmpty);

    final again = await signedIn(stored: {pushAskedKey: true});
    await again.read(pushControllerProvider.notifier).afterMessageSent();
    expect(push.prompts, 1);
  });

  test('the switch saves the account setting; turning it on asks the phone first', () async {
    final container = await signedIn();
    await container.read(pushControllerProvider.notifier).setMessagesPush(true);
    expect(push.prompts, 1);
    expect(container.read(pushControllerProvider).messagesOn, isTrue);

    await container.read(pushControllerProvider.notifier).setMessagesPush(false);
    expect(settings['messagesPush'], false);
    expect(container.read(pushControllerProvider).messagesOn, isFalse);
  });

  test('sign-out removes the phone from the account and deletes the token', () async {
    push.permissionNow = PushPermission.granted;
    final container = await signedIn();
    await container.read(sessionProvider.notifier).logout();
    expect(body('/api/v1/me/devices/remove'), {'token': 'fcm-token-1'});
    expect(push.deletions, 1);
    expect(container.read(sharedPreferencesProviderForTest), isNull);
    expect(container.read(pushControllerProvider).available, isFalse);
  });

  test('the server switch off: nothing shown, nothing registered', () async {
    http.routes['/api/v1/push/capabilities'] = const FakeResponse.json(200, {'available': false});
    push.permissionNow = PushPermission.granted;
    final container = await signedIn();
    expect(container.read(pushControllerProvider).available, isFalse);
    expect(http.to('/api/v1/me/devices'), isEmpty);
  });

  test('a build without Firebase values has no push', () {
    expect(FirebaseValues.resolve(projectId: 'p', senderId: '1', appId: 'a', apiKey: ''), isNull);
    expect(FirebaseValues.resolve(projectId: ' p ', senderId: '1', appId: 'a', apiKey: 'k')?.projectId, 'p');
    expect(const NoPushService().supported, isFalse);
  });

  test('a notification payload is read for its ids only', () {
    final event = PushEvent.fromData({'kind': 'MESSAGE', 'conversationId': 'c1'});
    expect(event?.conversationId, 'c1');
    expect(PushEvent.fromData({'conversationId': 'c1'}), isNull);
  });
}

/// The token the controller remembers for sign-out.
final sharedPreferencesProviderForTest = Provider<String?>(
  (ref) => ref.watch(sharedPreferencesProvider).getString(pushTokenKey),
);
