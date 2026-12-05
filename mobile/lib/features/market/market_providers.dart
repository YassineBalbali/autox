import 'package:autox_api/autox_api.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/api/api_providers.dart';

/// Tendances du marché's API (docs/features-plan.md, M1).
final marketTrendsApiProvider = Provider<MarketTrendsApi>((ref) => ref.watch(autoxApiProvider).getMarketTrendsApi());

/// Whether the server has Tendances du marché on. Not knowing counts as no: the entries are then
/// simply not offered. There is no flag of the app's own; the switch is the server's.
final marketAvailableProvider = FutureProvider<bool>((ref) async {
  try {
    final response = await ref.watch(marketTrendsApiProvider).marketCapabilities();
    return response.data?.available ?? false;
  } on Object {
    return false;
  }
});

/// What is on sale by fuel and body type.
final marketOverviewProvider = FutureProvider.autoDispose<MarketOverview>((ref) async {
  final response = await ref.watch(marketTrendsApiProvider).marketOverview();
  return response.data!;
});

/// The models with a page of their own. Kept for the visit: a listing's link asks it too.
final marketModelsProvider = FutureProvider<List<MarketModel>>((ref) async {
  final response = await ref.watch(marketTrendsApiProvider).marketModels();
  return response.data ?? const [];
});

/// One model's prices, for every fuel or one.
final marketTrendProvider = FutureProvider.autoDispose.family<MarketModelTrend, ({String modelId, FuelType? fuel})>((
  ref,
  key,
) async {
  final response = await ref.watch(marketTrendsApiProvider).marketModel(modelId: key.modelId, fuel: key.fuel);
  return response.data!;
});

/// A fuel's code as the generated enum, or null for anything else.
FuelType? fuelOf(String? code) {
  for (final fuel in FuelType.values) {
    if (fuel.name == code && fuel != FuelType.unknownDefaultOpenApi) {
      return fuel;
    }
  }
  return null;
}

/// The page's address: a model, a fuel, and the price in euros of the listing it is opened from.
String marketLocationFor({String? modelId, String? fuel, int? priceEuros}) => Uri(
  path: '/tendances',
  queryParameters: {'modele': ?modelId, 'energie': ?fuel, if (priceEuros != null) 'prix': '$priceEuros'},
).toString().replaceAll(RegExp(r'\?$'), '');
