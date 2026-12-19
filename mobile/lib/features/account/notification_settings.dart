import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/api/api_failure.dart';
import '../../core/push/push_controller.dart';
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
}

/// Compte → Notifications: the phone's switches when this build has push and the server's switch
/// is on, and the price-drop e-mail once favourites are on the account. Hidden when neither is.
class NotificationSettingsCard extends ConsumerStatefulWidget {
  const NotificationSettingsCard({super.key});

  @override
  ConsumerState<NotificationSettingsCard> createState() => _NotificationSettingsCardState();
}

class _NotificationSettingsCardState extends ConsumerState<NotificationSettingsCard> {
  bool _saving = false;
  String? _failure;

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
              if ((push.available && push.blocked) || _failure != null)
                Padding(
                  padding: const EdgeInsets.fromLTRB(AppSpace.gutter, 0, AppSpace.gutter, AppSpace.s3),
                  child: _failure != null ? FormError(_failure) : const FormNotice(NotificationText.blocked),
                ),
            ],
          ),
        ),
      ],
    );
  }
}
