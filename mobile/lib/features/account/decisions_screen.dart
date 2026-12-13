import 'package:autox_api/autox_api.dart'
    show AppealRequest, AppealStatus, AppealSummary, Restriction, StatementOfReasons;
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
import 'widgets/form_parts.dart' show FormError;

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
              _Contest(decision, now: now),
            ],
          ),
        ),
      ],
    );
  }
}

/// The longest appeal the API takes, and the shortest that says something.
const appealMaxLength = 4000;
const appealMinLength = 10;

/// "Contester la décision" (DSA Art. 20): the form while the decision can be contested, then
/// where the appeal stands — the web's decision page.
class _Contest extends ConsumerStatefulWidget {
  const _Contest(this.decision, {required this.now});

  final StatementOfReasons decision;
  final DateTime now;

  @override
  ConsumerState<_Contest> createState() => _ContestState();
}

class _ContestState extends ConsumerState<_Contest> {
  final _text = TextEditingController();
  AppealSummary? _sent;
  bool _sending = false;
  String? _failure;

  @override
  void initState() {
    super.initState();
    _text.addListener(() => setState(() {}));
  }

  @override
  void dispose() {
    _text.dispose();
    super.dispose();
  }

  bool get _canSend => !_sending && _text.text.trim().length >= appealMinLength;

  Future<void> _send() async {
    final id = widget.decision.id;
    if (!_canSend || id == null) {
      return;
    }
    setState(() {
      _sending = true;
      _failure = null;
    });
    try {
      final response = await ref
          .read(profileApiProvider)
          .contestDecision(
            id: id,
            appealRequest: AppealRequest(text: _text.text.trim()),
          );
      if (mounted) {
        setState(() {
          _sending = false;
          _sent = response.data;
        });
      }
    } on Object catch (error) {
      if (mounted) {
        setState(() {
          _sending = false;
          _failure = ApiFailure.from(error).message;
        });
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final decision = widget.decision;
    final appeal = _sent ?? decision.appeal;
    final Widget body;
    if (appeal != null) {
      body = AppealStatusNote(appeal);
    } else if (contestable(decision, widget.now)) {
      body = Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            'Vous pouvez contester cette décision jusqu’au ${decisionDay(decision.contestableUntil)}, une fois. '
            'Un autre modérateur que celui qui l’a prise la réexamine, et vous recevez sa réponse par e-mail.',
            style: theme.textTheme.bodyMedium,
          ),
          const SizedBox(height: AppSpace.s3),
          TextField(
            key: const Key('appeal-text'),
            controller: _text,
            enabled: !_sending,
            minLines: 4,
            maxLines: 8,
            maxLength: appealMaxLength,
            decoration: const InputDecoration(
              labelText: 'Pourquoi cette décision devrait-elle être revue ?',
              alignLabelWithHint: true,
              border: OutlineInputBorder(),
            ),
          ),
          if (_failure != null) ...[const SizedBox(height: AppSpace.s2), FormError(_failure)],
          const SizedBox(height: AppSpace.s2),
          FilledButton(onPressed: _canSend ? _send : null, child: Text(_sending ? 'Envoi…' : 'Contester')),
        ],
      );
    } else {
      body = Text(
        decision.reversedAt != null
            ? 'Cette décision a été annulée : il n’y a rien à contester.'
            : 'Le délai de 6 mois pour contester cette décision est passé.',
        style: theme.textTheme.bodyMedium,
      );
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Semantics(header: true, child: Text('Contester la décision', style: theme.textTheme.titleSmall)),
        const SizedBox(height: AppSpace.s1),
        body,
        const SizedBox(height: AppSpace.s3),
        Text(
          'Vous pouvez aussi vous adresser à un organisme de règlement extrajudiciaire des litiges certifié '
          '(article 21 du règlement sur les services numériques), ou saisir le juge.',
          style: theme.textTheme.bodySmall,
        ),
      ],
    );
  }
}

/// Where an appeal stands, for the person who made it: sent and waiting, or decided with the
/// moderator's reasons.
class AppealStatusNote extends StatelessWidget {
  const AppealStatusNote(this.appeal, {super.key});

  final AppealSummary appeal;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final pending = appeal.status == AppealStatus.PENDING;
    return Container(
      key: Key('appeal-${appeal.status.name}'),
      padding: const EdgeInsets.all(AppSpace.s3),
      decoration: BoxDecoration(
        color: theme.colorScheme.surfaceContainerHighest,
        borderRadius: BorderRadius.circular(AppRadius.md),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(appealStatusLabels[appeal.status.name] ?? '', style: theme.textTheme.titleSmall),
          Text('Contestation envoyée le ${decisionDay(appeal.submittedAt)}', style: theme.textTheme.bodySmall),
          const SizedBox(height: AppSpace.s2),
          if (pending)
            Text(
              'Un autre modérateur que celui qui a pris la décision la réexamine. Vous recevrez sa réponse par e-mail.',
              style: theme.textTheme.bodyMedium,
            )
          else ...[
            Text('Décidé le ${decisionDay(appeal.decidedAt)}.', style: theme.textTheme.bodyMedium),
            if (appeal.reasons != null) ...[
              const SizedBox(height: AppSpace.s1),
              Text(appeal.reasons!, style: theme.textTheme.bodyMedium),
            ],
          ],
        ],
      ),
    );
  }
}

class _Part extends StatelessWidget {
  const _Part(this.title, this.body);

  final String title;
  final String body;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.only(bottom: AppSpace.s4),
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
