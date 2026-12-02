import 'package:autox_api/autox_api.dart' show AssistantBlockType, AssistantNoAnswerReason, AssistantQuestion;

import '../../core/format/numbers.dart';
import '../../core/forms/validation.dart' show fill;
import '../../core/labels/labels.g.dart';
import '../../core/labels/linked_text.dart';

/// Assistant AutoX's French, as the web has it (`features/assistant/assistant.fr.ts`): every
/// fixed text from `frontend/labels.fr.json`, through `labels.g.dart`. The two clients cannot word
/// the same thing differently.

/// One of the assistant's words (`assistant.*` in the labels).
String assistantWord(String key) => assistantTexts[key]!;

/// [assistantWord] with its `{placeholders}` filled.
String assistantFill(String key, Map<String, String> values) => fill(assistantWord(key), values);

String blockHeading(AssistantBlockType type) => assistantBlockTypeLabel(type);

String reasonText(AssistantNoAnswerReason? reason) => reason == null ? '' : assistantNoAnswerReasonLabel(reason);

String questionText(AssistantQuestion? question) => question == null ? '' : assistantQuestionLabel(question);

/// « 1 234 € / mois ».
String perMonth(String amount) => assistantFill('perMonth', {'amount': amount});

/// « 5,9 », as the simulator writes a rate.
String decimalFr(num value) {
  final fixed = value.toStringAsFixed(2).replaceFirst(RegExp(r'\.?0+$'), '');
  return fixed.replaceAll('.', ',');
}

/// The words the help passages write in place of the contact address while the site has none:
/// the web's marked placeholder (`info-page.ts`), so a missing address cannot pass for a real one.
const contactPlaceholder = '[adresse de contact à compléter]';

/// A piece of a help passage: plain, bold, a link to a site path, or the contact address.
typedef GuideSegment = ({String text, bool strong, String? path, bool contact});

/// A help passage's paragraph split as the web splits it (`guide.ts`, `guideSegments`):
/// `**words**` bold, `[words](/path)` a link, which may sit inside bold, `{contact}` the address.
List<GuideSegment> guideSegments(String text) {
  final segments = <GuideSegment>[];
  final parts = text.split('**');
  for (final (index, part) in parts.indexed) {
    final strong = index.isOdd;
    for (final piece in linkedSegments(part)) {
      final words = piece.text.split('{contact}');
      for (final (at, chunk) in words.indexed) {
        if (at > 0) {
          segments.add((text: contactPlaceholder, strong: false, path: null, contact: true));
        }
        if (chunk.isNotEmpty) {
          segments.add((text: chunk, strong: strong, path: piece.path, contact: false));
        }
      }
    }
  }
  return segments;
}

/// « 40 000 km ».
String kilometres(int value) => formatKm(value);
