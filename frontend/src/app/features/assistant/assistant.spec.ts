import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, RouterOutlet, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AssistantBlock, BASE_PATH } from '../../core/api';
import { GUIDES } from '../info/guide';
import { AssistantLauncher, HELP_PATHS, listingOf, offersAssistant } from './assistant-dock';
import { BLOCKS } from './assistant.fixture';

const BASE = 'http://api.test';
const CAPABILITIES = `${BASE}/api/v1/assistant/capabilities`;
const TURNS = `${BASE}/api/v1/assistant/turns`;
const AVAILABLE = { available: true, maxMessageLength: 500, maxTurns: 12 };
const STATE = { earlier: ['Explique-moi le prix'], shown: ['01a1'], turns: 1 };

@Component({ template: '<p>page</p>' })
class Page {}

@Component({
  imports: [RouterOutlet, AssistantLauncher],
  template: '<router-outlet /><app-assistant-launcher />',
})
class Shell {}

describe('offersAssistant', () => {
  it('offers it on the home page, the searches, the listing pages and the help pages, and nowhere else', () => {
    for (const url of ['/', '/recherche?marque=peugeot', '/neuf', '/annonces/01a1', '/aide', '/conseils-achat#visite']) {
      expect(offersAssistant(url), url).toBe(true);
    }
    for (const url of ['/vendre', '/mon-compte', '/messages', '/connexion', '/admin', '/confidentialite', '/la-cote']) {
      expect(offersAssistant(url), url).toBe(false);
    }
  });

  it('knows every help page of help.fr.json, and only those', () => {
    expect([...HELP_PATHS].sort()).toEqual(GUIDES.map((guide) => guide.path).sort());
  });

  it('reads the listing a page is about', () => {
    expect(listingOf('/annonces/01a1?photo=2')).toBe('01a1');
    expect(listingOf('/recherche')).toBeNull();
  });
});

