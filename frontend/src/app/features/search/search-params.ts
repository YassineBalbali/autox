// The search's URL keys, on their own so the routes' redirect does not bring the whole search
// model into the first download. search-query.ts re-exports them.

/**
 * The query-string keys. French, like every other part of a URL the user sees.
 *
 * <p>A contract once a single link has been shared: renaming one breaks every bookmark
 * that uses it. Add, do not rename.
 */
export const PARAM = {
  // The one key that is not French: `q` is what every search box on the web calls it,
  // and it is what a person editing the URL by hand will try first.
  text: 'q',
  make: 'marque',
  model: 'modele',
  yearMin: 'annee_min',
  yearMax: 'annee_max',
  priceMin: 'prix_min',
  priceMax: 'prix_max',
  mileageMin: 'km_min',
  mileageMax: 'km_max',
  fuel: 'carburant',
  gearbox: 'boite',
  body: 'carrosserie',
  condition: 'etat',
  damage: 'etat_vehicule',
  location: 'lieu',
  goodDeals: 'bonnes_affaires',
  offer: 'offre',
  leasingType: 'type_location',
  monthlyMin: 'mensualite_min',
  monthlyMax: 'mensualite_max',
  durationMin: 'duree_min',
  durationMax: 'duree_max',
  allowanceMin: 'km_an_min',
  sort: 'tri',
  critAirMax: 'critair_max',
} as const;
