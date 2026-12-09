import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/tokens.dart';
import 'comparison.dart';

/// « Comparer (n) » above the tab bar, from every tab, once a listing is in the comparison: the
/// web's bar, in the place a phone's thumb reaches. The cross empties the comparison.
class CompareBar extends ConsumerWidget {
  const CompareBar({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final count = ref.watch(comparisonProvider).length;
    if (count == 0) {
      return const SizedBox.shrink();
    }
    return Padding(
      padding: const EdgeInsets.fromLTRB(AppSpace.gutter, 0, AppSpace.gutter, AppSpace.s2),
      child: Align(
        alignment: Alignment.centerLeft,
        child: Material(
          color: AppColors.ink,
          shape: const StadiumBorder(),
          elevation: 3,
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              InkWell(
                customBorder: const StadiumBorder(),
                onTap: () => context.push(comparisonLocation),
                child: ConstrainedBox(
                  constraints: const BoxConstraints(minHeight: AppSizes.touch),
                  child: Padding(
                    padding: const EdgeInsets.fromLTRB(AppSpace.s4, 0, AppSpace.s2, 0),
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        const Icon(LucideIcons.gitCompareArrows, size: AppSizes.icon, color: AppColors.surface),
                        const SizedBox(width: AppSpace.s2),
                        Text(
                          'Comparer ($count)',
                          style: Theme.of(context).textTheme.labelLarge?.copyWith(color: AppColors.surface),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
              IconButton(
                tooltip: 'Vider la comparaison',
                onPressed: () => ref.read(comparisonProvider.notifier).clear(),
                icon: const Icon(LucideIcons.x, size: AppSizes.icon, color: AppColors.surface),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
