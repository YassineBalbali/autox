import 'package:flutter_riverpod/flutter_riverpod.dart';

/// What has to happen on the phone while the session is still valid, just before it ends: push
/// removes the phone from the account. A plain list the session runs, so the session does not
/// depend on the features that watch it (which would be a cycle).
class SignOutHooks {
  final _signingOut = <Future<void> Function()>[];
  final _accountDeleted = <Future<void> Function()>[];

  void Function() onSigningOut(Future<void> Function() hook) {
    _signingOut.add(hook);
    return () => _signingOut.remove(hook);
  }

  void Function() onAccountDeleted(Future<void> Function() hook) {
    _accountDeleted.add(hook);
    return () => _accountDeleted.remove(hook);
  }

  /// Each hook in turn; a failing one does not stop the sign-out.
  Future<void> signingOut() => _run(_signingOut);

  Future<void> accountDeleted() => _run(_accountDeleted);

  static Future<void> _run(List<Future<void> Function()> hooks) async {
    for (final hook in List.of(hooks)) {
      try {
        await hook();
      } on Object {
        // The sign-out goes on: the phone is signed out whatever a feature could not tidy.
      }
    }
  }
}

final signOutHooksProvider = Provider<SignOutHooks>((ref) => SignOutHooks());
