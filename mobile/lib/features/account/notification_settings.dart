import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/api/api_failure.dart';
import '../../core/push/push_controller.dart';
import '../../core/push/push_service.dart';
import '../../core/theme/tokens.dart';
import '../../core/widgets/surfaces.dart';
import '../favourites/account_favourites.dart';
import 'widgets/form_parts.dart';

/// The words of Compte → Notifications, kept together for the tests.
abstract final class NotificationText {
  static const group = 'Notifications';
  static const messages = 'Nouveaux messages';
  static const messagesHint =
      'Une notification sur ce téléphone, sans le texte du message ni le nom de l’expéditeur. '
      'Une seule par conversation toutes les quelques minutes.';
  static const priceDrops = 'Baisses de prix';
  static const priceDropsHint = 'Une notification quand le prix d’un de vos favoris baisse d’au moins 2 % et 100 €.';
  static const priceDropEmail = 'Baisses de prix par e-mail';
  static const priceDropEmailHint = 'Un e-mail au plus par jour, avec un lien pour l’arrêter.';
  static const blocked =
      'Les notifications d’AutoX sont désactivées sur ce téléphone. Pour les recevoir, activez-les dans '
      'Paramètres › Applications › AutoX › Notifications.';
  static const notAllowed = 'Les notifications ne sont pas encore autorisées sur ce téléphone.';
  static const allow = 'Autoriser les notifications';
  static const openSettings = 'Ouvrir les réglages';
}

/// Compte → Notifications, the first group under the profile: the phone's switches when this build
/// has push and the server's switch is on, and the price-drop e-mail once favourites are on the
/// account. Hidden when neither is, since there is then nothing to set.
///
/// While the phone does not allow notifications it says so, with « Autoriser les notifications »
/// (Android's prompt) or, once that was refused and Android no longer shows it, « Ouvrir les
/// réglages ». Coming back to the app re-reads the phone's setting.
class NotificationSettingsCard extends ConsumerStatefulWidget {
  const NotificationSettingsCard({super.key});

  @override
  ConsumerState<NotificationSettingsCard> createState() => _NotificationSettingsCardState();
}

class _NotificationSettingsCardState extends ConsumerState<NotificationSettingsCard> {
  bool _saving = false;
  String? _failure;
  late final AppLifecycleListener _lifecycle;

  @override
  void initState() {
    super.initState();
    _lifecycle = AppLifecycleListener(
      onResume: () => ref.read(pushControllerProvider.notifier).refreshPermission().ignore(),
    );
  }

  @override
  void dispose() {
    _lifecycle.dispose();
    super.dispose();
  }

  Future<void> _run(Future<void> Function() change) async {
    setState(() {
      _saving = true;
      _failure = null;
    });
    try {
      await change();
    } on Object catch (error) {
      if (mounted) {
        setState(() => _failure = ApiFailure.from(error).message);
      }
    } finally {
      if (mounted) {
        setState(() => _saving = false);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final push = ref.watch(pushControllerProvider);
    final favourites = ref.watch(accountFavouritesProvider);
    if (!push.available && !favourites.synced) {
      return const SizedBox.shrink();
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        const GroupLabel(NotificationText.group),
        AppCard(
          padding: EdgeInsets.zero,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              if (push.available) ...[
                SwitchListTile(
                  secondary: const IconTile(icon: LucideIcons.messageCircle),
                  title: const Text(NotificationText.messages),
                  subtitle: const Text(NotificationText.messagesHint),
                  value: push.messagesOn,
                  onChanged: _saving
                      ? null
                      : (on) => _run(() => ref.read(pushControllerProvider.notifier).setMessagesPush(on)),
                ),
                if (favourites.synced)
                  SwitchListTile(
                    secondary: const IconTile(icon: LucideIcons.trendingDown),
                    title: const Text(NotificationText.priceDrops),
                    subtitle: const Text(NotificationText.priceDropsHint),
                    value: push.priceDropsOn,
                    onChanged: _saving
                        ? null
                        : (on) => _run(() => ref.read(pushControllerProvider.notifier).setPriceDropPush(on)),
                  ),
              ],
              if (favourites.synced)
                SwitchListTile(
                  secondary: const IconTile(icon: LucideIcons.mail),
                  title: const Text(NotificationText.priceDropEmail),
                  subtitle: const Text(NotificationText.priceDropEmailHint),
                  value: favourites.priceDropEmail,
                  onChanged: _saving
                      ? null
                      : (on) => _run(() => ref.read(accountFavouritesProvider.notifier).setPriceDropEmail(on)),
                ),
              if (push.available && push.permission != PushPermission.granted)
                Padding(
                  padding: const EdgeInsets.fromLTRB(AppSpace.gutter, 0, AppSpace.gutter, AppSpace.s3),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      FormNotice(push.blocked ? NotificationText.blocked : NotificationText.notAllowed),
                      const SizedBox(height: AppSpace.s2),
                      OutlinedButton(
                        key: const ValueKey('notifications-permission'),
                        onPressed: _saving
                            ? null
                            : push.blocked
                            ? () => ref.read(pushControllerProvider.notifier).openSystemSettings().ignore()
                            : () => _run(() => ref.read(pushControllerProvider.notifier).askPermission()),
                        child: Text(push.blocked ? NotificationText.openSettings : NotificationText.allow),
                      ),
                    ],
                  ),
                ),
              if (_failure != null)
                Padding(
                  padding: const EdgeInsets.fromLTRB(AppSpace.gutter, 0, AppSpace.gutter, AppSpace.s3),
                  child: FormError(_failure),
                ),
            ],
          ),
        ),
      ],
    );
  }
}
