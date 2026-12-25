import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// What the phone's notification system says about AutoX.
enum PushPermission { granted, denied }

/// A notification the person tapped, or one that arrived with the app open: ids only, as the
/// server sends them (docs/features-plan.md, 4.4).
@immutable
class PushEvent {
  const PushEvent({required this.kind, this.conversationId, this.listingId});

  /// `MESSAGE`, or another kind the server adds later.
  final String kind;
  final String? conversationId;
  final String? listingId;

  /// Null for a payload this version does not know.
  static PushEvent? fromData(Map<String, Object?> data) {
    final kind = data['kind'];
    if (kind is! String || kind.isEmpty) {
      return null;
    }
    final conversation = data['conversationId'];
    final listing = data['listingId'];
    return PushEvent(
      kind: kind,
      conversationId: conversation is String && conversation.isNotEmpty ? conversation : null,
      listingId: listing is String && listing.isNotEmpty ? listing : null,
    );
  }
}

/// The phone's side of push: Firebase Cloud Messaging in a build that was given the Firebase
/// values, nothing otherwise, a fake in tests. The rest of the app only sees this.
abstract class PushService {
  /// False when this build has no Firebase values: no switch is shown, nothing is asked.
  bool get supported;

  Future<PushPermission> permission();

  /// Android 13+ shows its prompt; older versions answer granted at once.
  Future<PushPermission> requestPermission();

  /// This phone's registration token, created on first call. Null when it cannot be had.
  Future<String?> token();

  Stream<String> get tokenRefreshes;

  /// Notifications tapped while the app was in the background.
  Stream<PushEvent> get opened;

  /// The notification that started the app, if one did.
  Future<PushEvent?> initialEvent();

  /// Notifications that arrived with the app in the foreground: no system notification then.
  Stream<PushEvent> get foreground;

  /// At sign-out: the token stops working, so even a phone that could not tell the server is
  /// never notified again for this account.
  Future<void> deleteToken();

  /// Opens Android's notification settings for AutoX: the only way back once the person refused the
  /// prompt, which Android then stops showing. False when they could not be opened.
  Future<bool> openSystemSettings();
}

/// A build without Firebase values: push is simply absent.
class NoPushService implements PushService {
  const NoPushService();

  @override
  bool get supported => false;

  @override
  Future<PushPermission> permission() async => PushPermission.denied;

  @override
  Future<PushPermission> requestPermission() async => PushPermission.denied;

  @override
  Future<String?> token() async => null;

  @override
  Stream<String> get tokenRefreshes => const Stream.empty();

  @override
  Stream<PushEvent> get opened => const Stream.empty();

  @override
  Future<PushEvent?> initialEvent() async => null;

  @override
  Stream<PushEvent> get foreground => const Stream.empty();

  @override
  Future<void> deleteToken() async {}

  @override
  Future<bool> openSystemSettings() async => false;
}

/// Overridden in `main` once Firebase is started; tests put a fake here.
final pushServiceProvider = Provider<PushService>((ref) => const NoPushService());
