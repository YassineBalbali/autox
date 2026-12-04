import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';

import {
  AssistantBlock,
  AssistantBlockType,
  AssistantListingFacts,
  AssistantNoAnswerReason,
  BASE_PATH,
  DamageType,
  OfferType,
} from '../../core/api';
import { AssistantBlockView } from './assistant-block';
import { BLOCKS } from './assistant.fixture';
import { BLOCK_HEADING, REASON_TEXT } from './assistant.fr';

/** Each block as the panel shows it: the server's figures in the site's words, a source, a way on. */
describe('AssistantBlockView', () => {
  function render(block: AssistantBlock): {
    fixture: ComponentFixture<AssistantBlockView>;
    root: HTMLElement;
  } {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: BASE_PATH, useValue: 'http://api.test' },
      ],
    });
    const fixture = TestBed.createComponent(AssistantBlockView);
    fixture.componentRef.setInput('block', block);
    fixture.detectChanges();
    return { fixture, root: fixture.nativeElement as HTMLElement };
  }
  const words = (root: HTMLElement) => root.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  /** Each term with its value, as « term: value ». */
  const pairs = (root: HTMLElement) =>
    [...root.querySelectorAll('dl > div')].map((row) =>
      [row.querySelector('dt')?.textContent, row.querySelector('dd')?.textContent]
        .map((part) => part?.replace(/\s+/g, ' ').trim())
        .filter(Boolean)
        .join(': '),
    );
  const hrefs = (root: HTMLElement) =>
    [...root.querySelectorAll('a')].map((a) => a.getAttribute('href'));

  it('gives every block a heading for screen readers, visible on the ones with content of their own', () => {
    for (const block of Object.values(BLOCKS)) {
      const { root } = render(block);
      const heading = root.querySelector('h3')!;
      expect(heading.textContent?.trim()).toBe(BLOCK_HEADING[block.type]);
      const quiet = [
        AssistantBlockType.NO_ANSWER,
        AssistantBlockType.CLARIFY,
        AssistantBlockType.CONTACT_REMOVED,
        AssistantBlockType.NOT_UNDERSTOOD,
        AssistantBlockType.SEARCH_LINK,
      ].includes(block.type);
      expect(heading.classList.contains('visually-hidden'), block.type).toBe(quiet);
    }
  });

  it('shows listings as cards linking to their pages, with price, verdict and Crit’Air', () => {
    const { root } = render(BLOCKS.LISTINGS);
    const text = words(root);
    expect(text).toContain('Peugeot 208');
    expect(text).toContain('2020 · 40 000 km · Essence · Manuelle');
    expect(text).toContain('12 990 €');
    expect(text).toContain('Bonne affaire');
    expect(hrefs(root)).toEqual(['/annonces/01a1', '/annonces/01a2']);
  });

  it('shows a listing’s facts with their source', () => {
    const text = words(render(BLOCKS.LISTING_FACTS).root);
    expect(text).toContain('07/2020');
    expect(text).toContain('100 ch');
    expect(text).toContain('Professionnel');
    expect(text).toContain('D’après l’annonce');
    expect(render(BLOCKS.LISTING_FACTS).root.querySelector('[data-no-verdict]')).toBeNull();
  });

  it('says why a listing’s facts have no price indicator, and offers La Cote when it can value the car', () => {
    const without = (facts: Partial<AssistantListingFacts>): AssistantBlock => ({
      ...BLOCKS.LISTING_FACTS,
      facts: { ...BLOCKS.LISTING_FACTS.facts, verdict: undefined, ...facts },
    });
    const root = (block: AssistantBlock) => render(block).root;
    const note = (block: AssistantBlock) =>
      root(block).querySelector('[data-no-verdict]')?.textContent?.trim();

    // Too few comparables: the sentence, then La Cote, which can widen the comparison.
    const used = root(without({}));
    expect(note(without({}))).toBe(
      'Pas d’indicateur de prix : il n’y a pas assez d’annonces comparables en ligne pour situer ce prix.',
    );
    expect(hrefs(used)).toEqual(['/annonces/01a1', '/la-cote']);
    expect(words(used)).toContain('Estimer ce modèle sur La Cote');
    // A model typed as text: La Cote needs the catalogue's.
    expect(hrefs(root(without({ model: undefined })))).not.toContain('/la-cote');

    // Never judged, whatever the comparables: no La Cote either.
    expect(note(without({ condition: 'NEW' }))).toContain('pour une voiture neuve');
    expect(note(without({ offer: OfferType.LEASING }))).toContain('pour une location');
    expect(note(without({ damageTypes: [DamageType.BODYWORK] }))).toContain(
      'pour une voiture endommagée',
    );
    expect(hrefs(root(without({ condition: 'NEW' })))).not.toContain('/la-cote');
  });

  it('names the listing each comparison finding is about', () => {
    expect(pairs(render(BLOCKS.COMPARISON).root)).toEqual([
      'La moins chère: Renault Clio',
      'La moins kilométrée: Peugeot 208',
      'La plus récente: Peugeot 208',
      'Écart de prix : 2 090 €',
      'Écart de kilométrage : 22 500 km',
    ]);
  });

  it('shows a simulation with the monthly payment, the example rate said so, and the mandatory mentions', () => {
    const { root } = render(BLOCKS.FINANCING);
    const text = words(root);
    expect(root.querySelector('.block__figure-label')?.textContent?.trim()).toBe('Mensualité');
    expect(
      root.querySelector('.block__figure-value')?.textContent?.replace(/\s+/g, ' ').trim(),
    ).toBe('234,13 €');
    expect(pairs(root)).toContain('Durée: 48 mois');
    expect(pairs(root)).toContain('Taux annuel: 5,9 % (taux d’exemple, pas une offre de crédit)');
    expect(text).toContain('Un crédit vous engage et doit être remboursé.');
    expect(text).toContain('Simulation indicative, sans valeur d’offre de crédit');
    expect(hrefs(root)).toEqual(['/annonces/01a1']);
  });

  it('shows a Crit’Air estimate as the site’s vignette, and says when the date does not settle it', () => {
    // The site's own vignette, which says the class is estimated and where it applies.
    const sticker = render(BLOCKS.CRIT_AIR).root;
    expect(sticker.querySelector('app-crit-air')).not.toBeNull();
    expect(words(sticker)).toContain('Crit’Air 2');
    // The vignette is a picture of the class, hidden from screen readers: the class is read once.
    expect(sticker.querySelector('.crit-air__vignette')?.getAttribute('aria-hidden')).toBe('true');
    const read = sticker.cloneNode(true) as HTMLElement;
    read.querySelectorAll('[aria-hidden="true"]').forEach((hidden) => hidden.remove());
    expect(words(read).match(/Crit’Air ?2/g)).toEqual(['Crit’Air 2']);
    expect(words(render(BLOCKS.CRIT_AIR_UNSETTLED).root)).toContain(
      'seul le certificat officiel fait foi',
    );
    expect(words(render(BLOCKS.CRIT_AIR_UNSETTLED).root)).toContain(
      'Le mois de première immatriculation décide',
    );
  });

  it('shows a valuation’s range and its comparables, or says there are too few', () => {
    const text = words(render(BLOCKS.VALUATION).root);
    expect(text).toContain('Entre 11 800 € et 13 500 €');
    expect(text).toContain('D’après 23 annonces comparables sur AutoX');
    const few = render(BLOCKS.VALUATION_TOO_FEW).root;
    expect(words(few)).toContain('3 sur 5 nécessaires');
    expect(hrefs(few)).toEqual(['/la-cote']);
  });

  it('quotes a help passage with its links, and names the page and section it is from', () => {
    const { root } = render(BLOCKS.HELP_PASSAGE);
    expect(words(root)).toContain(
      'D’après nos pages d’aide : Centre d’aide › Comment arrêter les alertes ?',
    );
    expect(hrefs(root)).toEqual(['/aide#comment-arreter-les-alertes', '/mes-recherches']);
    expect(root.querySelector('strong')?.textContent).toBe('supprimez');
  });

  it('words each refusal from the labels, with its way forward', () => {
    const seller = render(BLOCKS.NO_ANSWER_SELLER_CONTACT).root;
    expect(words(seller)).toContain(REASON_TEXT[AssistantNoAnswerReason.SELLER_CONTACT]);
    expect(hrefs(seller)).toEqual(['/annonces/01a1#contact-titre']);
    expect(hrefs(render(BLOCKS.NO_ANSWER_NOT_IN_HELP).root)).toEqual(['/aide']);

    const outOfScope = render(BLOCKS.NO_ANSWER_OUT_OF_SCOPE).root;
    expect([...outOfScope.querySelectorAll('button')].map((b) => b.textContent?.trim())).toEqual([
      'Trouver une voiture',
      'Simuler un financement',
      'Connaître une vignette Crit’Air',
      'Répondre sur le site',
    ]);
  });

  it('asks its questions from the labels, with quick replies where there are two answers', () => {
    const { fixture, root } = render(BLOCKS.CLARIFY_OFFER_TYPE);
    const sent: string[] = [];
    fixture.componentInstance.reply.subscribe((message) => sent.push(message));
    expect(words(root)).toContain('Vous souhaitez acheter, ou louer (LOA, LLD) ?');
    root.querySelectorAll('button')[0].dispatchEvent(new Event('click'));
    expect(sent).toEqual(['Acheter']);
    expect(render(BLOCKS.CLARIFY_VEHICLE).root.querySelectorAll('button')).toHaveLength(0);
  });

  it('says what it set aside: the words not understood, and contact details removed', () => {
    expect(words(render(BLOCKS.NOT_UNDERSTOOD).root)).toContain(
      'Je n’ai pas tenu compte de : couleur pistache',
    );
    expect(words(render(BLOCKS.CONTACT_REMOVED).root)).toContain(
      'je les ai retirés avant de l’envoyer',
    );
  });
});
