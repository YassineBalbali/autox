import 'package:material_ui/material_ui.dart';

import '../../../core/api/api_failure.dart';
import '../../../core/theme/tokens.dart';
import '../../../core/widgets/pending.dart';
import '../../account/widgets/form_parts.dart' show FormError;
import '../messaging_text.dart';

/// How a report ended, for the screen that opened the sheet.
enum ReportOutcome {
  /// Sent now.
  reported,

  /// The server already had this person's report (a listing's 409).
  alreadyReported,

  /// Signed out: a link to confirm the notice went to the address given.
  confirmationSent,
}

/// Who reports, signed out: the web's name and address.
typedef Reporter = ({String name, String email});

/// The web's report form, as a bottom sheet: a reason, a note ("Autre" requires one), the
/// good-faith declaration where [goodFaith] asks for it (a listing), what will happen, and
/// "Signaler". [send] makes the request and returns how it ended, or throws an
/// [ApiFailure] to show. The sheet closes with the outcome; dismissed, with null.
class ReportSheet<R extends Enum> extends StatefulWidget {
  const ReportSheet({
    super.key,
    required this.title,
    required this.reasons,
    required this.noteMaxLength,
    required this.hint,
    required this.send,
    this.goodFaith = false,
    this.sendAsGuest,
    this.onSignIn,
  });

  final String title;
  final List<(R, String)> reasons;
  final int noteMaxLength;
  final String hint;
  final Future<ReportOutcome> Function(R reason, String? note) send;

  /// Whether the sender must declare the report made in good faith before sending (DSA Art. 16(2)(d)).
  final bool goodFaith;

  /// Signed out: the sheet asks for a name and an address, and sends with this instead of [send].
  final Future<ReportOutcome> Function(R reason, String? note, Reporter who)? sendAsGuest;

  /// Signed out: « Se connecter » in the sheet, for someone with an account.
  final VoidCallback? onSignIn;

  /// Opens the sheet over [context].
  static Future<ReportOutcome?> open<R extends Enum>(
    BuildContext context, {
    required String title,
    required List<(R, String)> reasons,
    required int noteMaxLength,
    required String hint,
    required Future<ReportOutcome> Function(R reason, String? note) send,
    bool goodFaith = false,
    Future<ReportOutcome> Function(R reason, String? note, Reporter who)? sendAsGuest,
    VoidCallback? onSignIn,
  }) => showModalBottomSheet<ReportOutcome>(
    context: context,
    isScrollControlled: true,
    showDragHandle: true,
    builder: (_) => ReportSheet<R>(
      title: title,
      reasons: reasons,
      noteMaxLength: noteMaxLength,
      hint: hint,
      send: send,
      goodFaith: goodFaith,
      sendAsGuest: sendAsGuest,
      onSignIn: onSignIn,
    ),
  );

  @override
  State<ReportSheet<R>> createState() => _ReportSheetState<R>();
}

class _ReportSheetState<R extends Enum> extends State<ReportSheet<R>> {
  final _note = TextEditingController();
  final _name = TextEditingController();
  final _email = TextEditingController();
  R? _reason;
  bool _sending = false;
  bool _declared = false;
  String? _failure;

  @override
  void initState() {
    super.initState();
    _note.addListener(() => setState(() {}));
    _name.addListener(() => setState(() {}));
    _email.addListener(() => setState(() {}));
  }

  @override
  void dispose() {
    _note.dispose();
    _name.dispose();
    _email.dispose();
    super.dispose();
  }

  bool get _guest => widget.sendAsGuest != null;

  bool get _identified =>
      !_guest || (_name.text.trim().isNotEmpty && RegExp(r'^[^@\s]+@[^@\s]+\.[^@\s]+$').hasMatch(_email.text.trim()));

  bool get _canSubmit =>
      canSubmitReport(_reason?.name, _note.text) && (!widget.goodFaith || _declared) && _identified && !_sending;

