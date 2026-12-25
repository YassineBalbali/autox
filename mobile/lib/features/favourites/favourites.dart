import 'dart:convert';

import 'dart:math' as math;

import 'package:autox_api/autox_api.dart'
    show AccountFavourite, ImageVariantView, PublicListingDetail, PublicListingSummary, SellerCard;
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../search/recent_searches.dart' show sharedPreferencesProvider;

/// The storage key, the web's (`autox.favourites`), though the two never share storage.
const favouritesKey = 'autox.favourites';

/// Most favourites one phone keeps: the web's `FAVOURITES_LIMIT`, which
/// `test/features/favourites/favourites_test.dart` reads from `favourites.ts`. Past it, the
/// oldest goes, as on the web.
const favouritesLimit = 200;

/// One saved listing: when, and the listing as it was then — what the Favoris tab shows at once,
/// and still shows without a network, while it asks for the listing as it is now.
class Favourite {
  const Favourite({required this.id, required this.savedAt, required this.listing, this.owner});

  final String id;
  final DateTime savedAt;
  final PublicListingSummary listing;

  /// The account this favourite belongs to: the one signed in when it was saved, or whose list it
  /// came from. Null for one saved while nobody was signed in. The merge at sign-in hands an account
  /// only its own and the ownerless ones, never another account's ([mergeableBy]).
  final String? owner;

  /// What [owner] reads as for an entry stored before favourites had owners: it may be an earlier
  /// account's list, so no account receives it at a merge. Entries written now always carry `owner`,
  /// null for one saved signed out.
  static const unknownOwner = '?';

  /// Whether the merge at sign-in may give this favourite to [account].
  bool mergeableBy(String account) => owner == null || owner == account;

  Map<String, Object?> toJson() => {
    'id': id,
    'savedAt': savedAt.toUtc().toIso8601String(),
    'listing': listing.toJson(),
    'owner': owner,
  };

  /// Null for anything that is not an entry this code wrote.
  static Favourite? fromJson(Object? json) {
    if (json is! Map) {
      return null;
    }
    final id = json['id'];
    final savedAt = json['savedAt'] is String ? DateTime.tryParse(json['savedAt'] as String) : null;
    final listing = json['listing'];
    if (id is! String || id.isEmpty || savedAt == null || listing is! Map) {
      return null;
    }
    try {
      return Favourite(
        id: id,
        savedAt: savedAt,
        listing: PublicListingSummary.fromJson(listing.cast<String, dynamic>()),
        owner: !json.containsKey('owner')
            ? unknownOwner
            : json['owner'] is String
            ? json['owner'] as String
            : null,
      );
    } on Object {
      return null;
    }
  }
}

/// A heart pressed or released on this phone: what the account's copy follows.
typedef FavouriteChangeListener = void Function({required bool added, required String id});

/// The listings marked with the heart on this phone — the web's `Favourites`. Most recently saved
/// first. When the server keeps favourites on the account and someone is signed in,
/// `AccountFavourites` merges them at sign-in ([adopt]) and follows each change ([onChange]).
class Favourites extends Notifier<List<Favourite>> {
  /// Told of each heart pressed or released here, not of [adopt].
  FavouriteChangeListener? onChange;

  /// The id of the account signed in, kept up to date by `AccountFavourites`: the [Favourite.owner]
  /// of a heart pressed now. Null while nobody is.
  String? account;

  @override
  List<Favourite> build() => _read();

  bool has(String id) => state.any((favourite) => favourite.id == id);

  /// Saves [listing], or forgets it if it was saved. Returns whether it is saved now.
  bool toggle(PublicListingSummary listing, {DateTime? now}) {
    final id = listing.id;
    if (id == null || id.isEmpty) {
      return false;
    }
    if (has(id)) {
      remove(id);
      return false;
    }
    final entry = Favourite(id: id, savedAt: now ?? DateTime.now(), listing: listing, owner: account);
    _write([entry, ...state].take(favouritesLimit).toList());
    onChange?.call(added: true, id: id);
    return true;
  }

  void remove(String id) {
    _write(state.where((favourite) => favourite.id != id).toList());
    onChange?.call(added: false, id: id);
  }

  /// The account's favourites become this phone's, after the merge at sign-in. What this phone kept
  /// of a listing stays; one saved on another device starts as its id and the account's price (the
  /// reference for « Prix en baisse »), and the card fills in once the listing is fetched.
  void adopt(List<AccountFavourite> favourites, {required String owner}) {
    final kept = {for (final favourite in state) favourite.id: favourite.listing};
    _write([
      for (final favourite in favourites.take(favouritesLimit))
        Favourite(
          id: favourite.listingId,
          savedAt: favourite.savedAt,
          owner: owner,
          listing:
              kept[favourite.listingId] ??
              PublicListingSummary(
                id: favourite.listingId,
                priceAmount: favourite.savedPriceAmount,
                currencyCode: favourite.savedCurrencyCode,
              ),
        ),
    ]);
  }

