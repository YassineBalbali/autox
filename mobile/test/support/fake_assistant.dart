import 'dart:async';
import 'dart:convert';

import 'package:autox/features/assistant/assistant_controller.dart' show assistantCapabilitiesPath, assistantTurnPath;
import 'package:dio/dio.dart';

import 'fake_http.dart';

/// Assistant AutoX's two endpoints, mocked: nothing in a test calls Groq, or any server. The blocks
/// are the web's (`frontend/src/app/features/assistant/assistant.fixture.ts`), as the API returns
/// them.

// The app's own paths: whatever the app calls is what this mock answers, and
// assistant_contract_test.dart holds those paths to openapi.json.
const capabilitiesPath = assistantCapabilitiesPath;
const turnPath = assistantTurnPath;

Map<String, Object?> capabilities({bool available = true, String? reason}) => {
  'available': available,
  'reason': ?reason,
  'maxMessageLength': 500,
  'maxTurns': 12,
};

/// Two listings as the server sends them in a block: catalogue fields, no seller detail.
const cards = <Map<String, Object?>>[
  {
    'id': '01a1',
    'title': 'Peugeot 208 PureTech 100 Allure',
    'make': 'Peugeot',
    'model': '208',
    'year': 2020,
    'mileageKm': 40000,
    'fuelType': 'PETROL',
    'gearbox': 'MANUAL',
    'priceAmount': 1299000,
    'currencyCode': 'EUR',
    'offer': 'SALE',
    'verdict': 'GOOD_DEAL',
    'critAir': 'ONE',
    'city': 'Lyon',
    'sellerRole': 'PROFESSIONNEL',
  },
  {
    'id': '01a2',
    'title': 'Renault Clio V TCe 90',
    'make': 'Renault',
    'model': 'Clio',
    'year': 2019,
    'mileageKm': 62500,
    'fuelType': 'PETROL',
    'gearbox': 'MANUAL',
    'priceAmount': 1090000,
    'currencyCode': 'EUR',
    'offer': 'SALE',
    'verdict': 'MARKET',
    'critAir': 'ONE',
    'city': 'Paris',
    'sellerRole': 'PARTICULIER',
  },
];

/// One block of each type, and the refusals and questions the tests need.
final blocks = <String, Map<String, Object?>>{
  'LISTINGS': {'type': 'LISTINGS', 'listings': cards},
  'SEARCH_LINK': {
    'type': 'SEARCH_LINK',
    'search': {
      'criteria': {
        'fuelType': ['PETROL'],
      },
      'sort': 'PRICE_ASC',
      'count': 12,
      'capped': false,
    },
  },
  'LISTING_FACTS': {
    'type': 'LISTING_FACTS',
    'listings': [cards[0]],
    'facts': {
      'id': '01a1',
      'make': 'Peugeot',
      'model': '208',
      'year': 2020,
      'month': 7,
      'mileageKm': 40000,
      'fuelType': 'PETROL',
      'gearbox': 'MANUAL',
      'powerHp': 100,
      'priceAmount': 1299000,
      'currencyCode': 'EUR',
      'offer': 'SALE',
      'verdict': 'GOOD_DEAL',
      'critAir': 'ONE',
      'city': 'Lyon',
      'sellerRole': 'PROFESSIONNEL',
    },
  },
  'COMPARISON': {
    'type': 'COMPARISON',
    'listings': cards,
    'differences': {
      'cheapest': '01a2',
      'priceSpread': 209000,
      'leastDriven': '01a1',
      'mileageSpread': 22500,
      'mostRecent': '01a1',
    },
  },
  'FINANCING': {
    'type': 'FINANCING',
    'listingId': '01a1',
    'financing': {
      'listingId': '01a1',
      'priceAmount': 1299000,
      'downPayment': 300000,
      'borrowedAmount': 999000,
      'months': 48,
      'annualRatePercent': 5.9,
      'rateIsExample': true,
      'monthlyAmount': 23413,
      'totalRepaid': 1123824,
      'creditCost': 124824,
      'currencyCode': 'EUR',
      'mentions': ['CREDIT_WARNING', 'INDICATIVE_SIMULATION'],
    },
  },
  'CRIT_AIR': {
    'type': 'CRIT_AIR',
    'critAir': {'critAir': 'TWO'},
  },
  'CRIT_AIR_UNSETTLED': {
    'type': 'CRIT_AIR',
    'critAir': {'unsettled': 'NEEDS_MONTH'},
  },
  'VALUATION': {
    'type': 'VALUATION',
    'valuation': {
      'comparableCount': 23,
      'minimumComparables': 5,
      'estimate': {'lowAmount': 1180000, 'medianAmount': 1260000, 'highAmount': 1350000, 'currencyCode': 'EUR'},
    },
  },
  'VALUATION_TOO_FEW': {
    'type': 'VALUATION',
    'valuation': {'comparableCount': 3, 'minimumComparables': 5},
  },
  'HELP_PASSAGE': {
    'type': 'HELP_PASSAGE',
    'help': [
      {
        'pageId': 'aide',
        'sectionId': 'comment-arreter-les-alertes',
        'pageTitle': 'Centre d’aide',
        'heading': 'Comment arrêter les alertes ?',
        'path': '/aide',
        'texts': ['Dans [Mes recherches](/mes-recherches), suspendez l’alerte ou **supprimez** la recherche.'],
      },
    ],
  },
  'NOT_UNDERSTOOD': {
    'type': 'NOT_UNDERSTOOD',
    'notUnderstood': ['couleur pistache'],
  },
  'CONTACT_REMOVED': {'type': 'CONTACT_REMOVED'},
  'CLARIFY_OFFER_TYPE': {'type': 'CLARIFY', 'question': 'OFFER_TYPE'},
  'CLARIFY_WHAT_CAR': {'type': 'CLARIFY', 'question': 'WHAT_CAR'},
  'NO_ANSWER_OUT_OF_SCOPE': {'type': 'NO_ANSWER', 'reason': 'OUT_OF_SCOPE'},
  'NO_ANSWER_SELLER_CONTACT': {'type': 'NO_ANSWER', 'reason': 'SELLER_CONTACT', 'listingId': '01a1'},
  'NO_ANSWER_NOT_IN_HELP': {'type': 'NO_ANSWER', 'reason': 'NOT_IN_HELP'},
  'NO_ANSWER_CONVERSATION_OVER': {'type': 'NO_ANSWER', 'reason': 'CONVERSATION_OVER'},
};

