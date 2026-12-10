/**
 * « Itinéraire »: a Google Maps directions link to a dealer, opened in the visitor's own maps —
 * the Maps app on a phone that has it, the website otherwise. A plain URL (Maps URLs, `api=1`):
 * no embedded map, no script, no API key, nothing sent until the visitor follows it.
 *
 * <p>The destination is the establishment's street address when the dealer chose to show it
 * (« Afficher l’adresse de l’établissement », off by default: a sole trader's can be their home),
 * with the postal code and city. Otherwise the dealer's name in its town, all the page gives: Maps
 * finds a business by its name; failing that, the visitor lands on the town.
 */
export function directionsUrl(dealer: {
  readonly name?: string | null;
  readonly postalCode?: string | null;
  readonly city?: string | null;
  readonly address?: readonly string[] | null;
}): string | null {
  const city = dealer.city?.trim();
  const street = (dealer.address ?? []).map((line) => line.trim()).filter(Boolean);
  if (!city && !street.length) {
    return null;
  }
  const place = [dealer.postalCode?.trim(), city].filter(Boolean).join(' ');
  const destination = street.length
    ? [...street, place].filter(Boolean).join(', ')
    : [dealer.name?.trim(), place].filter(Boolean).join(', ');
  return `https://www.google.com/maps/dir/?api=1&destination=${encodeURIComponent(destination)}`;
}
