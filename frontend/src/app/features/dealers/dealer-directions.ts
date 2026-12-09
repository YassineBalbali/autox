/**
 * « Itinéraire »: a Google Maps directions link to a dealer, opened in the visitor's own maps —
 * the Maps app on a phone that has it, the website otherwise. A plain URL (Maps URLs, `api=1`):
 * no embedded map, no script, no API key, nothing sent until the visitor follows it.
 *
 * <p>The destination is the dealer's name with its postal code and city, all the public page
 * gives: the street is not published (see docs/frontend-decisions.md). Maps finds a business by
 * its name in its town; failing that, the visitor lands on the town.
 */
export function directionsUrl(dealer: {
  readonly name?: string | null;
  readonly postalCode?: string | null;
  readonly city?: string | null;
}): string | null {
  const city = dealer.city?.trim();
  if (!city) {
    return null;
  }
  const place = [dealer.postalCode?.trim(), city].filter(Boolean).join(' ');
  const destination = [dealer.name?.trim(), place].filter(Boolean).join(', ');
  return `https://www.google.com/maps/dir/?api=1&destination=${encodeURIComponent(destination)}`;
}
