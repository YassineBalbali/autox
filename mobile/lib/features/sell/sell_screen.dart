import 'package:autox_api/autox_api.dart'
    show BodyType, DamageType, FuelType, Gearbox, ImageResponse, ListingStatus, Make, Model, UserRole;
import 'package:cached_network_image/cached_network_image.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/api/api_failure.dart';
import '../../core/auth/session.dart';
import '../../core/format/numbers.dart';
import '../../core/labels/labels.g.dart';
import '../../core/reference/reference_providers.dart';
import '../../core/theme/tokens.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/surfaces.dart';
import '../account/widgets/form_parts.dart';
import '../listing/listing_locations.dart';
import '../listing/widgets/listing_card.dart';
import 'sell_form.dart';
import 'sell_photos.dart';

/// Where « Vendre » opens: the site's path.
const sellLocation = '/vendre';

/// The « autre » choice in the make and model lists: the name is then typed.
const _other = '__other__';

/// At most this many photos on a listing, the web's default; the server has the last word.
const _maxPhotos = 20;

/// « Vendre » — the web's six steps on a phone: Véhicule, Détails, Prix, Photos, Description,
/// Récapitulatif, with the listing as the results will show it under each step. What is typed is
/// kept on the phone at once ([SellDraftStore]); the server's draft is created at the end of
/// « Prix », as on the web, because photos go to a listing and a listing needs a price and a place.
class SellScreen extends ConsumerStatefulWidget {
  const SellScreen({super.key, this.thisYear});

  /// « Now », for the year's upper bound; the clock's year by default.
  final int? thisYear;

  @override
  ConsumerState<SellScreen> createState() => _SellScreenState();
}

class _SellScreenState extends ConsumerState<SellScreen> {
  late SellForm _form;
  SellStep _step = SellStep.vehicle;
  String? _listingId;
  List<ImageResponse> _photos = const [];
  String? _owner;

  /// The step's problems, shown once « Continuer » was pressed with some.
  List<String> _problems = const [];
  String? _failure;
  bool _busy = false;

  /// Published: the status the server gave it.
  ListingStatus? _published;
  String? _publishedId;

  int get _thisYear => widget.thisYear ?? DateTime.now().year;

  /// Read once the session is known: the draft belongs to the account that typed it.
  bool _loaded = false;

  void _load(String? owner) {
    _loaded = true;
    _owner = owner;
    final draft = ref.read(sellDraftStoreProvider).read(_owner);
    _form = draft?.form ?? SellForm();
    _step = draft?.step ?? SellStep.vehicle;
    _listingId = draft?.listingId;
    if (_listingId == null && _step.index > SellStep.price.index) {
      _step = SellStep.price;
    }
    if (_listingId != null) {
      ref
          .read(sellPhotosProvider)
          .list(_listingId!)
          .then((photos) {
            if (mounted) {
              setState(() => _photos = photos);
            }
          })
          .catchError((Object _) {});
    }
  }

  void _save() =>
      ref.read(sellDraftStoreProvider).write(SellDraft(owner: _owner, form: _form, step: _step, listingId: _listingId));

  void _changed(void Function() change) {
    setState(() {
      change();
      _problems = const [];
    });
    _save();
  }

