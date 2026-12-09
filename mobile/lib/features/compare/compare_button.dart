import 'package:autox_api/autox_api.dart' show PublicListingSummary;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/format/listing_text.dart';
import '../../core/theme/tokens.dart';
import '../../core/widgets/surfaces.dart';
import 'comparison.dart';

/// « Comparer »'s name for TalkBack: the action, with the listing's name in it (the web's
/// `compare-toggle.ts`).
String compareLabel(String name, {required bool chosen, required bool full}) {
  if (chosen) {
    return 'Retirer $name de la comparaison';
  }
  return full
      ? 'Comparer $name : la comparaison contient déjà $comparisonLimit annonces, retirez-en une'
      : 'Comparer $name';
}

/// Adds or removes [listing], and says what happened in a short message with the way to the
/// comparison — or, when it is full, why nothing was added.
void toggleCompared(BuildContext context, WidgetRef ref, PublicListingSummary listing) {
  final comparison = ref.read(comparisonProvider.notifier);
  final wasIn = comparison.has(listing.id ?? '');
  final changed = comparison.toggle(listing);
  final count = ref.read(comparisonProvider).length;
  final message = !changed
      ? '$comparisonLimit annonces au plus : retirez-en une pour ajouter celle-ci'
      : wasIn
      ? 'Retirée de la comparaison'
      : 'Ajoutée à la comparaison ($count/$comparisonLimit)';
  ScaffoldMessenger.maybeOf(context)
    ?..hideCurrentSnackBar()
    ..showSnackBar(
      SnackBar(
        content: Text(message),
        duration: const Duration(seconds: 3),
        action: count > 0
            ? SnackBarAction(label: 'Comparer ($count)', onPressed: () => context.push(comparisonLocation))
            : null,
      ),
    );
}

/// « Comparer » on a result's photo: a small white pill, dark-blue once chosen, in a 48 dp target.
/// A toggle for TalkBack, after the card it sits on, like the heart.
class CompareChip extends ConsumerWidget {
  const CompareChip({super.key, required this.listing});

  final PublicListingSummary listing;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final id = listing.id;
    if (id == null) {
      return const SizedBox.shrink();
    }
    final chosen = ref.watch(isComparedProvider(id));
    final full = ref.watch(comparisonProvider).length >= comparisonLimit;
    final name = headlineOfListing(listing).title;
    final foreground = chosen ? AppColors.accentInk : AppColors.ink;
    return Semantics(
      container: true,
      button: true,
      toggled: chosen,
      label: compareLabel(name, chosen: chosen, full: full),
      onTap: () => toggleCompared(context, ref, listing),
      excludeSemantics: true,
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: () => toggleCompared(context, ref, listing),
        child: SizedBox(
          height: AppSizes.touch,
          child: Center(
            child: Container(
              height: AppSizes.overPhotoButton - AppSpace.s2,
              padding: const EdgeInsets.symmetric(horizontal: AppSpace.s3),
              decoration: BoxDecoration(
                color: chosen ? AppColors.accent : AppColors.overPhoto,
                borderRadius: const BorderRadius.all(Radius.circular(AppRadius.pill)),
              ),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Icon(
                    chosen ? LucideIcons.check : LucideIcons.gitCompareArrows,
                    size: AppSizes.iconSmall,
                    color: foreground,
                  ),
                  const SizedBox(width: AppSpace.s1),
                  Text(
                    chosen ? 'Comparée' : 'Comparer',
                    style: AppText.tag.copyWith(color: foreground, fontWeight: AppType.bold),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// « Comparer » over a listing's photos, beside the heart: an icon button with its state.
class CompareAction extends ConsumerWidget {
  const CompareAction({super.key, required this.listing});

  final PublicListingSummary listing;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final id = listing.id;
    if (id == null) {
      return const SizedBox.shrink();
    }
    final chosen = ref.watch(isComparedProvider(id));
    final full = ref.watch(comparisonProvider).length >= comparisonLimit;
    final name = headlineOfListing(listing).title;
    return Semantics(
      container: true,
      button: true,
      toggled: chosen,
      label: compareLabel(name, chosen: chosen, full: full),
      onTap: () => toggleCompared(context, ref, listing),
      excludeSemantics: true,
      child: IconButton(
        style: overPhotoButtonStyle,
        onPressed: () => toggleCompared(context, ref, listing),
        icon: Icon(
          chosen ? LucideIcons.check : LucideIcons.gitCompareArrows,
          size: AppSizes.icon,
          color: chosen ? AppColors.accent : AppColors.ink,
        ),
      ),
    );
  }
}
