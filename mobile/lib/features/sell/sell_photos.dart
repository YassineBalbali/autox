import 'package:autox_api/autox_api.dart' show ImageResponse, ImageUploadRequest, ListingPhotosApi, ListingsSellerApi;
import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:image_picker/image_picker.dart';

import '../../core/api/api_providers.dart';

final listingsSellerApiProvider = Provider<ListingsSellerApi>(
  (ref) => ref.watch(autoxApiProvider).getListingsSellerApi(),
);

final listingPhotosApiProvider = Provider<ListingPhotosApi>((ref) => ref.watch(autoxApiProvider).getListingPhotosApi());

/// Opens the phone's photo picker; the chosen photos, or none. Replaced in tests.
final pickPhotosProvider = Provider<Future<List<XFile>> Function()>(
  (ref) =>
      () => ImagePicker().pickMultiImage(imageQuality: 90, maxWidth: 2400),
);

/// The content type the upload is signed for: the picker's, else from the file's name; null for a
/// kind the server does not take.
String? photoTypeOf(XFile file) {
  const accepted = {'image/jpeg', 'image/png', 'image/webp'};
  if (accepted.contains(file.mimeType)) {
    return file.mimeType;
  }
  return photoContentType(file.name.isNotEmpty ? file.name : file.path);
}

String? photoContentType(String name) {
  final extension = name.split('.').last.toLowerCase();
  return switch (extension) {
    'jpg' || 'jpeg' => 'image/jpeg',
    'png' => 'image/png',
    'webp' => 'image/webp',
    _ => null,
  };
}

/// Sends photos to a listing as the web does: a ticket from the API, the bytes straight to storage
/// with exactly the headers it was signed over and **no bearer token** (the storage host is not the
/// API), then the API confirms. One after the other, so confirming never runs ahead of the bytes.
class SellPhotos {
  SellPhotos(this._ref);

  final Ref _ref;

  Future<ImageResponse> upload(String listingId, XFile file) async {
    final contentType = photoTypeOf(file) ?? 'image/jpeg';
    final bytes = await file.readAsBytes();
    final photos = _ref.read(listingPhotosApiProvider);
    final ticket = (await photos.requestUpload(
      listingId: listingId,
      imageUploadRequest: ImageUploadRequest(filename: _nameOf(file), contentType: contentType, byteSize: bytes.length),
    )).data;
    final imageId = ticket?.imageId;
    final url = ticket?.uploadUrl;
    if (imageId == null || url == null) {
      throw StateError('The upload ticket carried no image id or URL.');
    }
    // The client without the session's interceptor: no token leaves for the storage host.
    await _ref
        .read(authDioProvider)
        .request<void>(
          url,
          data: Stream.fromIterable([bytes]),
          options: Options(
            method: ticket?.method ?? 'PUT',
            headers: {...?ticket?.requiredHeaders, Headers.contentLengthHeader: bytes.length},
          ),
        );
    final confirmed = (await photos.confirmUpload(listingId: listingId, imageId: imageId)).data;
    if (confirmed == null) {
      throw StateError('The confirmation carried no image.');
    }
    return confirmed;
  }

  Future<List<ImageResponse>> list(String listingId) async =>
      (await _ref.read(listingPhotosApiProvider).list(listingId: listingId)).data ?? const [];

  Future<void> remove(String listingId, String imageId) =>
      _ref.read(listingPhotosApiProvider).delete1(listingId: listingId, imageId: imageId);
}

String _nameOf(XFile file) => file.name.isNotEmpty ? file.name : file.path.split(RegExp(r'[\\/]')).last;

final sellPhotosProvider = Provider<SellPhotos>(SellPhotos.new);
