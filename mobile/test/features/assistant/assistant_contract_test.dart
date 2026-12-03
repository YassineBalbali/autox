import 'dart:convert';
import 'dart:io';

import 'package:autox/features/assistant/assistant_controller.dart';
import 'package:flutter_test/flutter_test.dart';

/// The assistant's calls are hand-written (the state must go back as the server sent it), so their
/// paths are held here to the API's contract: `frontend/openapi.json`, which the server's own
/// snapshot test keeps current and the generated client is built from. The screens' tests use a
/// mock that answers whatever path the app calls, so without this check a wrong path passes them
/// all and fails only against a real server (it did: `/turn` for `/turns`, a 401 to anonymous use).
void main() {
  final spec = jsonDecode(File('../frontend/openapi.json').readAsStringSync()) as Map<String, dynamic>;
  final paths = spec['paths'] as Map<String, dynamic>;
  final schemas = (spec['components'] as Map<String, dynamic>)['schemas'] as Map<String, dynamic>;

  Map<String, dynamic> operation(String path, String method) {
    expect(paths, contains(path), reason: '$path is not in openapi.json');
    final item = paths[path] as Map<String, dynamic>;
    expect(item, contains(method), reason: '$method $path is not in openapi.json');
    return item[method] as Map<String, dynamic>;
  }

  /// Anonymous use is allowed (D3): no security requirement, or an empty one among them.
  bool anonymous(Map<String, dynamic> operation) {
    final security = operation['security'] as List<dynamic>?;
    return security == null || security.any((requirement) => (requirement as Map).isEmpty);
  }

  test('the capabilities: GET, open to anyone', () {
    expect(anonymous(operation(assistantCapabilitiesPath, 'get')), isTrue);
  });

  test('a turn: POST, open to anyone, with the body the app sends', () {
    final turn = operation(assistantTurnPath, 'post');
    expect(anonymous(turn), isTrue);

    final body = (((turn['requestBody'] as Map)['content'] as Map)['application/json'] as Map)['schema'] as Map;
    final name = (body[r'$ref'] as String).split('/').last;
    final properties = (schemas[name] as Map<String, dynamic>)['properties'] as Map<String, dynamic>;
    // The keys AssistantController puts in the body.
    expect(properties.keys, containsAll(<String>['message', 'state', 'context']));
    final context = properties['context'] as Map<String, dynamic>;
    final contextName = (context[r'$ref'] as String? ?? '').split('/').last;
    expect(((schemas[contextName] as Map<String, dynamic>)['properties'] as Map).keys, contains('listingId'));
  });

  test('the generated client calls the same paths', () {
    final generated = File('packages/autox_api/lib/src/api/assistant_api.dart').readAsStringSync();
    expect(generated, contains("r'$assistantCapabilitiesPath'"));
    expect(generated, contains("r'$assistantTurnPath'"));
  });
}
