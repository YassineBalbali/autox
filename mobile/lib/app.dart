import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import 'core/auth/session.dart';
import 'core/push/push_controller.dart';
import 'core/push/push_service.dart';
import 'core/routing/app_router.dart';
import 'core/theme/app_theme.dart';
import 'features/favourites/account_favourites.dart';
import 'features/listing/listing_locations.dart';
import 'features/messages/messages_locations.dart';
import 'features/messages/messaging_providers.dart';

/// The application: French only, the site's theme, go_router for navigation, the account's
/// places following the session.
class AutoxApp extends ConsumerStatefulWidget {
  const AutoxApp({super.key, this.initialLocation = AppRoutes.search});

  final String initialLocation;

  @override
  ConsumerState<AutoxApp> createState() => _AutoxAppState();
}

class _AutoxAppState extends ConsumerState<AutoxApp> {
  /// Tells the router to look again at its redirect whenever the session changes.
  final _sessionChanged = ValueNotifier<int>(0);

  // Built once: a router rebuilt on every frame would lose the navigation state.
  late final GoRouter _router = buildRouter(
    initialLocation: widget.initialLocation,
    session: () => ref.read(sessionProvider),
    refresh: _sessionChanged,
  );

  final _pushSubscriptions = <StreamSubscription<PushEvent>>[];

  @override
  void initState() {
    super.initState();
    ref.listenManual(sessionProvider, (_, _) => _sessionChanged.value++);
    // Registers the phone once someone is signed in (and removes it at sign-out).
    ref.read(pushControllerProvider);
    // Merges the favourites into the account once someone is signed in, where the server has it.
    ref.read(accountFavouritesProvider);
    final push = ref.read(pushServiceProvider);
    _pushSubscriptions
      ..add(push.opened.listen(_open))
      // With the app open there is no system notification: the badge and the open thread refresh.
      ..add(push.foreground.listen((_) => unawaited(ref.read(unreadCountProvider.notifier).refresh())));
    unawaited(push.initialEvent().then((event) => event == null ? null : _open(event)));
  }

  /// A tapped notification opens what it is about; the router asks for sign-in first if needed.
  void _open(PushEvent event) {
    final conversation = event.conversationId;
    final listing = event.listingId;
    if (event.kind == 'MESSAGE' && conversation != null) {
      _router.go(MessagesLocations.conversation(conversation));
    } else if (event.kind == 'PRICE_DROP') {
      // One drop opens its listing; a summary of several opens Favoris, where each has its badge.
      _router.go(listing != null ? listingLocation(listing) : AppRoutes.favourites);
    }
  }

  @override
  void dispose() {
    for (final subscription in _pushSubscriptions) {
      unawaited(subscription.cancel());
    }
    _router.dispose();
    _sessionChanged.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => MaterialApp.router(
    title: 'AutoX',
    debugShowCheckedModeBanner: false,
    theme: AppTheme.light(),
    // Light only, as the site: a dark theme is a design of its own, not a token swap.
    themeMode: ThemeMode.light,
    locale: const Locale('fr', 'FR'),
    supportedLocales: const [Locale('fr', 'FR')],
    // French for the framework's own strings (date pickers, "Retour", text selection),
    // from material_ui: its list includes the widgets and Cupertino delegates Material needs.
    localizationsDelegates: GlobalMaterialLocalizations.delegates,
    routerConfig: _router,
  );
}
