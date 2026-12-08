import 'dart:io';
import 'dart:math' as math;

import 'package:autox/core/theme/tokens.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_test/flutter_test.dart';

/// The brand blue, the status colours and, since the site's v1.2 refresh took the app's ink and
/// greys, the neutrals are the same on both sides. This reads the site's token file and fails when
/// a shared colour drifts, or when the site gains a colour nobody has decided about. Then it
/// checks the contrast of every text colour on every surface it is drawn on.
void main() {
  // `flutter test` runs from mobile/.
  final scss = File('../frontend/src/styles/_tokens.scss').readAsStringSync();

  Color web(String name) {
    final match = RegExp('--$name:\\s*#([0-9a-fA-F]{6});').firstMatch(scss);
    if (match == null) {
      fail('--$name not found in _tokens.scss, or no longer a #rrggbb colour');
    }
    return Color(int.parse('FF${match.group(1)}', radix: 16));
  }

  /// The same on both sides.
  final shared = <String, Color>{
    'c-accent': AppColors.accent,
    'c-accent-ink': AppColors.accentInk,
    'c-accent-strong': AppColors.accentStrong,
    'c-accent-soft': AppColors.accentSoft,
    'c-page': AppColors.page,
    'c-surface': AppColors.surface,
    'c-surface-sunk': AppColors.surfaceSunk,
    'c-ink': AppColors.ink,
    'c-ink-soft': AppColors.inkSoft,
    'c-ink-faint': AppColors.inkFaint,
    'c-line': AppColors.line,
    'c-danger': AppColors.danger,
    'c-danger-soft': AppColors.dangerSoft,
    'c-success': AppColors.success,
    'c-success-soft': AppColors.successSoft,
    'c-warn': AppColors.warn,
    'c-warn-soft': AppColors.warnSoft,
    'c-focus': AppColors.focus,
  };

  /// The site's colours the app sets for itself: it has no navy (the site's is now the same
  /// near-black as the ink), and its borders and field outlines are its own greys.
  const appsOwn = {'c-navy', 'c-line-strong', 'c-field-line'};

  /// The site's colours the app has no use for yet: the near-black call-to-action sections of the
  /// site's v1.2 refresh. They move to [shared] when the app is aligned with the refresh and draws
  /// such a section.
  const webOnly = {'c-dark', 'c-dark-raised', 'c-on-dark', 'c-on-dark-soft'};

  for (final MapEntry(key: name, value: color) in shared.entries) {
    test('--$name matches the site', () {
      expect(color, web(name));
    });
  }

  test('every colour token of the site is shared, the app’s own, or web-only', () {
    final webColours = RegExp(r'--(c-[a-z-]+):\s*#').allMatches(scss).map((m) => m.group(1)).toSet();

    expect(webColours, {...shared.keys, ...appsOwn, ...webOnly});
  });

  group('contrast, WCAG AA', () {
    double luminance(Color color) {
      double channel(double value) =>
          value <= 0.03928 ? value / 12.92 : math.pow((value + 0.055) / 1.055, 2.4).toDouble();
      return 0.2126 * channel(color.r) + 0.7152 * channel(color.g) + 0.0722 * channel(color.b);
    }

    double ratio(Color a, Color b) {
      final (light, dark) = (math.max(luminance(a), luminance(b)), math.min(luminance(a), luminance(b)));
      return (light + 0.05) / (dark + 0.05);
    }

    // Text colour, the surfaces it sits on.
    final pairs = <(String, Color, List<(String, Color)>)>[
      (
        'ink',
        AppColors.ink,
        [('surface', AppColors.surface), ('page', AppColors.page), ('sunk', AppColors.surfaceSunk)],
      ),
      (
        'inkSoft',
        AppColors.inkSoft,
        [('surface', AppColors.surface), ('page', AppColors.page), ('sunk', AppColors.surfaceSunk)],
      ),
      (
        'inkFaint',
        AppColors.inkFaint,
        [('surface', AppColors.surface), ('page', AppColors.page), ('sunk', AppColors.surfaceSunk)],
      ),
      ('accent', AppColors.accent, [('surface', AppColors.surface), ('page', AppColors.page)]),
      ('accentStrong', AppColors.accentStrong, [('surface', AppColors.surface), ('tint', AppColors.accentSoft)]),
      ('accentInk', AppColors.accentInk, [('accent', AppColors.accent)]),
      ('success', AppColors.success, [('surface', AppColors.surface)]),
      ('warn', AppColors.warn, [('surface', AppColors.surface)]),
      ('danger', AppColors.danger, [('surface', AppColors.surface), ('dangerSoft', AppColors.dangerSoft)]),
      ('surface on scrim', AppColors.surface, [('scrim on ink', AppColors.ink)]),
      // The back, share and heart buttons over a photo: their disc on the darkest photo there is.
      for (final (name, icon) in [('ink', AppColors.ink), ('accent (a saved heart)', AppColors.accent)])
        (
          '$name over a photo',
          icon,
          [('the disc on a black photo', Color.alphaBlend(AppColors.overPhoto, const Color(0xFF000000)))],
        ),
    ];

    for (final (name, text, grounds) in pairs) {
      for (final (groundName, ground) in grounds) {
        test('$name on $groundName is at least 4.5:1', () {
          expect(ratio(text, ground), greaterThanOrEqualTo(4.5));
        });
      }
    }
  });
}