  /// Forgets every favourite on this phone, at the sign-out of an account whose list they were: the
  /// account keeps them, and the next person to use the phone starts with none.
  Future<void> clear() async {
    state = const [];
    await ref.read(sharedPreferencesProvider).remove(favouritesKey);
  }

  List<Favourite> _read() {
    final raw = ref.read(sharedPreferencesProvider).getString(favouritesKey);
    if (raw == null) {
      return const [];
    }
    try {
      final parsed = jsonDecode(raw);
      if (parsed is! List) {
        return const [];
      }
      // Whatever is stored was written by an earlier version, or by hand: validated, not trusted.
      final seen = <String>{};
      final entries = [
        for (final item in parsed.map(Favourite.fromJson))
          if (item != null && seen.add(item.id)) item,
      ]..sort((a, b) => b.savedAt.compareTo(a.savedAt));
      return List.unmodifiable(entries.take(favouritesLimit));
    } on FormatException {
      return const [];
    }
  }

  void _write(List<Favourite> entries) {
    state = List.unmodifiable(entries);
    // Not awaited: the hearts are already right, and a failed write only costs the memory of it.
    ref
        .read(sharedPreferencesProvider)
        .setString(favouritesKey, jsonEncode([for (final entry in entries) entry.toJson()]))
        .ignore();
  }
}

final favouritesProvider = NotifierProvider<Favourites, List<Favourite>>(Favourites.new);

/// Whether the listing [id] is saved, for one heart.
final isFavouriteProvider = Provider.family<bool, String>(
  (ref, id) => ref.watch(favouritesProvider).any((favourite) => favourite.id == id),
);

/// The price kept with a favourite and its price now, when it went down enough to say « Prix en
/// baisse »: at least 2 % and at least 100 of the currency, the rule of the server's price-drop
/// alerts and of the web's `priceDrop`. A sale's price only: a lease is read by its monthly payment.
({int was, int now})? priceDrop(PublicListingSummary kept, PublicListingSummary now, {int minorUnit = 2}) {
  final was = kept.priceAmount;
  final current = now.priceAmount;
  if (kept.leasing != null || now.leasing != null || was == null || current == null) {
    return null;
  }
  if (kept.currencyCode != null && kept.currencyCode != now.currencyCode) {
    return null;
  }
  final threshold = math.max((was * 2 / 100).ceil(), 100 * math.pow(10, minorUnit).toInt());
  return was - current >= threshold ? (was: was, now: current) : null;
}

/// A listing's page as a search result: what the Favoris tab keeps of a listing saved from its
/// page, and how it shows a saved listing as it is now.
PublicListingSummary summaryOfDetail(PublicListingDetail listing) {
  final vehicle = listing.vehicle;
  final location = listing.location;
  final seller = listing.seller;
  final images = [...?listing.images]..sort((a, b) => (a.position ?? 0).compareTo(b.position ?? 0));
  final cover = images
      .map((image) => image.variants ?? const {})
      .firstWhere(
        (variants) => variants['CARD']?.url != null || variants['THUMBNAIL']?.url != null,
        orElse: () => const {},
      );
  return PublicListingSummary(
    id: listing.id,
    title: listing.title,
    priceAmount: listing.priceAmount,
    currencyCode: listing.currencyCode,
    priceNegotiable: listing.priceNegotiable,
    make: vehicle?.make,
    model: vehicle?.model,
    version: vehicle?.version,
    firstRegistrationYear: vehicle?.firstRegistrationYear,
    firstRegistrationMonth: vehicle?.firstRegistrationMonth,
    mileageKm: listing.mileageKm,
    fuelType: vehicle?.fuelType?.value,
    gearbox: vehicle?.gearbox?.value,
    bodyType: vehicle?.bodyType?.value,
    drivetrain: vehicle?.drivetrain?.value,
    powerHp: vehicle?.powerHp,
    condition: listing.condition,
    countryCode: location?.countryCode,
    city: location?.city,
    postalCode: location?.postalCode,
    seller: seller == null
        ? null
        : SellerCard(id: seller.id, displayName: seller.displayName, role: seller.role, verified: seller.verified),
    coverImage: {
      for (final size in const ['CARD', 'THUMBNAIL'])
        if (cover[size]?.url != null)
          size: ImageVariantView(url: cover[size]!.url, width: cover[size]!.width, height: cover[size]!.height),
    },
    photoCount: images.length,
    priceIndicator: listing.priceIndicator,
    publishedAt: listing.publishedAt,
    damage: listing.damage,
    leasing: listing.leasing,
    soldNew: listing.soldNew,
  );
}
