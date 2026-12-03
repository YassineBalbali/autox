import 'dart:async';

import 'package:autox_api/autox_api.dart'
    show AssistantBlock, AssistantCapabilities, AssistantNoAnswerReason, AssistantUnavailableReason, ErrorCode;
import 'package:dio/dio.dart' show DioException;
import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/api/api_failure.dart';
import '../../core/api/api_providers.dart';
import '../../core/labels/labels.g.dart' show errorCodeLabel;

/// Assistant AutoX in the app (docs/assistant-plan.md, 8.3): whether this server has it, and the
/// conversation. The web's `features/assistant/assistant.ts`, rule for rule.

/// What the server allows when it says nothing: the API's own limit.
const defaultAssistantMaxMessage = 500;

/// A busy minute this short is waited out by the screen itself, then the message sent again.
const autoRetryMaxSeconds = 30;

/// Times the same message is sent again after a busy minute, before the wait is left to the user.
const maxAutoRetries = 2;

/// The API's paths, as `frontend/openapi.json` declares them; `assistant_contract_test.dart` holds
/// them to it, so the app and the server cannot drift apart. A path the server does not map answers
/// 401 to an anonymous request, which once read here as an expired session.
const assistantCapabilitiesPath = '/api/v1/assistant/capabilities';
const assistantTurnPath = '/api/v1/assistant/turns';

/// The server's answer, or null when it cannot be asked. Asked once, by the first screen that
/// offers the assistant; a pull to refresh on the Rechercher home asks again.
final assistantCapabilitiesProvider = FutureProvider<AssistantCapabilities?>((ref) async {
  try {
    final response = await ref.watch(dioProvider).get<Map<String, dynamic>>(assistantCapabilitiesPath);
    final body = response.data;
    return body == null ? null : AssistantCapabilities.fromJson(body);
  } on Object {
    return null;
  }
});

/// Whether to show the assistant's entries at all: the server has it, and says it is available.
/// Off (`DISABLED`), its day spent (`BUSY`), or no answer: nothing is shown. There is no flag of
/// the app's own; the switch is the server's.
final assistantOfferedProvider = Provider<bool>((ref) {
  final capabilities = ref.watch(assistantCapabilitiesProvider).value;
  return capabilities != null && capabilities.available && capabilities.reason != AssistantUnavailableReason.DISABLED;
});

/// One line of the conversation as shown: the user's message, an answer, or a turn that failed.
@immutable
sealed class AssistantEntry {
  const AssistantEntry(this.id);

  final int id;
}

class UserEntry extends AssistantEntry {
  const UserEntry(super.id, this.text);

  final String text;
}

class AnswerEntry extends AssistantEntry {
  const AnswerEntry(super.id, this.blocks);

  final List<AssistantBlock> blocks;
}

class ErrorEntry extends AssistantEntry {
  const ErrorEntry(super.id, this.message, this.code);

  final String message;

  /// The API's code; null for a failure of the phone's own (offline, a timeout).
  final ErrorCode? code;
}

/// A busy minute being waited out: the seconds left, and the wait announced.
typedef AssistantRetry = ({int seconds, int total});

@immutable
class AssistantConversation {
  const AssistantConversation({this.entries = const [], this.pending = false, this.retrying, this.spent = false});

  final List<AssistantEntry> entries;

  /// A turn on its way.
  final bool pending;

  /// A busy minute being waited out before the message goes again; null otherwise.
  final AssistantRetry? retrying;

  /// The day's quota spent during this visit, which the capabilities asked earlier could not know.
  final bool spent;

  /// The server said the conversation is over: only a new one can follow.
  bool get over => entries.any(
    (entry) =>
        entry is AnswerEntry && entry.blocks.any((block) => block.reason == AssistantNoAnswerReason.CONVERSATION_OVER),
  );

  AssistantConversation copyWith({
    List<AssistantEntry>? entries,
    bool? pending,
    Object? retrying = _keep,
    bool? spent,
  }) => AssistantConversation(
    entries: entries ?? this.entries,
    pending: pending ?? this.pending,
    retrying: identical(retrying, _keep) ? this.retrying : retrying as AssistantRetry?,
    spent: spent ?? this.spent,
  );
}

const _keep = Object();

/// The conversation, kept in memory only: no shared preferences, no file, nothing on the server
/// (D4). It survives moving between screens and tabs, and goes with the app's process.
///
/// The state the server returns is kept as the JSON it came in and sent back as it is, as the
/// API asks: the server validates it, and a round trip through the generated models could change
/// it (a value newer than this build would come back as `unknown_default_open_api`).
///
/// A busy minute of [autoRetryMaxSeconds] or less is waited out: the screen counts down and
/// the same message goes again, at most [maxAutoRetries] times; the user can cancel and gets
/// the message back to edit. Any other failure is said, and sending again is the user's choice.
class AssistantController extends Notifier<AssistantConversation> {
  Map<String, dynamic>? _state;
  int _nextId = 1;
  Timer? _retryTimer;
  String? _retryText;

  /// Bumped by [reset]: an answer to a conversation that was dropped meanwhile is ignored.
  int _generation = 0;