  Future<void> _next() async {
    final problems = _form.problems(_step, thisYear: _thisYear);
    if (problems.isNotEmpty) {
      setState(() => _problems = problems);
      return;
    }
    setState(() {
      _busy = true;
      _failure = null;
    });
    try {
      final api = ref.read(listingsSellerApiProvider);
      if (_step == SellStep.price && _listingId == null) {
        final created = (await api.create(createListingRequest: _form.create())).data;
        _listingId = created?.id;
        if (_form.title.trim().isEmpty) {
          _form.title = created?.title ?? _form.suggestedTitle;
        }
      } else if (_listingId != null && _step.index >= SellStep.price.index) {
        await api.update(id: _listingId!, updateListingRequest: _form.update());
      }
      if (_step == SellStep.summary) {
        final published = (await api.publish(id: _listingId!)).data;
        ref.read(sellDraftStoreProvider).clear();
        setState(() {
          _published = published?.status ?? ListingStatus.PENDING_REVIEW;
          _publishedId = _listingId;
        });
        return;
      }
      setState(() => _step = SellStep.values[_step.index + 1]);
      _save();
    } on Object catch (error) {
      setState(() => _failure = ApiFailure.from(error).message);
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  void _back() {
    if (_step == SellStep.vehicle) {
      context.pop();
      return;
    }
    setState(() {
      _step = SellStep.values[_step.index - 1];
      _problems = const [];
      _failure = null;
    });
    _save();
  }

  Future<void> _addPhotos() async {
    final picked = await ref.read(pickPhotosProvider)();
    if (picked.isEmpty || _listingId == null) {
      return;
    }
    setState(() {
      _busy = true;
      _failure = null;
    });
    final refused = <String>[];
    for (final file in picked.take(_maxPhotos - _photos.length)) {
      if (photoTypeOf(file) == null) {
        refused.add('« ${file.name} » n’a pas été ajoutée : les photos sont en JPEG, PNG ou WebP.');
        continue;
      }
      try {
        final photo = await ref.read(sellPhotosProvider).upload(_listingId!, file);
        if (mounted) {
          setState(() => _photos = [..._photos, photo]);
        }
      } on Object catch (error) {
        refused.add('« ${file.name} » n’a pas été ajoutée : ${ApiFailure.from(error).message}');
      }
    }
    if (mounted) {
      setState(() {
        _busy = false;
        _failure = refused.isEmpty ? null : refused.join('\n');
      });
    }
  }

  Future<void> _removePhoto(ImageResponse photo) async {
    try {
      await ref.read(sellPhotosProvider).remove(_listingId!, photo.id!);
      setState(() => _photos = _photos.where((kept) => kept.id != photo.id).toList());
    } on Object catch (error) {
      setState(() => _failure = ApiFailure.from(error).message);
    }
  }

  @override
  Widget build(BuildContext context) {
    if (_published != null) {
      return _Done(status: _published!, listingId: _publishedId);
    }
    final session = ref.watch(sessionProvider);
    if (session is! SignedIn) {
      // Restoring the session at launch; signed out, the router has already gone to sign in.
      return Scaffold(
        appBar: AppBar(title: const Text('Vendre'), centerTitle: false),
        body: const LoadingView(label: 'Vérification de la session'),
      );
    }
    if (!_loaded) {
      _load(session.user.id);
    }
    final theme = Theme.of(context);
    final last = _step == SellStep.summary;
    return Scaffold(
      appBar: AppBar(
        title: const Text('Vendre'),
        centerTitle: false,
        bottom: PreferredSize(
          preferredSize: const Size.fromHeight(4),
          // « Étape n sur 6 » is written under it: TalkBack reads that, not a percentage.
          child: ExcludeSemantics(child: LinearProgressIndicator(value: (_step.index + 1) / SellStep.values.length)),
        ),
      ),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(AppSpace.gutter, AppSpace.s4, AppSpace.gutter, AppSpace.s5),
        children: [
          Text(
            'Étape ${_step.index + 1} sur ${SellStep.values.length}',
            key: const ValueKey('sell-step'),
            style: theme.textTheme.labelMedium?.copyWith(color: AppColors.inkSoft),
          ),
          Semantics(header: true, child: Text(_step.title, style: theme.textTheme.headlineSmall)),
          const SizedBox(height: AppSpace.s3),
          AppCard(
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Icon(LucideIcons.lightbulb, size: AppSizes.icon, color: AppColors.accentStrong),
                const SizedBox(width: AppSpace.s3),
                Expanded(child: Text(_step.tip, style: theme.textTheme.bodySmall)),
              ],
            ),
          ),
          const SizedBox(height: AppSpace.s4),
          KeyedSubtree(key: ValueKey(_step), child: _fields()),
          if (_problems.isNotEmpty) ...[const SizedBox(height: AppSpace.s3), FormError(_problems.join('\n'))],
          if (_failure != null) ...[const SizedBox(height: AppSpace.s3), FormError(_failure)],
          const SizedBox(height: AppSpace.s5),
          Text('Aperçu dans les résultats', style: theme.textTheme.titleMedium),
          const SizedBox(height: AppSpace.s2),
          ExcludeFocus(
            child: ListingCard(
              key: const ValueKey('sell-preview'),
              listing: _form.preview(photoCount: _photos.length, cover: _photos.firstOrNull),
            ),
          ),
        ],
      ),
      bottomNavigationBar: SafeArea(
        child: Padding(
          padding: const EdgeInsets.fromLTRB(AppSpace.gutter, AppSpace.s2, AppSpace.gutter, AppSpace.s3),
          child: Row(
            children: [
              OutlinedButton(
                onPressed: _busy ? null : _back,
                child: Text(_step == SellStep.vehicle ? 'Annuler' : 'Retour'),
              ),
              const SizedBox(width: AppSpace.s3),
              Expanded(
                child: FilledButton(
                  key: const ValueKey('sell-next'),
                  onPressed: _busy || (last && _photos.isEmpty) ? null : _next,
                  child: Text(
                    _busy
                        ? 'Un instant…'
                        : last
                        ? 'Publier l’annonce'
                        : 'Continuer',
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _fields() => switch (_step) {
    SellStep.vehicle => _vehicle(),
    SellStep.details => _details(),
    SellStep.price => _price(),
    SellStep.photos => _photosStep(),
    SellStep.description => _description(),
    SellStep.summary => _summary(),
  };

  Widget _gap() => const SizedBox(height: AppSpace.s3);

  Widget _text(
    String label,
    String initial,
    void Function(String) onChanged, {
    TextInputType? keyboard,
    int maxLines = 1,
    String? key,
    int? maxLength,
  }) => TextFormField(
    key: key == null ? null : ValueKey(key),
    initialValue: initial,
    keyboardType: keyboard,
    maxLines: maxLines,
    maxLength: maxLength,
    decoration: InputDecoration(labelText: label),
    onChanged: (value) => _changed(() => onChanged(value)),
  );

  Widget _number(String label, int? initial, void Function(int?) onChanged, {String? key, String? suffix}) =>
      TextFormField(
        key: key == null ? null : ValueKey(key),
        initialValue: initial?.toString() ?? '',
        keyboardType: TextInputType.number,
        decoration: InputDecoration(labelText: label, suffixText: suffix),
        onChanged: (value) => _changed(() => onChanged(int.tryParse(value.replaceAll(RegExp(r'\s'), '')))),
      );

  Widget _choice(
    String label,
    String? value,
    Map<String, String> options,
    void Function(String?) onChanged, {
    String? key,
  }) => DropdownButtonFormField<String>(
    key: key == null ? null : ValueKey(key),
    initialValue: options.containsKey(value) ? value : null,
    isExpanded: true,
    decoration: InputDecoration(labelText: label),
    items: [for (final entry in options.entries) DropdownMenuItem(value: entry.key, child: Text(entry.value))],
    onChanged: (value) => _changed(() => onChanged(value)),
  );

  Widget _vehicle() {
    final makes = ref.watch(makesProvider).value ?? const <Make>[];
    final makeChoice = _form.makeId ?? (_form.makeText.isNotEmpty ? _other : null);
    final models = _form.makeId == null
        ? const <Model>[]
        : ref.watch(modelsProvider(_form.makeId!)).value ?? const <Model>[];
    final modelChoice = _form.modelId ?? (_form.modelText.isNotEmpty ? _other : null);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _choice(
          'Marque',
          makeChoice,
          {
            for (final make in makes)
              if (make.id != null) make.id!: make.name ?? make.id!,
            _other: 'Autre marque (à saisir)',
          },
          (value) {
            _form
              ..makeId = value == _other ? null : value
              ..makeName = makes.where((make) => make.id == value).firstOrNull?.name ?? ''
              ..makeText = value == _other ? _form.makeText : ''
              ..modelId = null
              ..modelName = ''
              ..modelText = '';
            if (value == _other) {
              _form.makeText = ' ';
            }
          },
          key: 'sell-make',
        ),
        if (makeChoice == _other) ...[
          _gap(),
          _text('Marque', _form.makeText.trim(), (value) => _form.makeText = value.isEmpty ? ' ' : value),
        ],
        _gap(),
        if (_form.makeId != null)
          _choice(
            'Modèle',
            modelChoice,
            {
              for (final model in models)
                if (model.id != null) model.id!: model.name ?? model.id!,
              _other: 'Autre modèle (à saisir)',
            },
            (value) {
              _form
                ..modelId = value == _other ? null : value
                ..modelName = models.where((model) => model.id == value).firstOrNull?.name ?? ''
                ..modelText = value == _other ? ' ' : '';
            },
            key: 'sell-model',
          ),
        if (_form.makeId == null || modelChoice == _other) ...[
          if (_form.makeId != null) _gap(),
          _text(
            'Modèle',
            _form.modelText.trim(),
            (value) => _form.modelText = value.isEmpty && _form.makeId != null ? ' ' : value,
            key: 'sell-model-text',
          ),
        ],
        _gap(),
        _text('Version (facultatif)', _form.version, (value) => _form.version = value, key: 'sell-version'),
        _gap(),
        _number('Année de mise en circulation', _form.year, (value) => _form.year = value, key: 'sell-year'),
        _gap(),
        _number('Kilométrage', _form.mileage, (value) => _form.mileage = value, key: 'sell-mileage', suffix: 'km'),
        _gap(),
        _choice(
          'Énergie',
          _form.fuel,
          {for (final fuel in FuelType.values) fuel.name: fuelTypeLabel(fuel)},
          (value) => _form.fuel = value,
          key: 'sell-fuel',
        ),
        _gap(),
        _choice(
          'Boîte de vitesses',
          _form.gearbox,
          {for (final gearbox in Gearbox.values) gearbox.name: gearboxLabel(gearbox)},
          (value) => _form.gearbox = value,
          key: 'sell-gearbox',
        ),
        _gap(),
        _number('Puissance', _form.power, (value) => _form.power = value, key: 'sell-power', suffix: 'ch'),
      ],
    );
  }

  Widget _details() {
    final session = ref.watch(sessionProvider);
    final professional = session is SignedIn && session.user.role == UserRole.PROFESSIONNEL;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _choice(
          'Carrosserie (facultatif)',
          _form.body,
          {for (final body in BodyType.values) body.name: bodyTypeLabel(body)},
          (value) => _form.body = value,
          key: 'sell-body',
        ),
        if (professional) ...[
          _gap(),
          _choice('État', _form.condition, vehicleConditionLabels, (value) => _form.condition = value ?? 'USED'),
        ],
        _gap(),
        SwitchListTile(
          key: const ValueKey('sell-damaged'),
          contentPadding: EdgeInsets.zero,
          title: const Text('Véhicule endommagé'),
          subtitle: const Text('Accidenté, en panne, ou avec un défaut à déclarer'),
          value: _form.damaged,
          onChanged: (value) => _changed(() => _form.damaged = value),
        ),
        if (_form.damaged) ...[
          Wrap(
            spacing: AppSpace.s2,
            runSpacing: AppSpace.s2,
            children: [
              for (final type in DamageType.values)
                FilterChip(
                  label: Text(damageTypeLabel(type)),
                  selected: _form.damageTypes.contains(type.name),
                  onSelected: (selected) =>
                      _changed(() => selected ? _form.damageTypes.add(type.name) : _form.damageTypes.remove(type.name)),
                ),
            ],
          ),
          _gap(),
          SegmentedButton<bool>(
            segments: const [
              ButtonSegment(value: true, label: Text('Il roule')),
              ButtonSegment(value: false, label: Text('Il ne roule pas')),
            ],
            emptySelectionAllowed: true,
            selected: {?_form.damageRunning},
            onSelectionChanged: (selected) => _changed(() => _form.damageRunning = selected.firstOrNull),
          ),
          _gap(),
          _text(
            'Description du dommage',
            _form.damageDescription,
            (value) => _form.damageDescription = value,
            maxLines: 3,
            maxLength: 2000,
          ),
        ],
      ],
    );
  }

  Widget _price() => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      _number('Prix', _form.priceEuros, (value) => _form.priceEuros = value, key: 'sell-price', suffix: '€'),
      SwitchListTile(
        contentPadding: EdgeInsets.zero,
        title: const Text('Prix à débattre'),
        value: _form.negotiable,
        onChanged: (value) => _changed(() => _form.negotiable = value),
      ),
      _gap(),
      _text(
        'Code postal',
        _form.postalCode,
        (value) => _form.postalCode = value,
        keyboard: TextInputType.number,
        key: 'sell-postal-code',
      ),
      _gap(),
      _text('Ville', _form.city, (value) => _form.city = value, key: 'sell-city'),
      _gap(),
      Text(
        'L’annonce est enregistrée comme brouillon à l’étape suivante, et n’est visible qu’une fois publiée.',
        style: Theme.of(context).textTheme.bodySmall?.copyWith(color: AppColors.inkSoft),
      ),
    ],
  );

  Widget _photosStep() {
    final theme = Theme.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(
          _photos.isEmpty
              ? 'Au moins une photo pour publier, $_maxPhotos au plus.'
              : '${_photos.length} photo${_photos.length > 1 ? 's' : ''} · la première est celle des résultats.',
          key: const ValueKey('sell-photo-count'),
          style: theme.textTheme.bodySmall,
        ),
        _gap(),
        Wrap(
          spacing: AppSpace.s2,
          runSpacing: AppSpace.s2,
          children: [
            for (final photo in _photos)
              Stack(
                children: [
                  ClipRRect(
                    borderRadius: BorderRadius.circular(AppRadius.md),
                    child: SizedBox(width: 96, height: 72, child: _thumbnail(photo)),
                  ),
                  Positioned(
                    top: 0,
                    right: 0,
                    child: IconButton(
                      tooltip: 'Retirer la photo',
                      visualDensity: VisualDensity.compact,
                      style: IconButton.styleFrom(backgroundColor: AppColors.surface),
                      icon: const Icon(LucideIcons.x, size: 16),
                      onPressed: _busy ? null : () => _removePhoto(photo),
                    ),
                  ),
                ],
              ),
          ],
        ),
        _gap(),
        OutlinedButton.icon(
          key: const ValueKey('sell-add-photos'),
          onPressed: _busy || _photos.length >= _maxPhotos ? null : _addPhotos,
          icon: const Icon(LucideIcons.imagePlus, size: AppSizes.icon),
          label: const Text('Ajouter des photos'),
        ),
      ],
    );
  }

