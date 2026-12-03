import 'package:autox_api/autox_api.dart' show AssistantBlock, ErrorCode;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/labels/linked_text.dart';
import '../../core/theme/tokens.dart';
import '../../core/widgets/pending.dart';
import '../listing/listing_providers.dart';
import '../search/search_locations.dart';
import 'assistant_blocks.dart';
import 'assistant_controller.dart';
import 'assistant_text.dart';

/// The assistant's place in the app.
const assistantLocation = '/assistant';

/// The assistant opened from a listing's page, with that listing as the turns' context.
String assistantAboutListing(String listingId) =>
    Uri(path: assistantLocation, queryParameters: {'annonce': listingId}).toString();

/// The errors after which the ordinary search is offered under the message. A spent quota offers
/// it once, in the banner at the top of the thread.
const _offerSearch = {ErrorCode.ASSISTANT_UNAVAILABLE, ErrorCode.ASSISTANT_SLOW};

/// Assistant AutoX, `/assistant` (docs/assistant-plan.md, 8.3): a full screen over the tabs, the
/// Messages conversation's parts. Its name and « Assistant automatique (IA) » always in view, the
/// notice before the first message (section 4), the conversation, then the pill composer.
///
/// Each new answer is announced by TalkBack, politely, by its blocks' headings rather than read out
/// whole; "thinking" is a sentence, not only a spinner.
class AssistantScreen extends ConsumerStatefulWidget {
  const AssistantScreen({super.key, this.listingId});

  /// The listing whose page it was opened from: sent as each turn's context.
  final String? listingId;

  @override
  ConsumerState<AssistantScreen> createState() => _AssistantScreenState();
}

class _AssistantScreenState extends ConsumerState<AssistantScreen> {
  final _draft = TextEditingController();
  final _focus = FocusNode();
  final _scroll = ScrollController();
  final _lastAsked = GlobalKey();

  @override
  void initState() {
    super.initState();
    _draft.addListener(() => setState(() {}));
  }

  @override
  void dispose() {
    _draft.dispose();
    _focus.dispose();
    _scroll.dispose();
    super.dispose();
  }

  AssistantController get _assistant => ref.read(assistantProvider.notifier);

  /// A message sent since the screen was opened: the listing's suggestions are used up.
  bool _asked = false;

  void _send(String text) {
    if (text.trim().isEmpty || !_assistant.canSend) {
      return;
    }
    _assistant.send(text, listingId: widget.listingId);
    _draft.clear();
    setState(() => _asked = true);
  }

  /// A refusal's way forward: the first words of a message, to finish.
  void _start(String text) {
    _draft.value = TextEditingValue(
      text: text,
      selection: TextSelection.collapsed(offset: text.length),
    );
    _focus.requestFocus();
  }

  /// Stops the wait; the message comes back to the composer, to send again or change.
  void _cancelRetry() {
    final text = _assistant.cancelRetry();
    if (text != null) {
      _start(text);
    }
  }

  void _newConversation() {
    _assistant.reset();
    _draft.clear();
  }

