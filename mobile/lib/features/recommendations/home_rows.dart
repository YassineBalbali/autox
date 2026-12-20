import 'package:autox_api/autox_api.dart' show PublicListingSummary, RecommendationSurface;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/tokens.dart';
import '../listing/widgets/listing_card.dart';
import 'recently_viewed.dart';
import 'recommendations.dart';

/// Where « Vus récemment » opens in full: the site's path.
const recentlyViewedLocation = '/vus-recemment';

/// The width of one card in a row: one card and a peek of the next on a phone.
const _cardWidth = 272.0;

/// « Pour vous » on the Rechercher home: nothing unless the server has three good matches or more.
class ForYouRow extends ConsumerWidget {
  const ForYouRow({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final picks = ref.watch(forYouProvider).value ?? const [];
    if (picks.length < forYouMin) {
      return const SizedBox.shrink();
    }
    return _Row(
      key: const ValueKey('for-you'),
      title: 'Pour vous',
      eyebrow: 'D’après vos favoris et vos visites',
      cards: [for (final pick in picks) (listing: pick.listing, note: pick.reason)],
      onOpen: () => countRecommendationClick(ref, RecommendationSurface.FOR_YOU),
    );
  }
}

/// « Vus récemment » on the Rechercher home: the last listings opened on this phone, as they were
/// then, and « Effacer l'historique ». Nothing when there are none.
class RecentlyViewedRow extends ConsumerWidget {
  const RecentlyViewedRow({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final entries = ref.watch(recentlyViewedProvider);
    if (entries.isEmpty) {
      return const SizedBox.shrink();
    }
    return _Row(
      key: const ValueKey('recently-viewed'),
      title: 'Vus récemment',
      eyebrow: 'Sur ce téléphone',
      cards: [for (final entry in entries) (listing: entry.listing, note: null)],
      action: TextButton(
        key: const ValueKey('clear-history'),
        onPressed: () => ref.read(recentlyViewedProvider.notifier).clear(),
        child: const Text('Effacer l’historique'),
      ),
    );
  }
}

typedef RowCard = ({PublicListingSummary listing, String? note});

class _Row extends StatelessWidget {
  const _Row({super.key, required this.title, required this.eyebrow, required this.cards, this.action, this.onOpen});

  final String title;
  final String eyebrow;
  final List<RowCard> cards;
  final Widget? action;
  final VoidCallback? onOpen;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.only(top: AppSpace.s5),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.end,
            children: [
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(eyebrow, style: theme.textTheme.labelMedium?.copyWith(color: AppColors.inkSoft)),
                    Semantics(header: true, child: Text(title, style: theme.textTheme.titleLarge)),
                  ],
                ),
              ),
              ?action,
            ],
          ),
          const SizedBox(height: AppSpace.s3),
          SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            clipBehavior: Clip.none,
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                for (final (index, card) in cards.indexed) ...[
                  if (index > 0) const SizedBox(width: AppSpace.s3),
                  SizedBox(
                    width: _cardWidth,
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        ListingCard(listing: card.listing, onOpen: onOpen),
                        if (card.note != null) ...[
                          const SizedBox(height: AppSpace.s2),
                          Text(
                            card.note!,
                            key: const ValueKey('row-note'),
                            style: theme.textTheme.bodySmall?.copyWith(color: AppColors.inkSoft),
                          ),
                        ],
                      ],
                    ),
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// « Vus récemment » in full, from the Compte tab: the last twenty listings opened on this phone,
/// and « Effacer l'historique ».
class RecentlyViewedScreen extends ConsumerWidget {
  const RecentlyViewedScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final entries = ref.watch(recentlyViewedProvider);
    final theme = Theme.of(context);
    return Scaffold(
      appBar: AppBar(
        title: const Text('Vus récemment'),
        centerTitle: false,
        actions: [
          if (entries.isNotEmpty)
            TextButton(
              key: const ValueKey('clear-history'),
              onPressed: () => ref.read(recentlyViewedProvider.notifier).clear(),
              child: const Text('Effacer l’historique'),
            ),
        ],
      ),
      body: entries.isEmpty
          ? Center(
              child: Padding(
                padding: const EdgeInsets.all(AppSpace.s5),
                child: Text(
                  'Les annonces que vous ouvrez apparaissent ici. Elles restent sur ce téléphone.',
                  style: theme.textTheme.bodyMedium?.copyWith(color: AppColors.inkSoft),
                  textAlign: TextAlign.center,
                ),
              ),
            )
          : ListView(
              padding: const EdgeInsets.fromLTRB(AppSpace.gutter, AppSpace.s3, AppSpace.gutter, AppSpace.s5),
              children: [
                for (final entry in entries)
                  Padding(
                    padding: const EdgeInsets.only(bottom: AppSpace.s3),
                    child: ListingCard(listing: entry.listing),
                  ),
              ],
            ),
    );
  }
}

/// Opens [RecentlyViewedScreen].
void openRecentlyViewed(BuildContext context) => context.push(recentlyViewedLocation);
