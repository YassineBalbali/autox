import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, RouterOutlet, provideRouter } from '@angular/router';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { AssistantBlock, BASE_PATH } from '../../core/api';
import { AssistantLauncher, listingOf, offersAssistant } from './assistant-dock';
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
  const settle = async () => {
    fixture.detectChanges();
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

  afterEach(() => vi.restoreAllMocks());

  it('asks nothing, and shows nothing, on a page that does not offer it', async () => {
    await visit('/vendre');
    expect(launcher()).toBeNull();
    backend.expectNone(CAPABILITIES);
  });

  it('shows nothing when the server has no assistant: the switch is the server’s, and off it answers 404', async () => {
    await visit('/recherche', 'absent');
    expect(launcher()).toBeNull();
    expect(root.querySelector('app-assistant-panel')).toBeNull();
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
    expect(text('.panel__subtitle')).toBe('Assistant automatique (IA)');
    expect(text('[data-notice]')).toContain('assistant automatique fondé sur l’intelligence artificielle');
    expect(text('[data-notice]')).toContain('N’écrivez pas de données personnelles');
    expect(root.querySelector('[data-notice] a')?.getAttribute('href')).toBe('/confidentialite#assistant');
    expect(document.activeElement).toBe(composer());
    expect(text('.composer__counter')).toBe('0 / 500');
  });

  it('sends the listing page as context, shows the answer, and sends back the state the server returned', async () => {
    await visit('/annonces/01a1');
    await openPanel();
    const suggestions = [...root.querySelectorAll('.panel__suggestions button')].map((b) => b.textContent?.trim());
    expect(suggestions).toEqual(['Expliquer ce prix', 'Simuler un financement', 'Annonces similaires']);

    (root.querySelector('.panel__suggestions button') as HTMLButtonElement).click();
    await settle();
    const first = pending(TURNS)[0];
    expect(first.request.method).toBe('POST');
    expect(first.request.body).toEqual({ message: 'Expliquer ce prix', context: { listingId: '01a1' } });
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

  it('forgets the conversation on « Nouvelle conversation »: the next turn has no state', async () => {
    await visit('/recherche');
    await openPanel();
    await answer(await write('Une 208'), [BLOCKS.LISTINGS]);
    (root.querySelector('.panel__new') as HTMLButtonElement).click();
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
    expect(text('.panel__busy')).toContain('L’assistant est très demandé aujourd’hui.');
    expect([...root.querySelectorAll('.panel__thread a')].map((a) => a.getAttribute('href'))).toEqual(['/recherche']);
    expect(composer()!.disabled).toBe(true);
  });

  it('says a busy minute is a wait, and lets the user try again', async () => {
    await visit('/recherche');
    await openPanel();
    const request = await write('Une 208');
    request.flush(
      { code: 'ASSISTANT_BUSY', retryAfterSeconds: 20 },
      { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '20' } },
    );
    await settle();

    expect(text('.entry__error')).toContain('L’assistant est très demandé en ce moment');
    expect(composer()!.disabled).toBe(false);
    expect(text('[data-live]')).toContain('très demandé');
  });

  it('shows a spent quota from the start: the button stays, says so, and the composer is off', async () => {
    await visit('/recherche', { ...AVAILABLE, available: false, reason: 'BUSY' });
    expect(launcher()!.classList).toContain('launcher--busy');
    expect(text('#assistant-busy')).toBe('L’assistant est très demandé aujourd’hui.');
    await openPanel();
    expect(composer()!.disabled).toBe(true);
    expect(root.querySelector('.panel__busy a')?.getAttribute('href')).toBe('/recherche');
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
    expect(root.querySelector('.panel__again')).not.toBeNull();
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