  /// A new answer is read from its start: the message it answers goes to the top of the thread.
  /// While waiting, the bottom of the thread is what is in view.
  void _follow(AssistantConversation? previous, AssistantConversation next) {
    final answered = next.entries.isNotEmpty && next.entries.last is! UserEntry;
    final changed =
        previous == null ||
        previous.entries.length != next.entries.length ||
        previous.pending != next.pending ||
        (previous.retrying == null) != (next.retrying == null);
    if (!changed) {
      return;
    }
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || !_scroll.hasClients) {
        return;
      }
      final asked = _lastAsked.currentContext;
      if (answered && asked != null) {
        Scrollable.ensureVisible(asked, duration: const Duration(milliseconds: 200));
      } else {
        _scroll.animateTo(
          _scroll.position.maxScrollExtent,
          duration: const Duration(milliseconds: 200),
          curve: Curves.easeOut,
        );
      }
    });
  }

  /// What TalkBack says about the latest entry.
  String _announcement(AssistantConversation conversation) {
    final retry = conversation.retrying;
    if (retry != null) {
      // The wait is announced once, as it starts: not each second of the countdown.
      return assistantFill('retryingAnnounced', {'seconds': '${retry.total}'});
    }
    final last = conversation.entries.isEmpty ? null : conversation.entries.last;
    return switch (last) {
      null || UserEntry() => conversation.pending ? assistantWord('thinking') : '',
      ErrorEntry(:final message) => message,
      AnswerEntry(:final blocks) =>
        '${assistantWord('answer')} : ${{for (final block in blocks) blockHeading(block.type)}.join(', ')}.',
    };
  }

  @override
  Widget build(BuildContext context) {
    ref.listen(assistantProvider, _follow);
    final conversation = ref.watch(assistantProvider);
    final capabilities = ref.watch(assistantCapabilitiesProvider).value;
    final busy = conversation.spent || capabilities?.available == false;
    final maxLength = capabilities?.maxMessageLength ?? defaultAssistantMaxMessage;
    final theme = Theme.of(context);
    final lastAsked = conversation.entries.lastIndexWhere((entry) => entry is UserEntry);
    final canSendNow = !conversation.pending && conversation.retrying == null && !conversation.over && !busy;

    final thread = <Widget>[
      if (busy) _BusyBanner(onSearch: () => context.go(searchHomeLocation)),
      if (conversation.entries.isEmpty) _Notice(onOpen: (path) => openSitePath(ref, path)),
      for (final (index, entry) in conversation.entries.indexed)
        switch (entry) {
          UserEntry(:final text) => _UserBubble(key: index == lastAsked ? _lastAsked : null, text: text),
          AnswerEntry(:final blocks) => _Answer(blocks: blocks, onReply: _send, onStarter: _start),
          ErrorEntry(:final message, :final code) => _Failure(
            message: message,
            onSearch: _offerSearch.contains(code) ? () => context.go(searchHomeLocation) : null,
          ),
        },
      if (conversation.pending) const _Thinking(),
      if (conversation.retrying case final retry?)
        _Retrying(text: assistantFill('retrying', {'seconds': '${retry.seconds}'}), onCancel: _cancelRetry),
      if (conversation.over)
        Align(
          alignment: Alignment.centerLeft,
          child: FilledButton(onPressed: _newConversation, child: Text(assistantWord('newConversation'))),
        ),
    ];

    return Scaffold(
      backgroundColor: AppColors.page,
      appBar: AppBar(
        centerTitle: false,
        titleSpacing: 0,
        title: Semantics(
          container: true,
          header: true,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(assistantWord('name'), maxLines: 1, overflow: TextOverflow.ellipsis),
              Text(
                assistantWord('subtitle'),
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: theme.textTheme.labelSmall,
              ),
            ],
          ),
        ),
        actions: [
          IconButton(
            tooltip: assistantWord('newConversation'),
            onPressed: conversation.entries.isEmpty ? null : _newConversation,
            icon: const Icon(LucideIcons.squarePen, size: AppSizes.icon),
          ),
          const SizedBox(width: AppSpace.s1),
        ],
      ),
      body: Column(
        children: [
          Expanded(
            // Built whole, not lazily: a conversation is short (the server ends it after a dozen
            // turns), and following it to its end or to the last question must land exactly.
            child: SingleChildScrollView(
              controller: _scroll,
              padding: const EdgeInsets.fromLTRB(AppSpace.gutter, AppSpace.s3, AppSpace.gutter, AppSpace.s4),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  for (final (index, part) in thread.indexed) ...[
                    if (index > 0) const SizedBox(height: AppSpace.s3),
                    part,
                  ],
                ],
              ),
            ),
          ),
          // Polite: each answer announced by its headings, each failure by its sentence.
          Semantics(
            container: true,
            liveRegion: true,
            label: _announcement(conversation),
            child: const SizedBox(width: double.infinity, height: 1),
          ),
          if (widget.listingId case final listingId?)
            _ListingContext(listingId: listingId, onSuggestion: canSendNow && !_asked ? _send : null),
          _Composer(
            controller: _draft,
            focus: _focus,
            maxLength: maxLength,
            enabled: !busy && !conversation.over,
            canSend: _draft.text.trim().isNotEmpty && canSendNow,
            pending: conversation.pending,
            onSend: () => _send(_draft.text),
          ),
        ],
      ),
    );
  }
}

