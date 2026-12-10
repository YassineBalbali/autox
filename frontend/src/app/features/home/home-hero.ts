import { ChangeDetectionStrategy, Component } from '@angular/core';

import { HomeFinder } from './home-finder';

/**
 * The top of the home page: the road photo from edge to edge under the header, the headline in
 * white on it, and the search card across the photo's bottom edge (under it on a phone).
 *
 * <p>The photo is decorative, so it carries no alternative text. It is served as AVIF, WebP or
 * JPEG in three widths, a taller crop on a phone, and loaded first (never lazily): it is above
 * the fold. Its source and licence are in docs/third-party-assets.md.
 */
@Component({
  selector: 'app-home-hero',
  imports: [HomeFinder],
  templateUrl: './home-hero.html',
  styleUrl: './home-hero.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HomeHero {}