  Future<void> _submit() async {
    final reason = _reason;
    if (!_canSubmit || reason == null) {
      return;
    }
    setState(() {
      _sending = true;
      _failure = null;
    });
    final navigator = Navigator.of(context);
    try {
      final note = _note.text.trim();
      final outcome = _guest
          ? await widget.sendAsGuest!(reason, note.isEmpty ? null : note, (
              name: _name.text.trim(),
              email: _email.text.trim(),
            ))
          : await widget.send(reason, note.isEmpty ? null : note);
      navigator.pop(outcome);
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
    return SafeArea(
      child: Padding(
        padding: EdgeInsets.only(bottom: MediaQuery.viewInsetsOf(context).bottom),
        child: SingleChildScrollView(
          padding: const EdgeInsets.fromLTRB(AppSpace.gutter, 0, AppSpace.gutter, AppSpace.s4),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            mainAxisSize: MainAxisSize.min,
            children: [
              Semantics(header: true, child: Text(widget.title, style: theme.textTheme.titleLarge)),
              if (widget.onSignIn != null)
                Align(
                  alignment: Alignment.centerLeft,
                  child: TextButton(
                    key: const Key('report-sign-in'),
                    onPressed: _sending ? null : widget.onSignIn,
                    child: const Text('Vous avez un compte ? Se connecter'),
                  ),
                ),
              const SizedBox(height: AppSpace.s2),
              Semantics(
                container: true,
                label: 'Motif du signalement',
                explicitChildNodes: true,
                child: RadioGroup<R>(
                  groupValue: _reason,
                  onChanged: (value) => _sending ? null : setState(() => _reason = value),
                  child: Column(
                    children: [
                      for (final (reason, label) in widget.reasons)
                        RadioListTile<R>(
                          value: reason,
                          title: Text(label),
                          contentPadding: EdgeInsets.zero,
                          enabled: !_sending,
                        ),
                    ],
                  ),
                ),
              ),
              TextField(
                controller: _note,
                enabled: !_sending,
                minLines: 2,
                maxLines: 5,
                maxLength: widget.noteMaxLength,
                decoration: InputDecoration(
                  labelText: 'Précisions',
                  hintText: reportNotePlaceholder(_reason?.name),
                  border: const OutlineInputBorder(),
                ),
              ),
              if (_guest) ...[
                TextField(
                  key: const Key('reporter-name'),
                  controller: _name,
                  enabled: !_sending,
                  maxLength: 100,
                  autofillHints: const [AutofillHints.name],
                  decoration: const InputDecoration(labelText: 'Votre nom', border: OutlineInputBorder()),
                ),
                TextField(
                  key: const Key('reporter-email'),
                  controller: _email,
                  enabled: !_sending,
                  maxLength: 255,
                  keyboardType: TextInputType.emailAddress,
                  autofillHints: const [AutofillHints.email],
                  decoration: const InputDecoration(labelText: 'Votre adresse e-mail', border: OutlineInputBorder()),
                ),
              ],
              if (widget.goodFaith)
                CheckboxListTile(
                  key: const Key('good-faith'),
                  value: _declared,
                  onChanged: _sending ? null : (value) => setState(() => _declared = value ?? false),
                  controlAffinity: ListTileControlAffinity.leading,
                  contentPadding: EdgeInsets.zero,
                  title: Text(
                    'Je déclare de bonne foi que les informations de ce signalement sont exactes et complètes.',
                    style: theme.textTheme.bodyMedium,
                  ),
                ),
              Text(
                _guest
                    ? '${widget.hint} Nous vous écrirons à cette adresse pour confirmer votre signalement, puis pour vous dire ce qui a été décidé.'
                    : widget.hint,
                style: theme.textTheme.bodySmall,
              ),
              if (_failure != null) ...[const SizedBox(height: AppSpace.s2), FormError(_failure)],
              const SizedBox(height: AppSpace.s3),
              FilledButton(
                style: FilledButton.styleFrom(backgroundColor: AppColors.danger),
                onPressed: _canSubmit ? _submit : null,
                child: Text(_sending ? 'Envoi…' : 'Signaler'),
              ),
              TextButton(onPressed: _sending ? null : () => Navigator.of(context).pop(), child: const Text('Annuler')),
              ColdStartHint(pending: _sending),
            ],
          ),
        ),
      ),
    );
  }
}