  Widget _thumbnail(ImageResponse photo) {
    final variants = photo.variants ?? const {};
    final url = (variants['thumb'] ?? variants['card'] ?? variants.values.firstOrNull)?.url;
    return url == null
        ? const ColoredBox(color: AppColors.surfaceSunk)
        : CachedNetworkImage(imageUrl: url, fit: BoxFit.cover);
  }

  Widget _description() => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      _text('Titre', _form.title, (value) => _form.title = value, key: 'sell-title', maxLength: 120),
      _gap(),
      _text(
        'Description (facultatif)',
        _form.description,
        (value) => _form.description = value,
        maxLines: 8,
        key: 'sell-description',
        maxLength: 5000,
      ),
    ],
  );

  Widget _summary() {
    final theme = Theme.of(context);
    String or(String? value) => value == null || value.isEmpty ? '—' : value;
    final rows = <(String, String)>[
      ('Véhicule', or(_form.suggestedTitle)),
      ('Année', or(_form.year?.toString())),
      ('Kilométrage', or(_form.mileage == null ? null : formatKm(_form.mileage!))),
      ('Énergie', or(_form.fuel == null ? null : fuelTypeLabels[_form.fuel])),
      ('Boîte', or(_form.gearbox == null ? null : gearboxLabels[_form.gearbox])),
      ('Dommage', _form.damaged ? 'Déclaré' : 'Aucun'),
      (
        'Prix',
        or(
          _form.priceEuros == null
              ? null
              : '${formatPrice(_form.priceEuros! * 100)}${_form.negotiable ? ', à débattre' : ''}',
        ),
      ),
      ('Lieu', or('${_form.postalCode.trim()} ${_form.city.trim()}'.trim())),
      ('Photos', '${_photos.length}'),
    ];
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        AppCard(
          child: Column(
            children: [
              for (final (label, value) in rows)
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: AppSpace.s1),
                  child: Row(
                    children: [
                      Expanded(child: Text(label, style: theme.textTheme.bodySmall)),
                      Flexible(
                        child: Text(value, textAlign: TextAlign.end, style: theme.textTheme.bodyMedium),
                      ),
                    ],
                  ),
                ),
            ],
          ),
        ),
        if (_photos.isEmpty) ...[
          _gap(),
          const FormNotice('Ajoutez au moins une photo, à l’étape « Photos », pour publier l’annonce.'),
        ],
      ],
    );
  }
}

