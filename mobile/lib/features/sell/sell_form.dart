import 'dart:convert';

import 'package:autox_api/autox_api.dart'
    show
        BodyType,
        CreateListingRequest,
        DamageDeclaration,
        DamageType,
        FuelType,
        Gearbox,
        ImageResponse,
        ImageVariantView,
        PublicListingSummary,
        UpdateListingRequest,
        VehicleCondition;
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../search/recent_searches.dart' show sharedPreferencesProvider;

/// The storage key, the web's (`autox.sell-draft`), though the two never share storage.
const sellDraftKey = 'autox.sell-draft';

/// The six steps, in the web's order: the server's draft is created at the end of [price], since a
/// listing needs a price and a place, and photos go to a listing.
enum SellStep {
  vehicle('Véhicule'),
  details('Détails'),
  price('Prix'),
  photos('Photos'),
  description('Description'),
  summary('Récapitulatif');

  const SellStep(this.title);

  final String title;

  /// One short « Conseil » per step, the web's.
  String get tip => switch (this) {
    vehicle => 'Choisissez la marque et le modèle dans la liste quand ils y sont : l’annonce peut être estimée et comparée aux autres.',
    details => 'Déclarez un dommage tel qu’il est : il s’affiche avant le prix, et un acheteur qui se déplace sait déjà ce qu’il vient voir.',
    price => 'Un écart important avec le marché gagne à être expliqué dans la description.',
    photos => 'La première photo est celle des résultats : une vue de trois quarts avant, en plein jour. Ensuite l’intérieur, le compteur et les défauts éventuels.',
    description => 'Entretien, nombre de propriétaires, options, ce qui reste à prévoir : ce qui est écrit ici évite les mêmes questions dans la messagerie.',
    summary => 'Relisez l’annonce comme un acheteur. Elle reste modifiable après sa mise en ligne.',
  };
}

/// What the seller has typed, every step. Plain values, so it is kept as JSON on the phone.
class SellForm {
  SellForm();

  String? makeId;
  String makeName = '';
  String makeText = '';
  String? modelId;
  String modelName = '';
  String modelText = '';
  String version = '';
  int? year;
  int? mileage;
  String? fuel;
  int? power;
  String? gearbox;
  String? body;
  String condition = 'USED';
  bool damaged = false;
  Set<String> damageTypes = {};
  bool? damageRunning;
  String damageDescription = '';
  int? priceEuros;
  bool negotiable = true;
  String postalCode = '';
  String city = '';
  String title = '';
  String description = '';

  String get make => makeId != null ? makeName : makeText.trim();
  String get model => modelId != null ? modelName : modelText.trim();

  /// « Peugeot 208 1.2 PureTech 100 », for the title until the seller writes one.
  String get suggestedTitle => [make, model, version.trim()].where((part) => part.isNotEmpty).join(' ');

  Map<String, Object?> toJson() => {
    'makeId': makeId,
    'makeName': makeName,
    'makeText': makeText,
    'modelId': modelId,
    'modelName': modelName,
    'modelText': modelText,
    'version': version,
    'year': year,
    'mileage': mileage,
    'fuel': fuel,
    'power': power,
    'gearbox': gearbox,
    'body': body,
    'condition': condition,
    'damaged': damaged,
    'damageTypes': damageTypes.toList(),
    'damageRunning': damageRunning,
    'damageDescription': damageDescription,
    'priceEuros': priceEuros,
    'negotiable': negotiable,
    'postalCode': postalCode,
    'city': city,
    'title': title,
    'description': description,
  };

