import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';

import { HomeHero } from './home-hero';

describe('HomeHero', () => {
  async function render(): Promise<HTMLElement> {
    TestBed.configureTestingModule({
      imports: [HomeHero],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const fixture = TestBed.createComponent(HomeHero);
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the road photo as decoration, loaded first, in AVIF and WebP with a JPEG fallback', async () => {
    const root = await render();
    const img = root.querySelector<HTMLImageElement>('.hero__photo img')!;
    const sources = [...root.querySelectorAll('.hero__photo source')];

    expect(img.getAttribute('alt')).toBe('');
    expect(img.getAttribute('loading')).toBe('eager');
    expect(img.getAttribute('fetchpriority')).toBe('high');
    expect(img.getAttribute('src')).toMatch(/\.jpg$/);
    expect(img.getAttribute('srcset')).toContain('1920w');
    expect(sources.map((s) => s.getAttribute('type')).filter(Boolean)).toEqual([
      'image/avif',
      'image/webp',
      'image/avif',
      'image/webp',
    ]);
    // A phone gets the taller crop.
    expect(sources[0].getAttribute('media')).toContain('max-width');
    expect(sources[0].getAttribute('srcset')).toContain('road-tall');
  });

  it('puts the headline on the photo and the raised search card after it', async () => {
    const root = await render();

    expect(root.querySelector('.hero__band h1')?.textContent).toContain('L’occasion');
    expect(root.querySelector('.hero__finder app-home-finder')?.classList).toContain('raised');
  });
});