/// Published: online at once, or held for a moderator first.
class _Done extends StatelessWidget {
  const _Done({required this.status, required this.listingId});

  final ListingStatus status;
  final String? listingId;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final online = status == ListingStatus.ACTIVE;
    return Scaffold(
      appBar: AppBar(title: const Text('Vendre'), centerTitle: false),
      body: Center(
        child: Padding(
          padding: const EdgeInsets.all(AppSpace.s5),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              IconTile(icon: online ? LucideIcons.check : LucideIcons.clock, size: AppSizes.touch + AppSpace.s4),
              const SizedBox(height: AppSpace.s4),
              Text(
                online ? 'Votre annonce est en ligne' : 'Votre annonce est en cours de vérification',
                key: const ValueKey('sell-done'),
                style: theme.textTheme.titleLarge,
                textAlign: TextAlign.center,
              ),
              const SizedBox(height: AppSpace.s2),
              Text(
                online ? 'Les acheteurs peuvent la voir et vous écrire. Elle reste modifiable sur le site.' : 'Un modérateur la relit avant sa mise en ligne. Vous recevrez un message une fois la décision prise.',
                style: theme.textTheme.bodyMedium?.copyWith(color: AppColors.inkSoft),
                textAlign: TextAlign.center,
              ),
              const SizedBox(height: AppSpace.s5),
              if (online && listingId != null)
                FilledButton(
                  onPressed: () => context.pushReplacement(listingLocation(listingId!)),
                  child: const Text('Voir l’annonce'),
                )
              else
                FilledButton(onPressed: () => context.pop(), child: const Text('Terminer')),
            ],
          ),
        ),
      ),
    );
  }
}