/// The state a server returns, opaque to the app: sent back as it came, field for field, the
/// focus and a field newer than this build included.
Map<String, Object?> serverState(int turns) => {
  'earlier': ['Une 208'],
  'shown': ['01a1', '01a2'],
  'turns': turns,
  'search': {
    'fuelType': ['PETROL'],
  },
  'car': {'make': 'Peugeot', 'fuel': 'PETROL'},
  'focus': '01a1',
  'addedLater': {'kept': true},
};

/// The assistant's server: the capabilities, and each turn answered from [answers] in order (the
/// last one repeated), every body sent recorded in [sent].
class FakeAssistant {
  FakeAssistant({Map<String, Object?>? capabilities}) : capabilitiesBody = capabilities ?? _available;

  static final _available = capabilities();

  Map<String, Object?>? capabilitiesBody;

  /// Each answer: a list of blocks, or a [FakeResponse] for a failure.
  final List<Object> answers = [];

  /// The bodies of the turns, decoded.
  final List<Map<String, Object?>> sent = [];

  /// Holds the next turn's answer until completed.
  Completer<void>? gate;

  int _turns = 0;

  void answer(List<Map<String, Object?>> blocks) => answers.add(blocks);

  void fail(FakeResponse response) => answers.add(response);

  /// A busy minute: 429 with the wait in the body, as the API sends it.
  static FakeResponse busy(int seconds) =>
      FakeResponse.json(429, {'status': 429, 'code': 'ASSISTANT_BUSY', 'retryAfterSeconds': seconds});

  static FakeResponse failure(int status, String code) => FakeResponse.json(status, {'status': status, 'code': code});

  Map<String, FutureOr<FakeResponse> Function(RequestOptions request)> get handlers => {
    capabilitiesPath: (_) => capabilitiesBody == null
        ? const FakeResponse.json(404, {'status': 404})
        : FakeResponse.json(200, capabilitiesBody),
    turnPath: (request) async {
      final data = request.data;
      sent.add((data is String ? jsonDecode(data) : data) as Map<String, Object?>);
      if (gate != null) {
        await gate!.future;
        gate = null;
      }
      final next = answers.isEmpty
          ? const <Map<String, Object?>>[]
          : (answers.length > 1 ? answers.removeAt(0) : answers.first);
      if (next is FakeResponse) {
        return next;
      }
      _turns++;
      return FakeResponse.json(200, {'blocks': next, 'state': serverState(_turns)});
    },
  };
}
