import 'dart:async';

import 'package:autox/core/push/push_service.dart';

/// The phone's notification system, faked: a permission the test sets, the prompt's answer, a
/// token, and streams the test can push events into.
class FakePushService implements PushService {
  FakePushService({
    this.permissionNow = PushPermission.denied,
    this.answer = PushPermission.granted,
    this.currentToken = 'fcm-token-1',
  });

  PushPermission permissionNow;

  /// What the system prompt answers.
  PushPermission answer;
  String? currentToken;
  int prompts = 0;
  int deletions = 0;
  int settingsOpened = 0;
  PushEvent? initial;

  final refreshes = StreamController<String>.broadcast();
  final taps = StreamController<PushEvent>.broadcast();
  final arrivals = StreamController<PushEvent>.broadcast();

  @override
  bool get supported => true;

  @override
  Future<PushPermission> permission() async => permissionNow;

  @override
  Future<PushPermission> requestPermission() async {
    prompts++;
    permissionNow = answer;
    return answer;
  }

  @override
  Future<String?> token() async => currentToken;

  @override
  Stream<String> get tokenRefreshes => refreshes.stream;

  @override
  Stream<PushEvent> get opened => taps.stream;

  @override
  Future<PushEvent?> initialEvent() async => initial;

  @override
  Stream<PushEvent> get foreground => arrivals.stream;

  @override
  Future<void> deleteToken() async {
    deletions++;
    currentToken = null;
  }

  @override
  Future<bool> openSystemSettings() async {
    settingsOpened++;
    return true;
  }
}
