import 'package:autox_api/autox_api.dart' show ListingStatus, ListingSummary, SessionResponse, SessionsApi;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/api/api_failure.dart';
import '../../core/api/api_providers.dart';
import '../../core/format/numbers.dart';
import '../../core/theme/tokens.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/surfaces.dart';
import '../listing/listing_locations.dart';
import '../sell/sell_photos.dart' show listingsSellerApiProvider;
import '../sell/sell_screen.dart' show sellLocation;

/// « Mes annonces »: the site's path.
const myListingsLocation = '/mes-annonces';

/// « Appareils connectés »: the site's path.
const sessionsLocation = '/mon-compte/sessions';

/// The web's words for a listing's state (`listing-status.ts`).
String listingStatusLabel(ListingStatus status) => switch (status) {
  ListingStatus.DRAFT => 'Brouillon',
  ListingStatus.PENDING_REVIEW => 'En cours de vérification',
  ListingStatus.ACTIVE => 'En ligne',
  ListingStatus.PAUSED => 'En pause',
  ListingStatus.SOLD => 'Vendue',
  ListingStatus.EXPIRED => 'Expirée',
  ListingStatus.REMOVED => 'Retirée',
  _ => '',
};

/// The account's listings, newest first: the first hundred, which is more than a private seller
/// may have online.
final myListingsProvider = FutureProvider.autoDispose<List<ListingSummary>>((ref) async {
  try {
    final page = (await ref.watch(listingsSellerApiProvider).listOwn(size: 100)).data;
    return page?.items ?? const [];
  } on Object catch (error) {
    throw ApiFailure.from(error);
  }
});

/// « Mes annonces » in the app: what each listing is doing, and the way to it. Changing one (price,
/// photos, pause, sold) is done on the site, as the screen says; a new one is « Vendre ».
class MyListingsScreen extends ConsumerWidget {
  const MyListingsScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final listings = ref.watch(myListingsProvider);
    final theme = Theme.of(context);
    return Scaffold(
      appBar: AppBar(title: const Text('Mes annonces'), centerTitle: false),
      body: listings.when(
        loading: () => const LoadingView(label: 'Chargement de vos annonces'),
        error: (error, _) => FailureView(error: error, onRetry: () => ref.invalidate(myListingsProvider)),
        data: (items) => RefreshIndicator(
          onRefresh: () => ref.refresh(myListingsProvider.future),
          child: ListView(
            padding: const EdgeInsets.fromLTRB(AppSpace.gutter, AppSpace.s3, AppSpace.gutter, AppSpace.s5),
            children: [
              Text(
                'Pour modifier une annonce, la mettre en pause ou la marquer vendue, rendez-vous sur le site.',
                style: theme.textTheme.bodySmall?.copyWith(color: AppColors.inkSoft),
              ),
              const SizedBox(height: AppSpace.s3),
              if (items.isEmpty)
                AppCard(
                  child: Column(
                    children: [
                      Text('Aucune annonce pour l’instant', style: theme.textTheme.titleMedium),
                      const SizedBox(height: AppSpace.s3),
                      FilledButton(
                        onPressed: () => context.push(sellLocation),
                        child: const Text('Vendre un véhicule'),
                      ),
                    ],
                  ),
                )
              else
                AppCard(
                  padding: EdgeInsets.zero,
                  child: Column(
                    children: [
                      for (final (index, listing) in items.indexed) ...[
                        if (index > 0) const Divider(indent: AppSpace.gutter, endIndent: AppSpace.gutter),
                        _Row(listing: listing),
                      ],
                    ],
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }
}

class _Row extends StatelessWidget {
  const _Row({required this.listing});

  final ListingSummary listing;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final status = listing.status;
    final online = status == ListingStatus.ACTIVE && listing.id != null;
    final price = listing.priceAmount == null
        ? null
        : formatPrice(listing.priceAmount!, currency: listing.currencyCode ?? 'EUR', minorUnit: 2);
    return ListTile(
      title: Text(listing.title ?? 'Annonce', maxLines: 2, overflow: TextOverflow.ellipsis),
      subtitle: Text([?price, if (status != null) listingStatusLabel(status)].join(' · ')),
      trailing: online ? const Icon(LucideIcons.chevronRight, size: AppSizes.icon, color: AppColors.inkSoft) : null,
      onTap: online ? () => context.push(listingLocation(listing.id!)) : null,
      textColor: theme.colorScheme.onSurface,
    );
  }
}

final sessionsApiProvider = Provider<SessionsApi>((ref) => ref.watch(autoxApiProvider).getSessionsApi());

final mySessionsProvider = FutureProvider.autoDispose<List<SessionResponse>>((ref) async {
  try {
    return (await ref.watch(sessionsApiProvider).listOwnSessions()).data ?? const [];
  } on Object catch (error) {
    throw ApiFailure.from(error);
  }
});

/// « Appareils connectés »: where the account is signed in, and « Déconnecter » for each — the web's
/// page, for a phone that was lost or a browser left signed in.
class SessionsScreen extends ConsumerStatefulWidget {
  const SessionsScreen({super.key});

  @override
  ConsumerState<SessionsScreen> createState() => _SessionsScreenState();
}

class _SessionsScreenState extends ConsumerState<SessionsScreen> {
  String? _failure;

  Future<void> _revoke(SessionResponse session) async {
    setState(() => _failure = null);
    try {
      await ref.read(sessionsApiProvider).revokeOwnSession(sessionId: session.id!);
      ref.invalidate(mySessionsProvider);
    } on Object catch (error) {
      setState(() => _failure = ApiFailure.from(error).message);
    }
  }

  @override
  Widget build(BuildContext context) {
    final sessions = ref.watch(mySessionsProvider);
    final theme = Theme.of(context);
    final date = DateFormat('d MMMM y', 'fr_FR');
    return Scaffold(
      appBar: AppBar(title: const Text('Appareils connectés'), centerTitle: false),
      body: sessions.when(
        loading: () => const LoadingView(label: 'Chargement des appareils'),
        error: (error, _) => FailureView(error: error, onRetry: () => ref.invalidate(mySessionsProvider)),
        data: (items) => ListView(
          padding: const EdgeInsets.fromLTRB(AppSpace.gutter, AppSpace.s3, AppSpace.gutter, AppSpace.s5),
          children: [
            Text(
              'Un appareil déconnecté devra se reconnecter avec le mot de passe. Celui-ci compris.',
              style: theme.textTheme.bodySmall?.copyWith(color: AppColors.inkSoft),
            ),
            if (_failure != null) ...[
              const SizedBox(height: AppSpace.s2),
              Text(_failure!, style: theme.textTheme.bodySmall?.copyWith(color: AppColors.danger)),
            ],
            const SizedBox(height: AppSpace.s3),
            AppCard(
              padding: EdgeInsets.zero,
              child: Column(
                children: [
                  for (final (index, session) in items.indexed) ...[
                    if (index > 0) const Divider(indent: AppSpace.gutter, endIndent: AppSpace.gutter),
                    ListTile(
                      leading: const IconTile(icon: LucideIcons.smartphone),
                      title: Text(session.deviceLabel ?? 'Appareil'),
                      subtitle: Text(switch ((session.lastUsedAt, session.createdAt)) {
                        (final DateTime used, _) => 'Utilisé le ${date.format(used.toLocal())}',
                        (null, final DateTime created) => 'Connecté le ${date.format(created.toLocal())}',
                        _ => 'Connecté',
                      }),
                      trailing: session.id == null
                          ? null
                          : TextButton(onPressed: () => _revoke(session), child: const Text('Déconnecter')),
                    ),
                  ],
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