  /// Validated, not trusted: each field read only with the type it has.
  static SellForm fromJson(Map<Object?, Object?> json) {
    String text(String key) => json[key] is String ? json[key]! as String : '';
    String? textOrNull(String key) =>
        json[key] is String && (json[key]! as String).isNotEmpty ? json[key]! as String : null;
    int? number(String key) => json[key] is int ? json[key]! as int : null;
    String? known(String key, Iterable<Enum> values) {
      final value = json[key];
      return values.any((candidate) => candidate.name == value) ? value! as String : null;
    }

    return SellForm()
      ..makeId = textOrNull('makeId')
      ..makeName = text('makeName')
      ..makeText = text('makeText')
      ..modelId = textOrNull('modelId')
      ..modelName = text('modelName')
      ..modelText = text('modelText')
      ..version = text('version')
      ..year = number('year')
      ..mileage = number('mileage')
      ..fuel = known('fuel', FuelType.values)
      ..power = number('power')
      ..gearbox = known('gearbox', Gearbox.values)
      ..body = known('body', BodyType.values)
      ..condition = known('condition', VehicleCondition.values) ?? 'USED'
      ..damaged = json['damaged'] == true
      ..damageTypes = {
        if (json['damageTypes'] is List)
          for (final type in json['damageTypes']! as List)
            if (DamageType.values.any((candidate) => candidate.name == type)) type as String,
      }
      ..damageRunning = json['damageRunning'] is bool ? json['damageRunning']! as bool : null
      ..damageDescription = text('damageDescription')
      ..priceEuros = number('priceEuros')
      ..negotiable = json['negotiable'] != false
      ..postalCode = text('postalCode')
      ..city = text('city')
      ..title = text('title')
      ..description = text('description');
  }

  /// What is missing or wrong on [step], in French; empty when the step can be left.
  List<String> problems(SellStep step, {required int thisYear}) => switch (step) {
    SellStep.vehicle => [
      if (make.isEmpty) 'Choisissez ou saisissez la marque.',
      if (model.isEmpty) 'Choisissez ou saisissez le modèle.',
      if (year == null || year! < 1900 || year! > thisYear + 1) 'Indiquez l’année de mise en circulation.',
      if (mileage == null || mileage! < 0) 'Indiquez le kilométrage.',
      if (fuel == null) 'Choisissez l’énergie.',
      if (gearbox == null) 'Choisissez la boîte de vitesses.',
      if (power == null || power! <= 0) 'Indiquez la puissance, en chevaux.',
    ],
    SellStep.details => [
      if (damaged && damageTypes.isEmpty) 'Choisissez au moins un type de dommage.',
      if (damaged && damageRunning == null) 'Dites si le véhicule roule.',
      if (damaged && damageDescription.trim().isEmpty) 'Décrivez le dommage.',
    ],
    SellStep.price => [
      if (priceEuros == null || priceEuros! <= 0) 'Indiquez le prix.',
      if (!RegExp(r'^\d{5}$').hasMatch(postalCode.trim())) 'Indiquez le code postal, en cinq chiffres.',
      if (city.trim().isEmpty) 'Indiquez la ville.',
    ],
    SellStep.photos => const [],
    SellStep.description => [if (title.trim().length < 5) 'Donnez un titre d’au moins 5 caractères.'],
    SellStep.summary => const [],
  };

  DamageDeclaration? get _damage => damaged
      ? DamageDeclaration(
          damaged: true,
          types: {for (final type in damageTypes) DamageType.values.byName(type)},
          running: damageRunning,
          description: damageDescription.trim(),
        )
      : DamageDeclaration(damaged: false);

  /// The server's draft, at the end of « Prix ».
  CreateListingRequest create() => CreateListingRequest(
    title: (title.trim().isEmpty ? suggestedTitle : title.trim()),
    description: description.trim().isEmpty ? null : description.trim(),
    priceAmount: priceEuros! * 100,
    currencyCode: 'EUR',
    priceNegotiable: negotiable,
    postalCode: postalCode.trim(),
    city: city.trim(),
    countryCode: 'FR',
    makeId: makeId,
    makeText: makeId == null ? makeText.trim() : null,
    modelId: modelId,
    modelText: modelId == null ? modelText.trim() : null,
    versionText: version.trim().isEmpty ? null : version.trim(),
    firstRegistrationYear: year!,
    mileageKm: mileage!,
    fuelType: FuelType.values.byName(fuel!),
    gearbox: Gearbox.values.byName(gearbox!),
    bodyType: body == null ? null : BodyType.values.byName(body!),
    powerHp: power!,
    condition: VehicleCondition.values.byName(condition),
    damage: _damage,
  );

