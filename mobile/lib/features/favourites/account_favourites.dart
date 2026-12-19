import 'dart:async';

import 'package:autox_api/autox_api.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/api/api_providers.dart';
import '../../core/auth/session.dart';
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
/// server has them, this phone's favourites join the account's (a union, the newest 200 kept) and
/// the result becomes this phone's list. While signed in, each heart follows to the account; a
/// failure is not retried, the next sign-in's merge catches it up. Signed out, favourites stay on
/// the phone, as before.
class AccountFavourites extends Notifier<AccountFavouritesState> {
  FavouritesApi get _api => ref.read(autoxApiProvider).getFavouritesApi();
  PushApi get _settings => ref.read(autoxApiProvider).getPushApi();
  bool _merging = false;

  @override
  AccountFavouritesState build() {
    ref.listen(sessionProvider, (previous, next) {
      if (next is SignedIn && previous is! SignedIn) {
        unawaited(merge());
      } else if (next is! SignedIn && previous is SignedIn) {
        state = const AccountFavouritesState();
      }
    });
    final favourites = ref.read(favouritesProvider.notifier);
    favourites.onChange = _follow;
    ref.onDispose(() {
      if (favourites.onChange == _follow) {
        favourites.onChange = null;
      }
    });
    if (ref.read(sessionProvider) is SignedIn) {
      Future.microtask(merge);
    }
    return const AccountFavouritesState();
  }

  /// The merge at sign-in. Nothing while the server keeps favourites on devices only.
  Future<void> merge() async {
    if (_merging || state.synced || ref.read(sessionProvider) is! SignedIn) {
      return;
    }
    _merging = true;
    try {
      final capabilities = (await _api.favouritesCapabilities()).data;
      if (capabilities?.available != true) {
        return;
      }
      final device = ref.read(favouritesProvider);
      final account = (await _api.listMyFavourites()).data ?? const <AccountFavourite>[];
      final before = {for (final favourite in account) favourite.listingId};
      final after =
          (await _api.mergeMyFavourites(
            favouriteMergeRequest: FavouriteMergeRequest(items: [for (final entry in device) mergeItemOf(entry)]),
          )).data ??
          const <AccountFavourite>[];
      if (!ref.mounted || ref.read(sessionProvider) is! SignedIn) {
        return;
      }
      final kept = {for (final favourite in after) favourite.listingId};
      ref.read(favouritesProvider.notifier).adopt(after);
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
