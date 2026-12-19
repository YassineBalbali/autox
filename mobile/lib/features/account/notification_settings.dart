import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/api/api_failure.dart';
import '../../core/push/push_controller.dart';
import '../../core/theme/tokens.dart';
import '../../core/widgets/surfaces.dart';
import 'widgets/form_parts.dart';

/// The words of Compte → Notifications, kept together for the tests.
abstract final class NotificationText {
  static const group = 'Notifications';
  static const messages = 'Nouveaux messages';
  static const messagesHint =
      'Une notification sur ce téléphone, sans le texte du message ni le nom de l’expéditeur. '
      'Une seule par conversation toutes les quelques minutes.';
  static const blocked =
      'Les notifications d’AutoX sont désactivées sur ce téléphone. Pour les recevoir, activez-les dans '
      'Paramètres › Applications › AutoX › Notifications.';
}

/// Compte → Notifications: shown only when this build has push and the server's switch is on.
class NotificationSettingsCard extends ConsumerStatefulWidget {
  const NotificationSettingsCard({super.key});

  @override
  ConsumerState<NotificationSettingsCard> createState() => _NotificationSettingsCardState();
}

class _NotificationSettingsCardState extends ConsumerState<NotificationSettingsCard> {
  bool _saving = false;
  String? _failure;

  Future<void> _set(bool on) async {
    setState(() {
      _saving = true;
      _failure = null;
    });
    try {
      await ref.read(pushControllerProvider.notifier).setMessagesPush(on);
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
    if (!push.available) {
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
              SwitchListTile(
                secondary: const IconTile(icon: LucideIcons.messageCircle),
                title: const Text(NotificationText.messages),
                subtitle: const Text(NotificationText.messagesHint),
                value: push.messagesOn,
                onChanged: _saving ? null : _set,
              ),
              if (push.blocked || _failure != null)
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
