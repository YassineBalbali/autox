import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/date_symbol_data_local.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'app.dart';
import 'core/api/api_providers.dart';
import 'core/config/app_config.dart';
import 'core/push/firebase_push_service.dart';
import 'core/push/push_service.dart';
import 'features/search/recent_searches.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  Intl.defaultLocale = 'fr_FR';
  await initializeDateFormatting('fr_FR');

  // Fails a release build that was not given its API address, at once and in plain words,
  // rather than with a network error on the first screen.
  final config = AppConfig.fromEnvironment();
  final preferences = await SharedPreferences.getInstance();
  // Push only in a build given the Firebase values (docs/firebase-setup.md); without them, or if
  // Firebase cannot start, the app runs without it.
  final firebase = FirebaseValues.fromEnvironment();
  final push = firebase == null ? const NoPushService() : await FirebasePushService.start(firebase);

  runApp(
    ProviderScope(
      overrides: [
        appConfigProvider.overrideWithValue(config),
        sharedPreferencesProvider.overrideWithValue(preferences),
        pushServiceProvider.overrideWithValue(push),
      ],
      // No automatic retries. Riverpod 3 retries a failed provider by default, which would turn
      // a 404 into ten requests and hide "le serveur démarre" behind a spinner; each screen
      // offers "Réessayer" instead.
      retry: (_, _) => null,
      child: const AutoxApp(),
    ),
  );
}