/// The notice, before the first message: an automatic assistant that can be wrong, the page
/// being what counts, no personal data; « En savoir plus » opens the privacy page's section.
class _Notice extends StatelessWidget {
  const _Notice({required this.onOpen});

  final ValueChanged<String> onOpen;

  @override
  Widget build(BuildContext context) => _Panel(
    accent: AppColors.accent,
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const Icon(LucideIcons.info, size: AppSizes.iconSmall, color: AppColors.accentStrong),
        const SizedBox(width: AppSpace.s2),
        Expanded(
          child: LinkedText(
            assistantWord('notice'),
            onOpen: onOpen,
            style: Theme.of(context).textTheme.bodySmall?.copyWith(color: AppColors.ink),
          ),
        ),
      ],
    ),
  );
}

/// The day's quota spent: the ordinary search instead.
class _BusyBanner extends StatelessWidget {
  const _BusyBanner({required this.onSearch});

  final VoidCallback onSearch;

  @override
  Widget build(BuildContext context) => _Panel(
    accent: AppColors.warn,
    child: Semantics(
      container: true,
      liveRegion: true,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(assistantWord('busyToday'), style: Theme.of(context).textTheme.bodyMedium),
          _SearchButton(onTap: onSearch),
        ],
      ),
    ),
  );
}

/// A white panel with a coloured edge: the notice, the busy banner.
class _Panel extends StatelessWidget {
  const _Panel({required this.accent, required this.child});

  final Color accent;
  final Widget child;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(AppSpace.s3),
    decoration: BoxDecoration(
      color: AppColors.surface,
      borderRadius: const BorderRadius.all(Radius.circular(AppRadius.md)),
      border: Border(left: BorderSide(color: accent, width: 3)),
    ),
    child: child,
  );
}

/// Opened from a listing's page, above the composer, whatever the conversation was about before:
/// which listing the next turn is about (« À propos de : Peugeot 208 »), and its three questions
/// until a message is sent. The listing is each turn's context; the server makes it the focus.
class _ListingContext extends ConsumerWidget {
  const _ListingContext({required this.listingId, required this.onSuggestion});

  final String listingId;

  /// Null once a message was sent from this screen, or while none can be.
  final ValueChanged<String>? onSuggestion;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final vehicle = ref.watch(listingDetailProvider(listingId)).value?.vehicle;
    final name = [vehicle?.make, vehicle?.model].whereType<String>().where((part) => part.isNotEmpty).join(' ');
    final about = name.isEmpty ? assistantWord('aboutThisListing') : assistantFill('aboutListing', {'listing': name});
    final theme = Theme.of(context);
    return Container(
      key: const ValueKey('assistant-listing-context'),
      width: double.infinity,
      color: AppColors.surface,
      padding: const EdgeInsets.fromLTRB(AppSpace.gutter, AppSpace.s3, AppSpace.gutter, 0),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const Icon(LucideIcons.carFront, size: AppSizes.iconSmall, color: AppColors.inkSoft),
              const SizedBox(width: AppSpace.s2),
              Expanded(
                child: Text(
                  about,
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: theme.textTheme.labelLarge?.copyWith(color: AppColors.ink),
                ),
              ),
            ],
          ),
          if (onSuggestion case final onTap?)
            Semantics(
              container: true,
              label: assistantWord('suggestions'),
              explicitChildNodes: true,
              child: Padding(
                padding: const EdgeInsets.only(top: AppSpace.s2),
                child: Wrap(
                  spacing: AppSpace.s2,
                  runSpacing: AppSpace.s2,
                  children: [
                    for (final key in const ['suggestPrice', 'suggestFinance', 'suggestSimilar'])
                      OutlinedButton(
                        style: OutlinedButton.styleFrom(minimumSize: const Size(AppSizes.touch, AppSizes.touch)),
                        onPressed: () => onTap(assistantWord(key)),
                        child: Text(assistantWord(key)),
                      ),
                  ],
                ),
              ),
            ),
        ],
      ),
    );
  }
}

