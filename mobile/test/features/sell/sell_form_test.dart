import 'package:autox/features/sell/sell_form.dart';
import 'package:autox_api/autox_api.dart' show ImageResponse, VariantView;
import 'package:flutter_test/flutter_test.dart';

SellForm _complete() => SellForm()
  ..makeText = 'Lada'
  ..modelText = 'Niva'
  ..year = 2019
  ..mileage = 80000
  ..fuel = 'PETROL'
  ..gearbox = 'MANUAL'
  ..power = 83
  ..priceEuros = 9500
  ..postalCode = '13001'
  ..city = 'Marseille';

void main() {
  test('each step says what it lacks, in French', () {
    final form = SellForm();
    expect(form.problems(SellStep.vehicle, thisYear: 2026), contains('Choisissez ou saisissez la marque.'));
    expect(_complete().problems(SellStep.vehicle, thisYear: 2026), isEmpty);
    expect((_complete()..year = 2031).problems(SellStep.vehicle, thisYear: 2026), [
      'Indiquez l’année de mise en circulation.',
    ]);
    expect((_complete()..postalCode = '1300').problems(SellStep.price, thisYear: 2026), [
      'Indiquez le code postal, en cinq chiffres.',
    ]);
    expect((_complete()..damaged = true).problems(SellStep.details, thisYear: 2026), hasLength(3));
  });

  test('free-text make and model, a declared damage, and the title suggested from the vehicle', () {
    final request =
        (_complete()
              ..damaged = true
              ..damageTypes = {'MECHANICAL'}
              ..damageRunning = false
              ..damageDescription = 'Boîte à refaire')
            .create();
    expect(request.makeId, isNull);
    expect(request.makeText, 'Lada');
    expect(request.title, 'Lada Niva');
    expect(request.priceAmount, 950000);
    expect(request.damage?.damaged, isTrue);
    expect(request.damage?.running, isFalse);
  });

  test('read back from the phone: only the fields it has, of the type they have', () {
    final form = SellForm.fromJson({
      'makeText': 'Lada',
      'year': '2019',
      'fuel': 'STEAM',
      'gearbox': 'MANUAL',
      'damageTypes': ['MECHANICAL', 'NONSENSE'],
      'negotiable': false,
    });
    expect(form.makeText, 'Lada');
    expect(form.year, isNull);
    expect(form.fuel, isNull);
    expect(form.gearbox, 'MANUAL');
    expect(form.damageTypes, {'MECHANICAL'});
    expect(form.negotiable, isFalse);
    expect(SellForm.fromJson(form.toJson()).toJson(), form.toJson());
  });

  test('the preview card shows the first photo, as the results will', () {
    final cover = ImageResponse(
      id: 'img-1',
      variants: {'card': VariantView(url: 'https://storage.test/card.webp', width: 640, height: 480)},
    );
    final card = SellForm().preview(photoCount: 2, cover: cover);
    expect(card.coverImage?['card']?.url, 'https://storage.test/card.webp');
    expect(card.photoCount, 2);
    expect(SellForm().preview().coverImage, isNull);
  });
}