  /// Everything again, once the draft exists: the seller may have gone back a step.
  UpdateListingRequest update() {
    final request = create();
    return UpdateListingRequest(
      title: request.title,
      description: request.description,
      priceAmount: request.priceAmount,
      currencyCode: request.currencyCode,
      priceNegotiable: request.priceNegotiable,
      postalCode: request.postalCode,
      city: request.city,
      countryCode: request.countryCode,
      makeId: request.makeId,
      makeText: request.makeText,
      modelId: request.modelId,
      modelText: request.modelText,
      versionText: request.versionText,
      firstRegistrationYear: request.firstRegistrationYear,
      mileageKm: request.mileageKm,
      fuelType: request.fuelType,
      gearbox: request.gearbox,
      bodyType: request.bodyType,
      powerHp: request.powerHp,
      condition: request.condition,
      damage: request.damage,
    );
  }

  /// The listing as the results will show it, from the form as it stands: the live preview.
  /// The card as the results will show it; [cover] is the first photo, the one the results show.
  PublicListingSummary preview({int photoCount = 0, ImageResponse? cover}) => PublicListingSummary(
    title: title.trim().isEmpty ? suggestedTitle : title.trim(),
    priceAmount: priceEuros == null ? null : priceEuros! * 100,
    currencyCode: 'EUR',
    priceNegotiable: negotiable,
    make: make.isEmpty ? null : make,
    model: model.isEmpty ? null : model,
    version: version.trim().isEmpty ? null : version.trim(),
    firstRegistrationYear: year,
    mileageKm: mileage,
    fuelType: fuel,
    gearbox: gearbox,
    bodyType: body,
    powerHp: power,
    condition: condition,
    city: city.trim().isEmpty ? null : city.trim(),
    postalCode: postalCode.trim().isEmpty ? null : postalCode.trim(),
    countryCode: 'FR',
    photoCount: photoCount,
    coverImage: cover?.variants?.map(
      (name, variant) =>
          MapEntry(name, ImageVariantView(url: variant.url, width: variant.width, height: variant.height)),
    ),
  );
}

/// What the phone keeps of « Vendre »: the form, the step reached, and the server's draft once it
/// exists. One draft, for the account that typed it: another account on the same phone does not
/// find it. Removed once the listing is published.
class SellDraft {
  const SellDraft({required this.owner, required this.form, required this.step, this.listingId});

  final String? owner;
  final SellForm form;
  final SellStep step;
  final String? listingId;
}

class SellDraftStore {
  SellDraftStore(this._ref);

  final Ref _ref;

  SellDraft? read(String? owner) {
    final raw = _ref.read(sharedPreferencesProvider).getString(sellDraftKey);
    if (raw == null) {
      return null;
    }
    try {
      final json = jsonDecode(raw);
      if (json is! Map || json['owner'] != owner || json['form'] is! Map) {
        return null;
      }
      final step = SellStep.values.where((candidate) => candidate.name == json['step']).firstOrNull;
      final listingId = json['listingId'];
      return SellDraft(
        owner: owner,
        form: SellForm.fromJson(json['form'] as Map),
        step: step ?? SellStep.vehicle,
        listingId: listingId is String && listingId.isNotEmpty ? listingId : null,
      );
    } on FormatException {
      return null;
    }
  }

  void write(SellDraft draft) {
    _ref
        .read(sharedPreferencesProvider)
        .setString(
          sellDraftKey,
          jsonEncode({
            'owner': draft.owner,
            'savedAt': DateTime.now().toUtc().toIso8601String(),
            'step': draft.step.name,
            'listingId': draft.listingId,
            'form': draft.form.toJson(),
          }),
        )
        .ignore();
  }

  void clear() => _ref.read(sharedPreferencesProvider).remove(sellDraftKey).ignore();
}

final sellDraftStoreProvider = Provider<SellDraftStore>(SellDraftStore.new);
