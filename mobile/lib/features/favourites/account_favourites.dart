import 'dart:async';

import 'package:autox_api/autox_api.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/api/api_providers.dart';
import '../../core/auth/session.dart';
import '../../core/auth/sign_out_hooks.dart';
import 'favourites.dart';

/// Whether the Favoris tab is the account's, and how many of this phone's joined it at sign-in.
@immutable
class AccountFavouritesState {
  const AccountFavouritesState({this.synced = false, this.added = 0, this.priceDropEmail = false});

  final bool synced;
  final int added;

  /// The opt-in daily e-mail of price drops (D11), as the server keeps it. Off by default.
  final bool priceDropEmail;

  AccountFavouritesState copyWith({bool? priceDropEmail}) =>
      AccountFavouritesState(synced: synced, added: added, priceDropEmail: priceDropEmail ?? this.priceDropEmail);

  /// The one line the Favoris tab shows about it, or null while the list is this phone's only.
  String? get notice {
    if (!synced) {
      return null;
    }
    return switch (added) {
      0 => 'Vos favoris sont enregistrés sur votre compte.',
      1 => 'Le favori de ce téléphone a rejoint votre compte.',
      _ => '$added favoris de ce téléphone ont rejoint votre compte.',
    };
  }
}

/// Favourites on the account (features M3) — the web's `AccountFavourites`. At sign-in, when the
/// server has them, this phone's favourites that are the account's own or nobody's (saved while
/// signed out) join the account's (a union, the newest 200 kept) and the result becomes this
/// phone's list. While signed in, each
/// heart follows to the account; a failure is not retried, the next sign-in's merge catches it up.
///
/// At sign-out (or when the session ends on its own), a list that was the account's is cleared from
/// the phone: the account keeps it, and the next person to sign in on this phone must not receive
/// it. A favourite carries its [Favourite.owner], and the merge never gives one to another account,
/// so even a list that could not be cleared (the merge never succeeded) does not reach it. With the server keeping favourites on
/// devices only, nothing is merged and nothing is cleared, as before.
class AccountFavourites extends Notifier<AccountFavouritesState> {
  FavouritesApi get _api => ref.read(autoxApiProvider).getFavouritesApi();
  PushApi get _settings => ref.read(autoxApiProvider).getPushApi();
  bool _merging = false;

  @override
  AccountFavouritesState build() {
    final favourites = ref.read(favouritesProvider.notifier);
    ref.listen(sessionProvider, (previous, next) {
      favourites.account = _accountOf(next);
      if (next is SignedIn && previous is! SignedIn) {
        unawaited(merge());
      } else if (next is! SignedIn && previous is SignedIn) {
        // Already done by the hook below for a sign-out; this covers an expired or refused session.
        if (state.synced) {
          unawaited(favourites.clear());
        }
        state = const AccountFavouritesState();
      }
    });
    favourites.account = _accountOf(ref.read(sessionProvider));
    favourites.onChange = _follow;
    final hooks = ref.read(signOutHooksProvider);
    final removeSigningOut = hooks.onSigningOut(_forgetAccountList);
    final removeAccountDeleted = hooks.onAccountDeleted(_forgetAccountList);
    ref.onDispose(() {
      removeSigningOut();
      removeAccountDeleted();
      if (favourites.onChange == _follow) {
        favourites.onChange = null;
      }
    });
    if (ref.read(sessionProvider) is SignedIn) {
      Future.microtask(merge);
    }
    return const AccountFavouritesState();
  }

  static String? _accountOf(AuthState session) => session is SignedIn ? session.user.id : null;

  /// Awaited before the session ends, so the cleared list is written before the app can be closed.
  Future<void> _forgetAccountList() async {
    if (state.synced) {
      await ref.read(favouritesProvider.notifier).clear();
    }
  }

  /// The merge at sign-in, of this phone's favourites that are the account's or nobody's. Nothing
  /// while the server keeps favourites on devices only.
  Future<void> merge() async {
    final owner = _accountOf(ref.read(sessionProvider));
    if (_merging || state.synced || owner == null) {
      return;
    }
    _merging = true;
    try {
      final capabilities = (await _api.favouritesCapabilities()).data;
      if (capabilities?.available != true) {
        return;
      }
      final device = [
        for (final entry in ref.read(favouritesProvider))
          if (entry.mergeableBy(owner)) entry,
      ];
      final account = (await _api.listMyFavourites()).data ?? const <AccountFavourite>[];
      final before = {for (final favourite in account) favourite.listingId};
      final after =
          (await _api.mergeMyFavourites(
            favouriteMergeRequest: FavouriteMergeRequest(items: [for (final entry in device) mergeItemOf(entry)]),
          )).data ??
          const <AccountFavourite>[];
      if (!ref.mounted || _accountOf(ref.read(sessionProvider)) != owner) {
        return;
      }
      final kept = {for (final favourite in after) favourite.listingId};
      ref.read(favouritesProvider.notifier).adopt(after, owner: owner);
      state = AccountFavouritesState(
        synced: true,
        added: device.where((entry) => kept.contains(entry.id) && !before.contains(entry.id)).length,
      );
      final settings = (await _settings.notificationSettings()).data;
      if (ref.mounted && state.synced && settings != null) {
        state = state.copyWith(priceDropEmail: settings.priceDropEmail);
      }
    } on Object {
      // Offline, or the server asleep: the next sign-in or app start tries again.
    } finally {
      _merging = false;
    }
  }

  /// Compte → Notifications → « Baisses de prix par e-mail ». Rethrows a failure, the switch put back.
  Future<void> setPriceDropEmail(bool on) async {
    if (!state.synced) {
      return;
    }
    final previous = state.priceDropEmail;
    state = state.copyWith(priceDropEmail: on);
    try {
      final saved = (await _settings.updateNotificationSettings(
        notificationSettingsUpdate: NotificationSettingsUpdate(priceDropEmail: on),
      )).data;
      if (ref.mounted && saved != null) {
        state = state.copyWith(priceDropEmail: saved.priceDropEmail);
      }
    } on Object {
      if (ref.mounted) {
        state = state.copyWith(priceDropEmail: previous);
      }
      rethrow;
    }
  }

  void _follow({required bool added, required String id}) {
    if (!state.synced || ref.read(sessionProvider) is! SignedIn) {
      return;
    }
    // A listing gone offline cannot be added: the account simply does not follow it.
    final request = added ? _api.addMyFavourite(listingId: id) : _api.removeMyFavourite(listingId: id);
    unawaited(request.then<void>((_) {}, onError: (Object _) {}));
  }
}

final accountFavouritesProvider = NotifierProvider<AccountFavourites, AccountFavouritesState>(AccountFavourites.new);

/// A favourite as the merge takes it: its date, and the price it was saved at (none for a lease).
FavouriteMergeItem mergeItemOf(Favourite entry) {
  final listing = entry.listing;
  final priced = listing.leasing == null && listing.priceAmount != null && listing.currencyCode != null;
  return FavouriteMergeItem(
    listingId: entry.id,
    savedAt: entry.savedAt.toUtc(),
    savedPriceAmount: priced ? listing.priceAmount : null,
    savedCurrencyCode: priced ? listing.currencyCode : null,
  );
}
