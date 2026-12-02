import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/labels/app_labels.dart';
import '../../core/theme/tokens.dart';
import '../../core/widgets/surfaces.dart';
import 'assistant_controller.dart';
import 'assistant_screen.dart';
import 'assistant_text.dart';

/// The two ways into the assistant (docs/assistant-plan.md, 8.3, decision D8). No new tab: a card
/// on the Rechercher home and a row on a listing's page, both nothing at all unless the server
/// says the assistant is available.

/// On the Rechercher home, under the Acheter / Louer / Neuf tiles.
class AssistantHomeCard extends ConsumerWidget {
  const AssistantHomeCard({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    if (!ref.watch(assistantOfferedProvider)) {
      return const SizedBox.shrink();
    }
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.only(top: AppSpace.s4),
      child: MergeSemantics(
        child: Semantics(
          button: true,
          child: AppCard(
            onTap: () => context.push(assistantLocation),
            child: Row(
              children: [
                const IconTile(icon: LucideIcons.messageCircle),
                const SizedBox(width: AppSpace.s3),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(assistantWord('name'), style: theme.textTheme.titleMedium),
                      Text(AppLabels.assistantHomeCard, style: theme.textTheme.bodySmall),
                    ],
                  ),
                ),
                const SizedBox(width: AppSpace.s2),
                const Icon(LucideIcons.chevronRight, size: AppSizes.icon, color: AppColors.inkFaint),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// In a listing's summary card, under the way to write to the seller: the assistant, with that
/// listing as the conversation's context.
class AssistantListingRow extends ConsumerWidget {
  const AssistantListingRow({super.key, required this.listingId});

  final String listingId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    if (!ref.watch(assistantOfferedProvider)) {
      return const SizedBox.shrink();
    }
    return Padding(
      padding: const EdgeInsets.only(top: AppSpace.s2),
      child: OutlinedButton.icon(
        style: OutlinedButton.styleFrom(
          minimumSize: const Size.fromHeight(AppSizes.touch),
          alignment: Alignment.centerLeft,
        ),
        onPressed: () => context.push(assistantAboutListing(listingId)),
        icon: const Icon(LucideIcons.messageCircle, size: AppSizes.icon),
        label: const Text(AppLabels.assistantListingRow),
      ),
    );
  }
}
