import 'package:autox_api/autox_api.dart' show Restriction, StatementOfReasons;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/api/api_failure.dart';
import '../../core/labels/labels.g.dart';
import '../../core/theme/tokens.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/surfaces.dart';
import 'account_locations.dart';
import 'account_providers.dart';

/// The person's statements of reasons (DSA Art. 17), newest first: `GET /me/decisions`.
final myDecisionsProvider = FutureProvider.autoDispose<List<StatementOfReasons>>((ref) async {
  try {
    final response = await ref.watch(profileApiProvider).myDecisions();
    return response.data ?? const [];
  } on Object catch (error) {
    throw ApiFailure.from(error);
  }
});

/// One statement, as it was sent: `GET /me/decisions/{id}`.
final myDecisionProvider = FutureProvider.autoDispose.family<StatementOfReasons, String>((ref, id) async {
  try {
    final response = await ref.watch(profileApiProvider).myDecision(id: id);
    return response.data!;
  } on Object catch (error) {
    throw ApiFailure.from(error);
  }
});

/// "3 décembre 2026", in Paris time like the e-mail and the website.
String decisionDay(DateTime? date) => date == null ? '' : DateFormat('d MMMM y', 'fr_FR').format(date.toLocal());

/// What was restricted, in the website's words (labels.fr.json).
String decisionTitle(Restriction? restriction) {
  final label = restriction == null ? '' : restrictionLabel(restriction);
  return label.isEmpty ? 'Décision de modération' : label;
}

/// Whether the statement can still be contested: in force, and within its 6 months.
bool contestable(StatementOfReasons decision, DateTime now) =>
    decision.reversedAt == null && decision.contestableUntil != null && decision.contestableUntil!.isAfter(now);

/// « Décisions de modération »: every decision that restricted something of the person's.
class DecisionsScreen extends ConsumerWidget {
  const DecisionsScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final decisions = ref.watch(myDecisionsProvider);
    final theme = Theme.of(context);
    return Scaffold(
      appBar: AppBar(title: const Text('Décisions de modération'), centerTitle: false),
      body: switch (decisions) {
        AsyncData(:final value) => ListView(
          padding: const EdgeInsets.fromLTRB(AppSpace.gutter, AppSpace.s2, AppSpace.gutter, AppSpace.s6),
          children: [
            Text(
              'Chaque fois que l’équipe de modération restreint une de vos annonces, un de vos messages, votre page '
              'professionnelle ou votre compte, elle vous explique pourquoi. Vous pouvez contester une décision '
              'pendant 6 mois.',
              style: theme.textTheme.bodyMedium,
            ),
            const SizedBox(height: AppSpace.s4),
            if (value.isEmpty)
              const AppCard(child: Text('Aucune décision de modération ne vous concerne.'))
            else
              for (final decision in value.where((d) => d.id != null)) ...[
                _DecisionTile(decision),
                const SizedBox(height: AppSpace.s2),
              ],
          ],
        ),
        AsyncError(:final error) => FailureView(error: error, onRetry: () => ref.invalidate(myDecisionsProvider)),
        _ => const LoadingView(),
      },
    );
  }
}

class _DecisionTile extends StatelessWidget {
  const _DecisionTile(this.decision);

  final StatementOfReasons decision;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final meta = [?decision.reasonLabel, decisionDay(decision.decidedAt)].where((part) => part.isNotEmpty).join(' · ');
    return AppCard(
      onTap: () => context.push('${AccountLocations.decisions}/${decision.id}'),
      child: Row(
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  children: [
                    Flexible(child: Text(decisionTitle(decision.restriction), style: theme.textTheme.titleMedium)),
                    if (decision.reversedAt != null) ...[const SizedBox(width: AppSpace.s2), const SpecChip('Annulée')],
                  ],
                ),
                if (decision.subjectLabel != null) Text(decision.subjectLabel!, style: theme.textTheme.bodyMedium),
                if (meta.isNotEmpty) Text(meta, style: theme.textTheme.bodySmall),
              ],
            ),
          ),
          const Icon(LucideIcons.chevronRight, size: AppSizes.icon, color: AppColors.inkSoft),
        ],
      ),
    );
  }
}

/// One statement of reasons: what was done, why, what led to it, the rule, and how to contest it.
/// The texts are the server's, stored at the decision, so the app says what the e-mail said.
class DecisionScreen extends ConsumerWidget {
  const DecisionScreen({super.key, required this.id, this.now});

  final String id;

  /// The clock, for the contest period. Tests set it.
  final DateTime Function()? now;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final decision = ref.watch(myDecisionProvider(id));
    return Scaffold(
      appBar: AppBar(title: Text(decisionTitle(decision.value?.restriction)), centerTitle: false),
      body: switch (decision) {
        AsyncData(:final value) => _Statement(value, now: (now ?? DateTime.now)()),
        AsyncError(:final error) => FailureView(error: error, onRetry: () => ref.invalidate(myDecisionProvider(id))),
        _ => const LoadingView(),
      },
    );
  }
}

class _Statement extends StatelessWidget {
  const _Statement(this.decision, {required this.now});

  final StatementOfReasons decision;
  final DateTime now;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final why = [if (decision.reasonLabel != null) 'Motif : ${decision.reasonLabel}.', ?decision.facts].join('\n\n');
    final String contest;
    if (contestable(decision, now)) {
      contest =
          'Vous pouvez contester cette décision jusqu’au ${decisionDay(decision.contestableUntil)}, en écrivant à '
          'l’adresse indiquée dans l’e-mail qui vous l’a annoncée ou dans les conditions d’utilisation.';
    } else if (decision.reversedAt != null) {
      contest = 'Cette décision a été annulée : il n’y a rien à contester.';
    } else {
      contest = 'Le délai de 6 mois pour contester cette décision est passé.';
    }
    return ListView(
      padding: const EdgeInsets.fromLTRB(AppSpace.gutter, AppSpace.s2, AppSpace.gutter, AppSpace.s6),
      children: [
        Text('Décision du ${decisionDay(decision.decidedAt)}', style: theme.textTheme.bodyMedium),
        if (decision.reversedAt != null) ...[
          const SizedBox(height: AppSpace.s3),
          AppCard(child: Text('Cette décision a été annulée le ${decisionDay(decision.reversedAt)}.')),
        ],
        const SizedBox(height: AppSpace.s3),
        AppCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              _Part('Ce que nous avons fait', decision.summary ?? ''),
              if (why.isNotEmpty) _Part('Pourquoi', why),
              _Part('Ce qui a conduit à cette décision', decision.trigger ?? ''),
              _Part('La règle appliquée', decision.rule ?? ''),
              _Part(
                'Contester la décision',
                '$contest Vous pouvez aussi vous adresser à un organisme de règlement extrajudiciaire des litiges '
                    'certifié (article 21 du règlement sur les services numériques), ou saisir le juge.',
                last: true,
              ),
            ],
          ),
        ),
      ],
    );
  }
}

class _Part extends StatelessWidget {
  const _Part(this.title, this.body, {this.last = false});

  final String title;
  final String body;
  final bool last;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: EdgeInsets.only(bottom: last ? 0 : AppSpace.s4),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Semantics(header: true, child: Text(title, style: theme.textTheme.titleSmall)),
          const SizedBox(height: AppSpace.s1),
          Text(body, style: theme.textTheme.bodyMedium),
        ],
      ),
    );
  }
}
