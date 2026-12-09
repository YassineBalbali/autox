import { describe, expect, it } from 'vitest';

import { directionsUrl } from './dealer-directions';

/** « Itinéraire »: a Maps URL, no key, to the dealer's name in its town. */
describe('directionsUrl', () => {
  it('asks Google Maps for directions to the name, postal code and city', () => {
    expect(directionsUrl({ name: 'Garage Bellevue', postalCode: '69003', city: 'Lyon' })).toBe(
      'https://www.google.com/maps/dir/?api=1&destination=Garage%20Bellevue%2C%2069003%20Lyon',
    );
  });

  it('makes do with the town alone, and gives nothing without one', () => {
    expect(directionsUrl({ city: 'Nantes' })).toBe('https://www.google.com/maps/dir/?api=1&destination=Nantes');
    expect(directionsUrl({ name: 'Garage', city: '  ' })).toBeNull();
    expect(directionsUrl({ name: 'Garage' })).toBeNull();
  });
});
