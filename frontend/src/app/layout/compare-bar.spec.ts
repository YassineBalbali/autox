import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { Comparison } from '../shared/listing/comparison';
import { CompareBar } from './compare-bar';

@Component({ template: '' })
class Blank {}

/** « Comparer (n) », fixed to the window, once a listing is in the comparison. */
describe('CompareBar', () => {
  beforeEach(() => localStorage.clear());
  afterEach(() => localStorage.clear());

  async function render(url: string, ids: string[]) {
    localStorage.setItem('autox.compare', JSON.stringify(ids.map((id) => ({ id }))));
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideRouter([{ path: '**', component: Blank }])],
    });
    await TestBed.inject(Router).navigateByUrl(url);
    const fixture = TestBed.createComponent(CompareBar);
    await fixture.whenStable();
    return { fixture, root: fixture.nativeElement as HTMLElement };
  }

  it('is not there while nothing is compared', async () => {
    const { root } = await render('/recherche', []);

    expect(root.querySelector('[data-compare-bar]')).toBeNull();
  });

  it('links to the comparison with the count, and empties it', async () => {
    const { fixture, root } = await render('/recherche', ['a', 'b']);

    const link = root.querySelector('[data-compare-bar] a')!;
    expect(link.textContent?.trim()).toBe('Comparer (2)');
    expect(link.getAttribute('href')).toBe('/comparer');

    (root.querySelector('[data-compare-bar] button') as HTMLButtonElement).click();
    await fixture.whenStable();
    expect(TestBed.inject(Comparison).count()).toBe(0);
    expect(root.querySelector('[data-compare-bar]')).toBeNull();
  });

  it('stays off the comparison itself, selling and the back office', async () => {
    for (const url of ['/comparer', '/vendre', '/admin', '/mes-annonces/x/modifier']) {
      const { root } = await render(url, ['a']);
      expect(root.querySelector('[data-compare-bar]'), url).toBeNull();
    }
  });

  it('rises above the contact bar on a listing page', async () => {
    const { root } = await render('/annonces/a', ['a']);

    expect(root.classList.contains('above-bar')).toBe(true);
  });
});