describe('Assistant AutoX on the site', () => {
  let fixture: ComponentFixture<Shell>;
  let backend: HttpTestingController;
  let root: HTMLElement;

  const pending = (url: string): TestRequest[] =>
    backend.match((request) => request.url === url).filter((request) => !request.cancelled);
  /** The listing pages' own requests, answered as they come: what the context card names. */
  let names: Record<string, [string, string]> = {};
  const listings = () => {
    for (const request of backend.match((r) => /\/api\/v1\/listings\/[^/]+$/.test(r.url)).filter((r) => !r.cancelled)) {
      const id = request.request.url.split('/').at(-1)!;
      const name = names[id];
      if (name) {
        request.flush({ id, vehicle: { make: name[0], model: name[1] } });
      } else {
        request.flush({ code: 'NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
      }
    }
  };
  const settle = async () => {
    fixture.detectChanges();
    listings();
    await fixture.whenStable();
    fixture.detectChanges();
  };
  const text = (selector: string) => root.querySelector(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  const launcher = () => root.querySelector<HTMLButtonElement>('.launcher');
  const composer = () => root.querySelector<HTMLInputElement>('#assistant-message');

  async function visit(url: string, capabilities: object | 'absent' = AVAILABLE): Promise<void> {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([
          { path: '', pathMatch: 'full', component: Page },
          { path: 'recherche', component: Page },
          { path: 'annonces/:id', component: Page },
          { path: 'aide', component: Page },
          { path: 'vendre', component: Page },
        ]),
        { provide: BASE_PATH, useValue: BASE },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(Shell);
    root = fixture.nativeElement as HTMLElement;
    await TestBed.inject(Router).navigateByUrl(url);
    await settle();
    for (const request of pending(CAPABILITIES)) {
      if (capabilities === 'absent') {
        request.flush({ code: 'NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
      } else {
        request.flush(capabilities);
      }
    }
    await settle();
  }

  async function openPanel(): Promise<void> {
    launcher()!.click();
    await settle();
  }

  async function write(message: string): Promise<TestRequest> {
    const field = composer()!;
    field.value = message;
    field.dispatchEvent(new Event('input'));
    await settle();
    root.querySelector<HTMLButtonElement>('.composer__send')!.click();
    await settle();
    const [request] = pending(TURNS);
    return request;
  }

  async function answer(request: TestRequest, blocks: AssistantBlock[], state: object = STATE): Promise<void> {
    request.flush({ blocks, state });
    await settle();
  }

  beforeEach(() => {
    names = { '01a1': ['Peugeot', '208'], '01a2': ['Renault', 'Clio'] };
  });

  afterEach(() => vi.restoreAllMocks());

  it('asks nothing, and shows nothing, on a page that does not offer it', async () => {
    await visit('/vendre');
    expect(launcher()).toBeNull();
    backend.expectNone(CAPABILITIES);
  });

  it('shows nothing when the server says the assistant is off, or cannot be asked: the switch is the server’s', async () => {
    await visit('/recherche', { available: false, reason: 'DISABLED', maxMessageLength: 500, maxTurns: 12 });
    expect(launcher()).toBeNull();
    expect(root.querySelector('app-assistant-panel')).toBeNull();
    await visit('/recherche', 'absent');
    expect(launcher()).toBeNull();
  });

  it('offers the « Assistant » button on the home, results, listing and help pages', async () => {
    for (const url of ['/', '/recherche', '/annonces/01a1', '/aide']) {
      await visit(url);
      expect(launcher()?.textContent, url).toContain('Assistant');
      expect(launcher()?.getAttribute('aria-label')).toBe('Ouvrir l’assistant AutoX');
    }
  });

  it('opens a labelled region with the name, « Assistant automatique (IA) » and the notice first, the focus in the composer', async () => {
    await visit('/recherche');
    await openPanel();

    const region = root.querySelector('[role="region"]')!;
    expect(region.getAttribute('aria-labelledby')).toBe('assistant-title');
    expect(text('#assistant-title')).toBe('Assistant AutoX');
    expect(text('.chat__subtitle')).toBe('Assistant automatique (IA)');
    expect(text('[data-notice]')).toContain('assistant automatique fondé sur l’intelligence artificielle');
    expect(text('[data-notice]')).toContain('N’écrivez pas de données personnelles');
    expect(root.querySelector('[data-notice] a')?.getAttribute('href')).toBe('/confidentialite#assistant');
    expect(document.activeElement).toBe(composer());
    expect(text('.composer__counter')).toBe('0 / 500');
  });

  it('sends the listing page as context, shows the answer, and sends back the state the server returned', async () => {
    await visit('/annonces/01a1');
    await openPanel();
    const suggestions = [...root.querySelectorAll('.chat__suggestions button')].map((b) => b.textContent?.trim());
    expect(suggestions).toEqual(['Expliquer ce prix', 'Simuler un financement', 'Annonces similaires']);

    (root.querySelector('.chat__suggestions button') as HTMLButtonElement).click();
    await settle();
    const first = pending(TURNS)[0];
    expect(first.request.method).toBe('POST');
    expect(first.request.body).toEqual({ message: 'Expliquer ce prix', context: { listingId: '01a1' } });
    // Signed out: anonymous use, no token (D3).
    expect(first.request.headers.has('Authorization')).toBe(false);
    expect(text('[data-thinking]')).toBe('L’assistant prépare sa réponse…');
    await answer(first, [BLOCKS.LISTING_FACTS]);

    expect(text('.entry--user')).toContain('Expliquer ce prix');
    expect(text('.entry--answer')).toContain('Peugeot 208');
    expect(text('.entry--answer')).toContain('D’après l’annonce');
    expect(root.querySelector('[data-notice]')).toBeNull();
    expect(text('[data-live]')).toBe('Réponse de l’assistant : L’annonce.');

    const second = await write('Et sur 4 ans ?');
    expect(second.request.body).toEqual({ message: 'Et sur 4 ans ?', state: STATE, context: { listingId: '01a1' } });
  });

  it('opened on a listing with no conversation: « À propos de » that listing and its three suggestions, above the composer', async () => {
    await visit('/annonces/01a1');
    await openPanel();

    expect(text('.chat__about')).toBe('À propos de : Peugeot 208');
    // Above the composer, outside the thread.
    expect(root.querySelector('.chat__thread [data-context]')).toBeNull();
    expect(root.querySelector('[data-context] + .chat__composer')).not.toBeNull();
    expect([...root.querySelectorAll('[data-context] .chat__suggestions button')].map((b) => b.textContent?.trim()))
      .toEqual(['Expliquer ce prix', 'Simuler un financement', 'Annonces similaires']);

    // Used once sent; the listing stays the context.
    await answer(await write('Combien par mois ?'), [BLOCKS.FINANCING]);
    expect(root.querySelector('.chat__suggestions')).toBeNull();
    expect(text('.chat__about')).toBe('À propos de : Peugeot 208');
  });

  it('opened on another listing with a conversation under way: the history kept, the new listing in context, its suggestions offered', async () => {
    await visit('/annonces/01a1');
    await openPanel();
    await answer(await write('Expliquer ce prix'), [BLOCKS.LISTING_FACTS]);
    (root.querySelector('.chat__close') as HTMLButtonElement).click();
    await settle();

    await TestBed.inject(Router).navigateByUrl('/annonces/01a2');
    await settle();
    await openPanel();

    expect(text('.entry--user')).toContain('Expliquer ce prix');
    expect(text('.entry--answer')).toContain('Peugeot 208');
    expect(text('.chat__about')).toBe('À propos de : Renault Clio');
    const suggestion = root.querySelector<HTMLButtonElement>('[data-context] .chat__suggestions button')!;
    expect(suggestion.textContent?.trim()).toBe('Expliquer ce prix');

    suggestion.click();
    await settle();
    // The new listing is the turn's context; the server makes it the focus.
    expect(pending(TURNS)[0].request.body).toEqual({
      message: 'Expliquer ce prix',
      state: STATE,
      context: { listingId: '01a2' },
    });
  });

  it('names « cette annonce » when the listing cannot be read, and shows no listing context off a listing page', async () => {
    names = {};
    await visit('/annonces/01a1');
    await openPanel();
    expect(text('.chat__about')).toBe('À propos de cette annonce');

    await visit('/recherche');
    await openPanel();
    expect(root.querySelector('[data-context]')).toBeNull();
    expect(root.querySelector('.chat__suggestions')).toBeNull();
  });

  it('forgets the conversation on « Nouvelle conversation »: the next turn has no state', async () => {
    await visit('/recherche');
    await openPanel();
    await answer(await write('Une 208'), [BLOCKS.LISTINGS]);
    (root.querySelector('.chat__new') as HTMLButtonElement).click();
    await settle();

    expect(root.querySelectorAll('.entry').length).toBe(0);
    expect(root.querySelector('[data-notice]')).not.toBeNull();
    expect((await write('Une Clio')).request.body).toEqual({ message: 'Une Clio' });
  });

  it('keeps nothing in the browser: no localStorage, no sessionStorage', async () => {
    const stored = vi.spyOn(Storage.prototype, 'setItem');
    await visit('/recherche');
    await openPanel();
    await answer(await write('Une 208'), [BLOCKS.LISTINGS, BLOCKS.SEARCH_LINK]);
    await answer(await write('la moins chère'), [BLOCKS.LISTINGS]);
    expect(stored).not.toHaveBeenCalled();
  });

  it('says when the day’s quota is spent, offers the ordinary search, and sends nothing more', async () => {
    await visit('/recherche');
    await openPanel();
    const request = await write('Une 208');
    request.flush(
      { code: 'ASSISTANT_QUOTA', retryAfterSeconds: 7200 },
      { status: 503, statusText: 'Service Unavailable', headers: { 'Retry-After': '7200' } },
    );
    await settle();

    expect(text('.entry__error')).toContain('L’assistant a atteint sa limite pour aujourd’hui');
    expect(text('.chat__busy')).toContain('L’assistant est très demandé aujourd’hui.');
    expect([...root.querySelectorAll('.chat__thread a')].map((a) => a.getAttribute('href'))).toEqual(['/recherche']);
    expect(composer()!.disabled).toBe(true);
  });

  it('says a long busy wait in one sentence, with its time, and lets the user try again', async () => {
    await visit('/recherche');
    await openPanel();
    const request = await write('Une 208');
    request.flush(
      { code: 'ASSISTANT_BUSY', retryAfterSeconds: 45 },
      { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '45' } },
    );
    await settle();

    expect(text('.entry__error')).toBe('L’assistant est très demandé en ce moment. Réessayez dans 45 secondes.');
    expect(root.querySelector('[data-retrying]')).toBeNull();
    expect(composer()!.disabled).toBe(false);
    expect(text('[data-live]')).toContain('très demandé');
  });

  describe('a short busy wait', () => {
    beforeEach(() => vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] }));
    afterEach(() => vi.useRealTimers());

    async function busy(seconds: number): Promise<void> {
      await visit('/recherche');
      await openPanel();
      (await write('Une 208 essence')).flush(
        { code: 'ASSISTANT_BUSY', retryAfterSeconds: seconds },
        { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': String(seconds) } },
      );
      await settle();
    }

    it('is counted down in the panel, then the same message goes again by itself', async () => {
      await busy(3);
      expect(text('[data-retrying]')).toContain('L’assistant est très demandé : nouvel essai dans 3 s.');
      expect(text('[data-live]')).toBe('L’assistant est très demandé : nouvel essai automatique dans 3 secondes.');
      expect(root.querySelector('.entry--error')).toBeNull();
      expect(root.querySelector<HTMLButtonElement>('.composer__send')!.disabled).toBe(true);

      vi.advanceTimersByTime(1000);
      await settle();
      expect(text('[data-retrying]')).toContain('nouvel essai dans 2 s.');
      expect(pending(TURNS)).toHaveLength(0);

      vi.advanceTimersByTime(2000);
      await settle();
      const again = pending(TURNS);
      expect(again).toHaveLength(1);
      expect(again[0].request.body).toEqual({ message: 'Une 208 essence' });
      await answer(again[0], [BLOCKS.LISTINGS]);
      expect(root.querySelectorAll('.entry--user')).toHaveLength(1);
      expect(root.querySelector('[data-retrying]')).toBeNull();
    });

    it('can be cancelled: nothing is sent, and the message comes back to the composer', async () => {
      await busy(5);
      (root.querySelector('[data-retrying] button') as HTMLButtonElement).click();
      await settle();

      vi.advanceTimersByTime(10_000);
      await settle();
      expect(pending(TURNS)).toHaveLength(0);
      expect(root.querySelectorAll('.entry')).toHaveLength(0);
      expect(composer()!.value).toBe('Une 208 essence');
      expect(document.activeElement).toBe(composer());
    });
  });

  it('shows a spent quota from the start: the button stays, says so, and the composer is off', async () => {
    await visit('/recherche', { ...AVAILABLE, available: false, reason: 'BUSY' });
    expect(launcher()!.classList).toContain('launcher--busy');
    expect(text('#assistant-busy')).toBe('L’assistant est très demandé aujourd’hui.');
    await openPanel();
    expect(composer()!.disabled).toBe(true);
    expect(root.querySelector('.chat__busy a')?.getAttribute('href')).toBe('/recherche');
  });

  it('closes on Escape and gives the focus back to the button', async () => {
    await visit('/recherche');
    await openPanel();
    root.querySelector('app-assistant-panel')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await settle();

    expect(root.querySelector('app-assistant-panel')).toBeNull();
    expect(document.activeElement).toBe(launcher());
  });

  it('ends a conversation the server says is over, and offers a new one', async () => {
    await visit('/recherche');
    await openPanel();
    await answer(await write('Encore une'), [BLOCKS.NO_ANSWER_CONVERSATION_OVER]);

    expect(text('.entry--answer')).toContain('Cette conversation est terminée');
    expect(composer()!.disabled).toBe(true);
    expect(root.querySelector('.chat__again')).not.toBeNull();
  });

  it('puts a quick reply through as the next message', async () => {
    await visit('/recherche');
    await openPanel();
    await answer(await write('Je veux une 3008'), [BLOCKS.CLARIFY_OFFER_TYPE]);
    const replies = [...root.querySelectorAll<HTMLButtonElement>('.block__replies button')];
    expect(replies.map((b) => b.textContent?.trim())).toEqual(['Acheter', 'Louer']);

    replies[1].click();
    await settle();
    expect(pending(TURNS)[0].request.body).toMatchObject({ message: 'Louer', state: STATE });
  });

  it('puts the first words of a message in the composer after « out of scope », to finish', async () => {
    await visit('/recherche');
    await openPanel();
    await answer(await write('Une recette de crêpes'), [BLOCKS.NO_ANSWER_OUT_OF_SCOPE]);
    (root.querySelector('.block__replies button') as HTMLButtonElement).click();
    await settle();

    expect(composer()!.value).toBe('Je cherche ');
    expect(document.activeElement).toBe(composer());
    expect(pending(TURNS)).toHaveLength(0);
  });
});