class _UserBubble extends StatelessWidget {
  const _UserBubble({super.key, required this.text});

  final String text;

  @override
  Widget build(BuildContext context) => Align(
    alignment: Alignment.centerRight,
    child: ConstrainedBox(
      constraints: BoxConstraints(maxWidth: MediaQuery.sizeOf(context).width * 0.85),
      child: Semantics(
        container: true,
        label: '${assistantWord('you')} : $text',
        excludeSemantics: true,
        child: Container(
          padding: const EdgeInsets.symmetric(horizontal: AppSpace.s4, vertical: AppSpace.s3),
          decoration: const BoxDecoration(
            color: AppColors.accent,
            borderRadius: BorderRadius.only(
              topLeft: Radius.circular(AppRadius.lg),
              topRight: Radius.circular(AppRadius.lg),
              bottomLeft: Radius.circular(AppRadius.lg),
              bottomRight: Radius.circular(AppRadius.xs),
            ),
          ),
          child: Text(text, style: Theme.of(context).textTheme.bodyMedium?.copyWith(color: AppColors.accentInk)),
        ),
      ),
    ),
  );
}

/// One answer: its blocks, on a white card.
class _Answer extends StatelessWidget {
  const _Answer({required this.blocks, required this.onReply, required this.onStarter});

  final List<AssistantBlock> blocks;
  final ValueChanged<String> onReply;
  final ValueChanged<String> onStarter;

  @override
  Widget build(BuildContext context) => Semantics(
    container: true,
    explicitChildNodes: true,
    label: assistantWord('answer'),
    child: Container(
      width: double.infinity,
      padding: const EdgeInsets.all(AppSpace.s3),
      decoration: const BoxDecoration(
        color: AppColors.surface,
        borderRadius: BorderRadius.all(Radius.circular(AppRadius.lg)),
        boxShadow: AppShadows.card,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          for (final (index, block) in blocks.indexed) ...[
            if (index > 0) const SizedBox(height: AppSpace.s4),
            AssistantBlockView(block: block, onReply: onReply, onStarter: onStarter),
          ],
        ],
      ),
    ),
  );
}

/// A turn that failed: why, and the ordinary search when the assistant cannot help today.
class _Failure extends StatelessWidget {
  const _Failure({required this.message, this.onSearch});

  final String message;
  final VoidCallback? onSearch;

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      Container(
        width: double.infinity,
        padding: const EdgeInsets.all(AppSpace.s3),
        decoration: const BoxDecoration(
          color: AppColors.dangerSoft,
          borderRadius: BorderRadius.all(Radius.circular(AppRadius.md)),
        ),
        child: Text(message, style: Theme.of(context).textTheme.bodyMedium?.copyWith(color: AppColors.danger)),
      ),
      if (onSearch != null) _SearchButton(onTap: onSearch!),
    ],
  );
}

class _SearchButton extends StatelessWidget {
  const _SearchButton({required this.onTap});

  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => TextButton(
    style: TextButton.styleFrom(
      minimumSize: const Size(AppSizes.touch, AppSizes.touch),
      padding: const EdgeInsets.symmetric(horizontal: AppSpace.s1),
    ),
    onPressed: onTap,
    child: Text(assistantWord('classicSearch')),
  );
}

/// "Thinking", as a sentence beside the spinner.
class _Thinking extends StatelessWidget {
  const _Thinking();

  @override
  Widget build(BuildContext context) => Row(
    children: [
      const ExcludeSemantics(child: SizedBox.square(dimension: 16, child: CircularProgressIndicator(strokeWidth: 2))),
      const SizedBox(width: AppSpace.s2),
      Expanded(child: Text(assistantWord('thinking'), style: Theme.of(context).textTheme.bodySmall)),
    ],
  );
}

/// A short busy minute, counted down: the same message goes again by itself, unless cancelled.
class _Retrying extends StatelessWidget {
  const _Retrying({required this.text, required this.onCancel});

  final String text;
  final VoidCallback onCancel;

