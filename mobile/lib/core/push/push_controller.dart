import 'dart:async';

import 'package:autox_api/autox_api.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../features/search/recent_searches.dart' show sharedPreferencesProvider;
import '../api/api_providers.dart';
import '../auth/session.dart';
import '../auth/sign_out_hooks.dart';
import 'push_service.dart';

/// The token this phone last registered for the signed-in account: what sign-out removes.
const pushTokenKey = 'autox.push.token';

/// Whether the notification prompt was already shown after a first message: it is asked once
/// there, and from then on only from Compte → Notifications.
const pushAskedKey = 'autox.push.asked';

/// The app's version as the build names it (`--dart-define=AUTOX_APP_VERSION`, the release job's
/// tag); shown in the person's data export beside the phone's registration date.
const appVersion = String.fromEnvironment('AUTOX_APP_VERSION', defaultValue: 'dev');

/// What Compte → Notifications shows.
@immutable
class PushState {
  const PushState({
    this.available = false,
    this.permission = PushPermission.denied,
    this.messagesPush = true,
    this.priceDropPush = true,
    this.blocked = false,
  });

  /// The build has Firebase, the server has push on, and someone is signed in.
  final bool available;
  final PushPermission permission;

  /// The account's switch, as the server keeps it.
  final bool messagesPush;

  /// The account's switch for favourites' price drops, as the server keeps it.
  final bool priceDropPush;

  /// The person said no to the system prompt: Android will not ask again, so the switch says
  /// where to turn notifications on instead.
  final bool blocked;

  /// What the switch shows: on only when both the account and the phone allow it.
  bool get messagesOn => messagesPush && permission == PushPermission.granted;

  /// The same for price drops.
  bool get priceDropsOn => priceDropPush && permission == PushPermission.granted;

  PushState copyWith({
    bool? available,
    PushPermission? permission,
    bool? messagesPush,
    bool? priceDropPush,
    bool? blocked,
  }) => PushState(
    available: available ?? this.available,
    permission: permission ?? this.permission,
    messagesPush: messagesPush ?? this.messagesPush,
    priceDropPush: priceDropPush ?? this.priceDropPush,
    blocked: blocked ?? this.blocked,
  );
}

/// Push for the signed-in account (docs/features-plan.md, 4.3): the phone is registered after
/// sign-in when notifications are allowed, again when its token changes, and removed at sign-out.
/// Nothing at all in a build without Firebase, or while the server's switch is off.
class PushController extends Notifier<PushState> {
  StreamSubscription<String>? _refreshes;

  PushService get _service => ref.read(pushServiceProvider);
  PushApi get _api => ref.read(autoxApiProvider).getPushApi();

  @override
  PushState build() {
    ref.listen(sessionProvider, (previous, next) {
      if (next is SignedIn && previous is! SignedIn) {
        unawaited(sync());
      } else if (next is! SignedIn && previous is SignedIn) {
        state = const PushState();
      }
    });
    final hooks = ref.read(signOutHooksProvider);
    final unhooks = [hooks.onSigningOut(signingOut), hooks.onAccountDeleted(accountDeleted)];
    ref.onDispose(() {
      _refreshes?.cancel();
      for (final unhook in unhooks) {
        unhook();
      }
    });
    if (ref.read(sessionProvider) is SignedIn) {
      Future.microtask(sync);
    }
    return const PushState();
  }

  /// Reads the server's switch and this phone's permission, and registers the phone if both allow it.
  Future<void> sync() async {
    if (!_service.supported || ref.read(sessionProvider) is! SignedIn) {
      return;
    }
    try {
      final capabilities = (await _api.pushCapabilities()).data;
      if (capabilities?.available != true) {
        return;
      }
      final settings = (await _api.notificationSettings()).data;
      final permission = await _service.permission();
      if (!ref.mounted || ref.read(sessionProvider) is! SignedIn) {
        return;
      }
      state = state.copyWith(
        available: true,
        permission: permission,
        messagesPush: settings?.messagesPush ?? true,
        priceDropPush: settings?.priceDropPush ?? true,
      );
      if (permission == PushPermission.granted) {
        await _register();
      }
    } on Object {
      // Offline, or the server asleep: the next sign-in or app start tries again.
    }
  }

  /// After the person's first message: the moment a notification is obviously useful. Asked once.
  Future<void> afterMessageSent() async {
    final preferences = ref.read(sharedPreferencesProvider);
    if (!state.available ||
        state.permission == PushPermission.granted ||
        (preferences.getBool(pushAskedKey) ?? false)) {
      return;
    }
    await preferences.setBool(pushAskedKey, true);
    await _ask();
  }

