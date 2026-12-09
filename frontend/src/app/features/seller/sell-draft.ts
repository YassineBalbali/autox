import { OfferValue, VehicleValue } from './listing-form';

/** The `localStorage` key. Listed on the cookies page, whose spec reads it from here. */
export const SELL_DRAFT_STORAGE_KEY = 'autox.sell-draft';

/**
 * What a seller has typed on « Vendre » before the draft exists on the server.
 *
 * <p>The server keeps a draft from the end of the « Prix » step on: a listing needs a price and a
 * place before it can be created. Before that, what was typed lives here, in this browser only,
 * so that a closed tab or a reload does not lose the vehicle. It is removed once the server has
 * the draft, and it belongs to the account that typed it: another account signing in on the same
 * browser does not find it.
 */
export interface SellDraft {
  /** The account's id, or `null` when nobody was signed in. */
  readonly owner: string | null;
  readonly savedAt: string;
  readonly vehicle: Partial<VehicleValue>;
  readonly offer: Partial<OfferValue>;
}

export function readSellDraft(owner: string | null): SellDraft | null {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(SELL_DRAFT_STORAGE_KEY) ?? 'null');
    if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) {
      return null;
    }
    const draft = parsed as Record<string, unknown>;
    if ((draft['owner'] ?? null) !== owner) {
      return null;
    }
    // Validated, not trusted: only the fields the forms have, of the type they have.
    return {
      owner,
      savedAt: typeof draft['savedAt'] === 'string' ? draft['savedAt'] : '',
      vehicle: fields(draft['vehicle'], VEHICLE_FIELDS) as Partial<VehicleValue>,
      offer: fields(draft['offer'], OFFER_FIELDS) as Partial<OfferValue>,
    };
  } catch {
    return null;
  }
}

export function writeSellDraft(draft: SellDraft): void {
  try {
    localStorage.setItem(SELL_DRAFT_STORAGE_KEY, JSON.stringify(draft));
  } catch {
    // Not remembered: the form still works for this visit.
  }
}

export function clearSellDraft(): void {
  try {
    localStorage.removeItem(SELL_DRAFT_STORAGE_KEY);
  } catch {
    // Nothing to clear.
  }
}

/** Whether a seller has typed anything worth keeping. The kind of offer has a default, so it does not count. */
export function hasContent(vehicle: Partial<VehicleValue>, offer: Partial<OfferValue>): boolean {
  const { offerType: _default, ...typed } = offer;
  return [...Object.values(vehicle), ...Object.values(typed)].some((value) =>
    Array.isArray(value) ? value.length > 0 : typeof value === 'string' ? value.trim() !== '' : value === true,
  );
}

type Kind = 'text' | 'flag' | 'list';

const VEHICLE_FIELDS: Record<keyof VehicleValue, Kind> = {
  make: 'text',
  makeText: 'text',
  model: 'text',
  modelText: 'text',
  version: 'text',
  year: 'text',
  mileage: 'text',
  fuel: 'text',
  power: 'text',
  gearbox: 'text',
  body: 'text',
  condition: 'text',
  damaged: 'flag',
  damageTypes: 'list',
  damageRunning: 'text',
  damageDescription: 'text',
};

const OFFER_FIELDS: Record<keyof OfferValue, Kind> = {
  title: 'text',
  price: 'text',
  negotiable: 'flag',
  offerType: 'text',
  leasingType: 'text',
  monthly: 'text',
  firstPayment: 'text',
  duration: 'text',
  mileagePerYear: 'text',
  optionPrice: 'text',
  description: 'text',
  postalCode: 'text',
  city: 'text',
};

function fields(raw: unknown, known: Record<string, Kind>): Record<string, unknown> {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    return {};
  }
  const kept: Record<string, unknown> = {};
  for (const [name, kind] of Object.entries(known)) {
    const value = (raw as Record<string, unknown>)[name];
    const ok =
      kind === 'text'
        ? typeof value === 'string' && value.length <= 10_000
        : kind === 'flag'
          ? typeof value === 'boolean'
          : Array.isArray(value) && value.every((entry) => typeof entry === 'string');
    if (ok) {
      kept[name] = value;
    }
  }
  return kept;
}