  @override
  Widget build(BuildContext context) => Container(
    key: const ValueKey('assistant-retrying'),
    padding: const EdgeInsets.fromLTRB(AppSpace.s3, AppSpace.s1, AppSpace.s1, AppSpace.s1),
    decoration: const BoxDecoration(
      color: AppColors.warnSoft,
      borderRadius: BorderRadius.all(Radius.circular(AppRadius.md)),
    ),
    child: Row(
      children: [
        Expanded(
          child: Text(text, style: Theme.of(context).textTheme.bodySmall?.copyWith(color: AppColors.ink)),
        ),
        TextButton(
          style: TextButton.styleFrom(minimumSize: const Size(AppSizes.touch, AppSizes.touch)),
          onPressed: onCancel,
          child: Text(assistantWord('cancelRetry')),
        ),
      ],
    ),
  );
}

/// The pill composer and its 48 dp send button, as in a Messages conversation, with the count of
/// characters under it.
class _Composer extends StatelessWidget {
  const _Composer({
    required this.controller,
    required this.focus,
    required this.maxLength,
    required this.enabled,
    required this.canSend,
    required this.pending,
    required this.onSend,
  });

  final TextEditingController controller;
  final FocusNode focus;
  final int maxLength;
  final bool enabled;
  final bool canSend;
  final bool pending;
  final VoidCallback onSend;

  @override
  Widget build(BuildContext context) {
    const pill = OutlineInputBorder(
      borderRadius: BorderRadius.all(Radius.circular(AppRadius.pill)),
      borderSide: BorderSide.none,
    );
    return DecoratedBox(
      decoration: const BoxDecoration(color: AppColors.surface, boxShadow: AppShadows.floating),
      child: SafeArea(
        top: false,
        child: Padding(
          padding: const EdgeInsets.fromLTRB(AppSpace.gutter, AppSpace.s3, AppSpace.s3, AppSpace.s1),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                crossAxisAlignment: CrossAxisAlignment.end,
                children: [
                  Expanded(
                    child: TextField(
                      controller: controller,
                      focusNode: focus,
                      enabled: enabled,
                      minLines: 1,
                      maxLines: 4,
                      maxLength: maxLength,
                      textCapitalization: TextCapitalization.sentences,
                      textInputAction: TextInputAction.send,
                      onSubmitted: (_) => onSend(),
                      decoration: InputDecoration(
                        // The label stays the field's name for TalkBack; on screen it is the
                        // placeholder, and gives way to the text.
                        labelText: assistantWord('composerLabel'),
                        floatingLabelBehavior: FloatingLabelBehavior.never,
                        fillColor: AppColors.surfaceSunk,
                        contentPadding: const EdgeInsets.symmetric(horizontal: AppSpace.s5, vertical: AppSpace.s3),
                        border: pill,
                        enabledBorder: pill,
                        disabledBorder: pill,
                        focusedBorder: const OutlineInputBorder(
                          borderRadius: BorderRadius.all(Radius.circular(AppRadius.pill)),
                          borderSide: BorderSide(color: AppColors.accent, width: 2),
                        ),
                        counterText: '',
                      ),
                    ),
                  ),
                  const SizedBox(width: AppSpace.s2),
                  IconButton.filled(
                    style: IconButton.styleFrom(
                      minimumSize: const Size.square(AppSizes.touch),
                      backgroundColor: AppColors.accent,
                      foregroundColor: AppColors.accentInk,
                      disabledBackgroundColor: AppColors.surfaceSunk,
                      disabledForegroundColor: AppColors.inkFaint,
                    ),
                    tooltip: assistantWord('send'),
                    onPressed: canSend ? onSend : null,
                    icon: Icon(LucideIcons.send, size: AppSizes.icon, semanticLabel: assistantWord('send')),
                  ),
                ],
              ),
              Padding(
                padding: const EdgeInsets.only(top: AppSpace.s1, right: AppSpace.s7 + AppSpace.s1),
                child: Text(
                  assistantFill('counter', {'count': '${controller.text.length}', 'max': '$maxLength'}),
                  textAlign: TextAlign.end,
                  style: Theme.of(context).textTheme.labelSmall,
                ),
              ),
              ColdStartHint(pending: pending),
            ],
          ),
        ),
      ),
    );
  }
}