  /// Compte → Notifications → « Autoriser »: the system prompt, on request.
  Future<void> askPermission() async {
    if (!state.available || state.permission == PushPermission.granted) {
      return;
    }
    await ref.read(sharedPreferencesProvider).setBool(pushAskedKey, true);
    await _ask();
  }

  /// Compte → Notifications → « Ouvrir les réglages », once the prompt was refused.
  Future<bool> openSystemSettings() => _service.openSystemSettings();

  /// When the app comes back to the foreground: the person may have changed the setting in
  /// Android's settings meanwhile. Registers the phone if notifications are now allowed.
  Future<void> refreshPermission() async {
    if (!state.available) {
      return;
    }
    final permission = await _service.permission();
    if (!ref.mounted || permission == state.permission) {
      return;
    }
    final granted = permission == PushPermission.granted;
    state = state.copyWith(permission: permission, blocked: granted ? false : state.blocked);
    if (granted) {
      await _register();
    }
  }

  /// Compte → Notifications → « Nouveaux messages ».
  Future<void> setMessagesPush(bool on) => _setSwitch(
    on,
    read: (state) => state.messagesPush,
    write: (state, value) => state.copyWith(messagesPush: value),
    update: NotificationSettingsUpdate(messagesPush: on),
    saved: (settings) => settings.messagesPush,
  );

  /// Compte → Notifications → « Baisses de prix ».
  Future<void> setPriceDropPush(bool on) => _setSwitch(
    on,
    read: (state) => state.priceDropPush,
    write: (state, value) => state.copyWith(priceDropPush: value),
    update: NotificationSettingsUpdate(priceDropPush: on),
    saved: (settings) => settings.priceDropPush,
  );

  /// One of the phone's switches: turning it on asks for the permission first if needed.
  Future<void> _setSwitch(
    bool on, {
    required bool Function(PushState) read,
    required PushState Function(PushState, bool) write,
    required NotificationSettingsUpdate update,
    required bool Function(NotificationSettings) saved,
  }) async {
    if (!state.available) {
      return;
    }
    if (on && state.permission != PushPermission.granted) {
      await ref.read(sharedPreferencesProvider).setBool(pushAskedKey, true);
      if (!await _ask()) {
        return;
      }
    }
    final previous = read(state);
    state = write(state, on);
    try {
      final settings = (await _api.updateNotificationSettings(notificationSettingsUpdate: update)).data;
      if (ref.mounted && settings != null) {
        state = write(state, saved(settings));
      }
    } on Object {
      if (ref.mounted) {
        state = write(state, previous);
      }
      rethrow;
    }
  }

  /// Sign-out, before the session is cleared: the server forgets this phone for the account, and
  /// the token itself is deleted, so even an offline sign-out ends the notifications.
  Future<void> signingOut() async {
    final preferences = ref.read(sharedPreferencesProvider);
    final token = preferences.getString(pushTokenKey);
    await _refreshes?.cancel();
    _refreshes = null;
    if (token != null) {
      try {
        await _api
            .removePushDevice(pushDeviceRemoval: PushDeviceRemoval(token: token))
            .timeout(const Duration(seconds: 5));
      } on Object {
        // Offline or the switch off since: deleting the token below still ends it.
      }
      await preferences.remove(pushTokenKey);
    }
    if (_service.supported) {
      await _service.deleteToken();
    }
  }

  /// After the account was deleted: the server already removed its phones.
  Future<void> accountDeleted() async {
    await _refreshes?.cancel();
    _refreshes = null;
    await ref.read(sharedPreferencesProvider).remove(pushTokenKey);
    if (_service.supported) {
      await _service.deleteToken();
    }
  }

  Future<bool> _ask() async {
    final permission = await _service.requestPermission();
    if (!ref.mounted) {
      return false;
    }
    final granted = permission == PushPermission.granted;
    state = state.copyWith(permission: permission, blocked: !granted);
    if (granted) {
      await _register();
    }
    return granted;
  }

  Future<void> _register() async {
    final token = await _service.token();
    if (token == null || !ref.mounted) {
      return;
    }
    await _send(token);
    _refreshes ??= _service.tokenRefreshes.listen((fresh) => unawaited(_send(fresh)));
  }

  Future<void> _send(String token) async {
    if (ref.read(sessionProvider) is! SignedIn) {
      return;
    }
    try {
      await _api.registerPushDevice(
        pushDeviceRequest: PushDeviceRequest(token: token, appVersion: appVersion),
      );
      await ref.read(sharedPreferencesProvider).setString(pushTokenKey, token);
    } on Object {
      // Tried again at the next app start.
    }
  }
}

final pushControllerProvider = NotifierProvider<PushController, PushState>(PushController.new);
