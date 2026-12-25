import 'package:firebase_core/firebase_core.dart';
import 'package:firebase_messaging/firebase_messaging.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import 'push_service.dart';

/// The Firebase project this build talks to, from `--dart-define` (docs/firebase-setup.md, step 4).
/// Not secrets, but kept out of the repository so the repository does not choose the project.
@immutable
class FirebaseValues {
  const FirebaseValues({required this.projectId, required this.senderId, required this.appId, required this.apiKey});

  final String projectId;
  final String senderId;
  final String appId;
  final String apiKey;

  /// Null unless all four are set: a build without them has no push, and everything else works.
  static FirebaseValues? fromEnvironment() => resolve(
    projectId: const String.fromEnvironment('AUTOX_FIREBASE_PROJECT_ID'),
    senderId: const String.fromEnvironment('AUTOX_FIREBASE_SENDER_ID'),
    appId: const String.fromEnvironment('AUTOX_FIREBASE_APP_ID'),
    apiKey: const String.fromEnvironment('AUTOX_FIREBASE_API_KEY'),
  );

  static FirebaseValues? resolve({
    required String projectId,
    required String senderId,
    required String appId,
    required String apiKey,
  }) {
    final values = [projectId, senderId, appId, apiKey].map((value) => value.trim()).toList();
    if (values.any((value) => value.isEmpty)) {
      return null;
    }
    return FirebaseValues(projectId: values[0], senderId: values[1], appId: values[2], apiKey: values[3]);
  }
}

// The registration-token API is deprecated in firebase_messaging 17 in favour of registration by
// Firebase Installation ID, which turns the token API off and needs a different target on the
// server. The token API is what FCM's HTTP v1 send documents and what the API uses; it is kept
// until the server moves too.
// ignore_for_file: deprecated_member_use

/// Firebase Cloud Messaging, for delivery only: `firebase_core` and `firebase_messaging`, nothing
/// else. Automatic token creation stays off (the manifest says so too): a token is asked for only
/// once the person is signed in and has allowed notifications.
class FirebasePushService implements PushService {
  FirebasePushService._(this._messaging);

  final FirebaseMessaging _messaging;

  /// Starts Firebase with [values]. Null if it cannot start: the app then runs without push
  /// rather than not at all.
  static Future<PushService> start(FirebaseValues values) async {
    try {
      await Firebase.initializeApp(
        options: FirebaseOptions(
          apiKey: values.apiKey,
          appId: values.appId,
          messagingSenderId: values.senderId,
          projectId: values.projectId,
        ),
      );
      final messaging = FirebaseMessaging.instance;
      await messaging.setAutoInitEnabled(false);
      return FirebasePushService._(messaging);
    } on Object catch (error) {
      debugPrint('Push unavailable: Firebase did not start (${error.runtimeType})');
      return const NoPushService();
    }
  }

  @override
  bool get supported => true;

  @override
  Future<PushPermission> permission() async => _of((await _messaging.getNotificationSettings()).authorizationStatus);

  @override
  Future<PushPermission> requestPermission() async => _of((await _messaging.requestPermission()).authorizationStatus);

  @override
  Future<String?> token() async {
    try {
      return await _messaging.getToken();
    } on Object {
      // No Google Play services, or no network: no push on this phone for now.
      return null;
    }
  }

  @override
  Stream<String> get tokenRefreshes => _messaging.onTokenRefresh;

  @override
  Stream<PushEvent> get opened => FirebaseMessaging.onMessageOpenedApp.map(_event).where((e) => e != null).cast();

  @override
  Future<PushEvent?> initialEvent() async {
    final message = await _messaging.getInitialMessage();
    return message == null ? null : _event(message);
  }

  @override
  Stream<PushEvent> get foreground => FirebaseMessaging.onMessage.map(_event).where((e) => e != null).cast();

  @override
  Future<void> deleteToken() async {
    try {
      await _messaging.deleteToken();
    } on Object {
      // Offline: the server-side removal, or FCM's own expiry, still ends it.
    }
  }

  /// Answered by `MainActivity`: Android's notification settings for this app.
  static const _settings = MethodChannel('autox/notification-settings');

  @override
  Future<bool> openSystemSettings() async {
    try {
      return await _settings.invokeMethod<bool>('open') ?? false;
    } on Object {
      return false;
    }
  }

  static PushEvent? _event(RemoteMessage message) => PushEvent.fromData(message.data.cast<String, Object?>());

  static PushPermission _of(AuthorizationStatus status) => switch (status) {
    AuthorizationStatus.authorized || AuthorizationStatus.provisional => PushPermission.granted,
    _ => PushPermission.denied,
  };
}
