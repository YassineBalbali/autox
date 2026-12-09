import {
  BodyType,
  DamageType,
  FuelType,
  Gearbox,
  ImageResponse,
  LeasingType,
  Make,
  Model,
  OfferType,
  PublicListingDetail,
  PublicListingSummary,
  UserRole,
  VehicleCondition,
} from '../../core/api';
import { parseWholeNumber } from '../../shared/forms/validation';
import { summaryOfDetail } from '../../shared/listing/summary';
import { Market, OfferValue, RUNNING, VehicleValue, vehicleNames } from './listing-form';

/** Who is selling, as the card shows it. */
export interface PreviewSeller {
  readonly id?: string;
  readonly displayName?: string;
  readonly role?: UserRole;
}

/**
 * The listing as buyers will see it in the results, from what the seller has typed so far: the
 * same summary the shared card reads, so the preview cannot drift from the real thing.
 *
 * <p>What is not typed yet is left out rather than invented: no price until there is one, no
 * place until the town is typed, the cover photo once one is uploaded. There is no id, so the card
 * links nowhere and offers neither the heart nor « Comparer ». No price indicator either: that is
 * the server's verdict, given once the listing is online.
 */
export function previewSummary(
  vehicle: VehicleValue,
  offer: OfferValue,
  context: {
    readonly makes: readonly Make[];
    readonly models: readonly Model[];
    readonly market: Market;
    readonly photos: readonly ImageResponse[];
    readonly seller: PreviewSeller | null;
  },
): PublicListingSummary {
  const { make, model } = vehicleNames(vehicle, context.makes, context.models);
  const minor = 10 ** context.market.minorUnit;
  const price = parseWholeNumber(offer.price);
  const power = parseWholeNumber(vehicle.power);
  const leasing = offer.offerType === OfferType.LEASING;
  const monthly = parseWholeNumber(offer.monthly);
  const detail: PublicListingDetail = {
    // Until the make is chosen the card would be headed by nothing.
    title: offer.title.trim() || (make ? undefined : 'Votre véhicule'),
    priceAmount: price === null ? undefined : price * minor,
    currencyCode: context.market.currencyCode,
    priceNegotiable: !leasing && offer.negotiable,
    mileageKm: parseWholeNumber(vehicle.mileage) ?? undefined,
    condition: (vehicle.condition || undefined) as VehicleCondition | undefined,
    soldNew: vehicle.condition === VehicleCondition.NEW && context.seller?.role === UserRole.PROFESSIONNEL,
    vehicle: {
      make,
      model,
      version: vehicle.version.trim() || undefined,
      firstRegistrationYear: parseWholeNumber(vehicle.year) ?? undefined,
      fuelType: (vehicle.fuel || undefined) as FuelType | undefined,
      gearbox: (vehicle.gearbox || undefined) as Gearbox | undefined,
      bodyType: (vehicle.body || undefined) as BodyType | undefined,
      powerHp: power ?? undefined,
    },
    location: offer.city.trim()
      ? { city: offer.city.trim(), postalCode: offer.postalCode.trim() || undefined, countryCode: context.market.countryCode }
      : undefined,
    seller: context.seller ?? undefined,
    images: [...context.photos],
    damage: vehicle.damaged
      ? {
          types: vehicle.damageTypes as DamageType[],
          running: vehicle.damageRunning ? vehicle.damageRunning === RUNNING : undefined,
          description: vehicle.damageDescription.trim() || undefined,
        }
      : undefined,
    leasing:
      leasing && monthly !== null
        ? {
            type: (offer.leasingType || undefined) as LeasingType | undefined,
            monthlyPayment: monthly * minor,
            durationMonths: parseWholeNumber(offer.duration) ?? undefined,
          }
        : undefined,
  } as PublicListingDetail;
  return { ...summaryOfDetail(detail), id: undefined };
}
