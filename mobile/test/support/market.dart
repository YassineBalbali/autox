import 'fake_http.dart';

/// Tendances du marché as the API sends it: on, a Peugeot 3008 with a page, the demo counted.

const marketMinimums = {'point': 5, 'model': 10, 'modelPoints': 2, 'histogram': 20, 'shares': 30};

Map<String, Object?> marketOverviewJson({int count = 176, int demo = 175, bool sharesShown = true}) => {
  'listingCount': count,
  'demoCount': demo,
  'sharesShown': sharesShown,
  'fuels': [
    {'code': 'PETROL', 'count': 100},
    {'code': 'DIESEL', 'count': 70},
    {'code': 'OTHER', 'count': 6},
  ],
  'bodyTypes': [
    {'code': 'SUV', 'count': 120},
    {'code': 'HATCHBACK', 'count': 56},
  ],
  'minimums': marketMinimums,
  'generatedAt': '2026-12-05T10:00:00Z',
};

const marketModelsJson = [
  {'makeId': 'mk1', 'make': 'Peugeot', 'modelId': 'm3008', 'model': '3008', 'listingCount': 24},
];

Map<String, Object?> marketTrendJson({bool enough = true, int count = 24, int demo = 0, bool histogram = true}) => {
  'makeId': 'mk1',
  'make': 'Peugeot',
  'modelId': 'm3008',
  'model': '3008',
  'currencyCode': 'EUR',
  'listingCount': count,
  'demoCount': demo,
  'enough': enough,
  'years': enough
      ? [
          {'year': 2020, 'count': 6, 'medianAmount': 2200000, 'lowAmount': 2100000, 'highAmount': 2300000},
          {'year': 2021, 'count': 8, 'medianAmount': 2400000, 'lowAmount': 2300000, 'highAmount': 2500000},
          {'year': 2023, 'count': 10, 'medianAmount': 2800000, 'lowAmount': 2700000, 'highAmount': 2900000},
        ]
      : <Object>[],
  'histogram': ?(histogram
      ? [
          {'toAmount': 2100000, 'count': 4},
          {'fromAmount': 2100000, 'toAmount': 2400000, 'count': 12},
          {'fromAmount': 2400000, 'count': 8},
        ]
      : null),
  'fuels': [
    {'code': 'DIESEL', 'count': 20},
    {'code': 'PETROL', 'count': 4},
  ],
  'minimums': marketMinimums,
  'generatedAt': '2026-12-05T10:00:00Z',
};

/// The routes of a server with the feature [on].
Map<String, FakeResponse> marketRoutes({bool on = true, Map<String, Object?>? trend}) => {
  '/api/v1/market/capabilities': FakeResponse.json(200, {'available': on}),
  if (on) ...{
    '/api/v1/market/overview': FakeResponse.json(200, marketOverviewJson()),
    '/api/v1/market/models': const FakeResponse.json(200, marketModelsJson),
    '/api/v1/market/models/m3008': FakeResponse.json(200, trend ?? marketTrendJson()),
  },
};
