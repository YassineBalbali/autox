/// A listing page as the API sends it (shaped on a real one from the demo data).
Map<String, Object?> detailJson({
  String id = 'l1',
  int? priceAmount = 2249000,
  bool soldNew = false,
  Map<String, Object?>? leasing,
  Map<String, Object?>? damage,
  Map<String, Object?>? priceIndicator = const {
    'level': 'GOOD_DEAL',
    'medianPriceAmount': 2412345,
    'comparableCount': 14,
  },
  String? critAir = 'TWO',
  String? dealerSlug = 'garage-bellevue',
  String sellerRole = 'PROFESSIONNEL',
  String sellerId = 's1',
  bool demo = false,
  List<Map<String, Object?>> images = const [],
}) => {
  'id': id,
  'title': 'Peugeot 3008 1.5 BlueHDi 130 Allure',
  'description': 'Première main, carnet d’entretien complet.',
  'priceAmount': priceAmount,
  'currencyCode': 'EUR',
  'priceNegotiable': true,
  'vehicle': {
    'make': 'Peugeot',
    'model': '3008',
    'version': '1.5 BlueHDi 130 Allure',
    'firstRegistrationYear': 2020,
    'firstRegistrationMonth': 3,
    'fuelType': 'DIESEL',
    'gearbox': 'AUTOMATIC',
    'bodyType': 'SUV',
    'powerHp': 130,
    'powerKw': 96,
    'doors': 5,
    'seats': 5,
  },
  'location': {'countryCode': 'FR', 'city': 'Lyon', 'postalCode': '69003'},
  'seller': {
    'id': sellerId,
    'demo': demo,
    'displayName': 'Garage Bellevue',
    'role': sellerRole,
    'memberSince': '2019-03-15T12:00:00Z',
    'dealerSlug': ?dealerSlug,
  },
  'mileageKm': 48000,
  'condition': soldNew ? 'NEW' : 'USED',
  'soldNew': soldNew,
  'exteriorColor': 'GREY',
  'co2EmissionsGKm': 118,
  'emissionClass': 'EURO_6D',
  'featureCodes': ['ABS', 'NAVIGATION'],
  'images': images,
  'priceIndicator': ?priceIndicator,
  'critAir': ?critAir,
  'damage': ?damage,
  'leasing': ?leasing,
  // Noon on 11 November where the test runs, sent in UTC as the API does: the same day in any zone.
  'publishedAt': DateTime(2026, 11, 11, 12).toUtc().toIso8601String(),
};

const featuresJson = [
  {
    'code': 'ABS',
    'category': 'SAFETY',
    'displayOrder': 1,
    'labels': {'fr-FR': 'ABS'},
  },
  {
    'code': 'NAVIGATION',
    'category': 'MULTIMEDIA',
    'displayOrder': 1,
    'labels': {'fr-FR': 'GPS'},
  },
];

Map<String, Object?> imageJson(String id, int position) => {
  'id': id,
  'position': position,
  'status': 'READY',
  'variants': {
    'THUMBNAIL': {'url': 'https://img.test/$id/thumb.jpg', 'width': 320, 'height': 240},
    'CARD': {'url': 'https://img.test/$id/card.jpg', 'width': 800, 'height': 600},
    'FULL': {'url': 'https://img.test/$id/full.jpg', 'width': 1600, 'height': 1200},
  },
};
