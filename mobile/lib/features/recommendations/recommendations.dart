import 'package:autox_api/autox_api.dart'
    show Recommendation, RecommendationClick, RecommendationRequest, RecommendationSurface, RecommendationsApi;
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/api/api_providers.dart';
import '../favourites/favourites.dart';
import 'recently_viewed.dart';

/// Fewer good matches than this and « Pour vous » is not shown: the server's rule, kept here too.
const forYouMin = 3;

/// At most this many favourites are sent, the most recent: what the server reads.
const forYouFavourites = 50;

final recommendationsApiProvider = Provider<RecommendationsApi>(
  (ref) => ref.watch(autoxApiProvider).getRecommendationsApi(),
);

/// Whether the server has « Pour vous » on. False on any failure: the row is a suggestion.
final recommendationsAvailableProvider = FutureProvider<bool>((ref) async {
  try {
    final response = await ref.watch(recommendationsApiProvider).recommendationCapabilities();
    return response.data?.available ?? false;
  } on Object {
    return false;
  }
});

/// « Pour vous » (docs/features-plan.md, section 6): listings close to this phone's favourites and
/// recent views, each with its reason. The ids are sent and the server keeps nothing. Empty while
/// the server has it off, with neither list, under [forYouMin] cards, or on any failure.
final forYouProvider = FutureProvider<List<Recommendation>>((ref) async {
  if (!await ref.watch(recommendationsAvailableProvider.future)) {
    return const [];
  }
  final favourites = [for (final favourite in ref.watch(favouritesProvider).take(forYouFavourites)) favourite.id];
  final viewed = [for (final entry in ref.watch(recentlyViewedProvider)) entry.id];
  if (favourites.isEmpty && viewed.isEmpty) {
    return const [];
  }
  try {
    final response = await ref
        .watch(recommendationsApiProvider)
        .recommendations(
          recommendationRequest: RecommendationRequest(favourites: favourites, viewed: viewed),
        );
    final listings = response.data?.listings ?? const <Recommendation>[];
    return listings.length < forYouMin ? const [] : listings;
  } on Object {
    return const [];
  }
});

/// One click on a « Pour vous » or « Annonces similaires » card, for the day's count (D13): the
/// kind of card, nothing else. Nothing while the server has it off; a failure is ignored.
void countRecommendationClick(WidgetRef ref, RecommendationSurface surface) {
  if (ref.read(recommendationsAvailableProvider).value != true) {
    return;
  }
  ref
      .read(recommendationsApiProvider)
      .countRecommendationClick(recommendationClick: RecommendationClick(surface: surface))
      .then((_) {}, onError: (Object _) {})
      .ignore();
}
