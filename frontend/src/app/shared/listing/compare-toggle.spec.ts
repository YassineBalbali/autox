import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { PublicListingSummary } from '../../core/api';
import { CompareToggle } from './compare-toggle';
import { COMPARISON_LIMIT, Comparison } from './comparison';

const LISTING: PublicListingSummary = { id: 'l-1', title: 'Peugeot 308 BlueHDi 130' };

@Component({
  imports: [CompareToggle],
  // Inside a link, as on a result card, whose whole surface opens the listing.
  template: `
    <a href="/annonces/l-1" (click)="opened = opened + 1">
      <app-compare-toggle listingId="l-1" name="Peugeot 308 BlueHDi 130" [listing]="listing" />
    </a>
  `,
})
class Host {
  readonly listing = LISTING;
  opened = 0;
}

/** « Comparer »: a toggle named after the listing, four listings at most. */
describe('CompareToggle', () => {
  let fixture: ComponentFixture<Host>;

  beforeEach(() => localStorage.clear());
  afterEach(() => localStorage.clear());

  async function render(): Promise<HTMLButtonElement> {
    TestBed.resetTestingModule();
    fixture = TestBed.createComponent(Host);
    await fixture.whenStable();
    return fixture.nativeElement.querySelector('button');
  }

  it('adds the listing as shown, and does not open it', async () => {
    const button = await render();
    expect(button.getAttribute('aria-pressed')).toBe('false');
    expect(button.getAttribute('aria-label')).toBe('Comparer Peugeot 308 BlueHDi 130');

    const click = new MouseEvent('click', { bubbles: true, cancelable: true });
    button.dispatchEvent(click);
    await fixture.whenStable();

    expect(click.defaultPrevented).toBe(true);
    expect(fixture.componentInstance.opened).toBe(0);
    expect(button.getAttribute('aria-pressed')).toBe('true');
    expect(button.getAttribute('aria-label')).toBe('Retirer Peugeot 308 BlueHDi 130 de la comparaison');
    expect(TestBed.inject(Comparison).entries()).toEqual([{ id: 'l-1', listing: LISTING }]);
  });

  it('says why it adds nothing to a full comparison, and stays focusable', async () => {
    localStorage.setItem(
      'autox.compare',
      JSON.stringify(Array.from({ length: COMPARISON_LIMIT }, (_, i) => ({ id: `other-${i}` }))),
    );
    const button = await render();

    expect(button.disabled).toBe(false);
    expect(button.getAttribute('aria-disabled')).toBe('true');
    expect(button.getAttribute('aria-label')).toContain('déjà 4 annonces');
    button.click();
    expect(TestBed.inject(Comparison).has('l-1')).toBe(false);
  });
});
