/// Words only the app says: the site has nothing to share them with. Everything the site also
/// shows — enum values, error codes, field names, the forms' messages — comes from
/// `frontend/labels.fr.json`, through `labels.g.dart`.
abstract final class AppLabels {
  /// After five seconds of waiting: the free server sleeps when idle and takes up to a minute to
  /// wake. A browser user sees the same wait, but the site has no place that words it.
  static const coldStart = 'Le serveur démarre, cela peut prendre jusqu’à une minute…';

  /// The assistant's two entries (docs/assistant-plan.md, 8.3): the web's is a floating button, with
  /// no words of its own to share.
  static const assistantHomeCard = 'Décrivez ce que vous cherchez à l’assistant';
  static const assistantListingRow = 'Une question sur cette annonce ?';

  static const messagesSignedOut = 'Connectez-vous pour voir vos messages';

  static const sessionUnavailable =
      'Impossible de vérifier votre session pour le moment. Vos informations sont gardées sur ce téléphone.';

  static const myDataHint =
      'Un fichier JSON avec tout ce qu’AutoX garde sur votre compte, à enregistrer ou à envoyer. '
      'Trois par heure au plus.';
}