  @override
  AssistantConversation build() {
    ref.onDispose(() => _retryTimer?.cancel());
    return const AssistantConversation();
  }

  int get maxLength => ref.read(assistantCapabilitiesProvider).value?.maxMessageLength ?? defaultAssistantMaxMessage;

  /// Whether a message can go now: nothing on its way or waited out, the conversation not over,
  /// the day's quota not spent.
  bool get canSend {
    final now = state;
    return !now.pending && now.retrying == null && !now.over && !busy;
  }

  /// Offered, but not answering today.
  bool get busy => state.spent || ref.read(assistantCapabilitiesProvider).value?.available == false;

  /// Sends one message; the answer, or why there is none, is added to the entries.
  ///
  /// [listingId] is the listing the screen was opened from, if any: the server's `context`.
  void send(String text, {String? listingId}) {
    var message = text.trim().replaceAll(RegExp(r'\s+'), ' ');
    if (message.length > maxLength) {
      message = message.substring(0, maxLength);
    }
    if (message.isEmpty || !canSend) {
      return;
    }
    _add(UserEntry(_nextId++, message));
    unawaited(_request(message, listingId, 0));
  }

  /// Stops waiting out a busy minute. The message waiting is taken out of the conversation and
  /// returned, for the composer: nothing was answered, and nothing is lost.
  String? cancelRetry() {
    final text = _retryText;
    _stopRetry();
    if (text != null) {
      final entries = state.entries;
      final last = entries.isEmpty ? null : entries.last;
      if (last is UserEntry && last.text == text) {
        state = state.copyWith(entries: entries.sublist(0, entries.length - 1));
      }
    }
    return text;
  }

  /// Forgets everything: the next message starts a conversation.
  void reset() {
    _generation++;
    _retryTimer?.cancel();
    _retryTimer = null;
    _retryText = null;
    _state = null;
    state = AssistantConversation(spent: state.spent);
  }

  Future<void> _request(String message, String? listingId, int retries) async {
    final generation = _generation;
    state = state.copyWith(pending: true);
    try {
      final response = await ref
          .read(dioProvider)
          .post<Map<String, dynamic>>(
            assistantTurnPath,
            data: {
              'message': message,
              'state': ?_state,
              if (listingId != null) 'context': {'listingId': listingId},
            },
          );
      if (generation != _generation) {
        return;
      }
      final body = response.data ?? const <String, dynamic>{};
      final blocks = [
        for (final block in (body['blocks'] as List<dynamic>? ?? const []))
          AssistantBlock.fromJson(block as Map<String, dynamic>),
      ];
      _state = body['state'] as Map<String, dynamic>?;
      state = state.copyWith(pending: false);
      _add(AnswerEntry(_nextId++, blocks));
    } on Object catch (error) {
      if (generation != _generation) {
        return;
      }
      final failure = ApiFailure.from(error);
      state = state.copyWith(pending: false);
      if (_anonymousRefusal(error, failure)) {
        // Anonymous use is allowed (D3): a 401 to a request that carried no token is the server's
        // refusal, not a session that expired. Said as the assistant being unavailable.
        _add(ErrorEntry(_nextId++, errorCodeLabel(ErrorCode.ASSISTANT_UNAVAILABLE), ErrorCode.ASSISTANT_UNAVAILABLE));
        return;
      }
      final code = failure is ServerFailure ? failure.code : null;
      final wait = failure is ServerFailure ? failure.retryAfterSeconds : null;
      if (code == ErrorCode.ASSISTANT_BUSY && wait != null && wait <= autoRetryMaxSeconds && retries < maxAutoRetries) {
        _waitThenRetry(message, listingId, wait < 1 ? 1 : wait, retries + 1);
        return;
      }
      if (code == ErrorCode.ASSISTANT_QUOTA) {
        state = state.copyWith(spent: true);
      }
      _add(ErrorEntry(_nextId++, failure.message, code));
    }
  }

  /// A 401 to a request sent without a token: there was no session to expire.
  static bool _anonymousRefusal(Object error, ApiFailure failure) =>
      failure is ServerFailure &&
      failure.status == 401 &&
      error is DioException &&
      error.requestOptions.headers['Authorization'] == null;

  /// Counts a busy minute down, a second at a time, then sends the same message again.
  void _waitThenRetry(String message, String? listingId, int seconds, int retries) {
    _retryText = message;
    state = state.copyWith(retrying: (seconds: seconds, total: seconds));
    _retryTimer = Timer.periodic(const Duration(seconds: 1), (_) {
      final left = (state.retrying?.seconds ?? 1) - 1;
      if (left > 0) {
        state = state.copyWith(retrying: (seconds: left, total: seconds));
        return;
      }
      _stopRetry();
      unawaited(_request(message, listingId, retries));
    });
  }

  void _stopRetry() {
    _retryTimer?.cancel();
    _retryTimer = null;
    _retryText = null;
    state = state.copyWith(retrying: null);
  }

  void _add(AssistantEntry entry) => state = state.copyWith(entries: [...state.entries, entry]);
}

final assistantProvider = NotifierProvider<AssistantController, AssistantConversation>(AssistantController.new);
