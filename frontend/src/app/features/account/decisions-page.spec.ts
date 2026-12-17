import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';

import { AppealStatus, BASE_PATH, DecisionGround, DecisionSource, Restriction, StatementOfReasons } from '../../core/api';
import { TOKEN_STORE } from '../../core/auth/token-store';
import { DecisionPage } from './decision-page';
import { DecisionsPage, RESTRICTION_LABELS } from './decisions-page';

const BASE = 'http://api.test';
const DECISIONS = `${BASE}/api/v1/me/decisions`;

const STATEMENT: StatementOfReasons = {
  id: 's1',
  restriction: Restriction.LISTING_REMOVED,
  subjectId: 'l1',
  subjectLabel: 'Peugeot 208 1.2 PureTech',
  summary: 'Votre annonce « Peugeot 208 1.2 PureTech » a été retirée du site.',
  reasonCode: 'SUSPECTED_FRAUD',
  reasonLabel: 'Suspicion de fraude',
  facts: 'Le prix est très inférieur au marché et le paiement est demandé par mandat.',
  trigger: 'Un signalement reçu le 2 décembre 2026. La décision a été prise par une personne.',
  ground: DecisionGround.CONTRACTUAL,
  rule: 'Article 4 des conditions d’utilisation : les annonces frauduleuses sont interdites.',
  source: DecisionSource.USER_NOTICE,
  automatedDetection: false,
  automatedDecision: false,
  decidedAt: '2026-12-03T10:00:00Z',
  contestableUntil: '2099-06-03T10:00:00Z',
};

function configure(): HttpTestingController {
  TestBed.resetTestingModule();
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(),
      provideHttpClientTesting(),
      provideRouter([]),
      { provide: BASE_PATH, useValue: BASE },
      { provide: TOKEN_STORE, useValue: { read: () => null, write: () => undefined, clear: () => undefined } },
    ],
  });
  return TestBed.inject(HttpTestingController);
}

const text = (element: Element | null) => element?.textContent?.replace(/\s+/g, ' ').trim();

describe('RESTRICTION_LABELS', () => {
  it('names every kind of restriction', () => {
    for (const restriction of Object.values(Restriction)) {
      expect(RESTRICTION_LABELS[restriction]).toBeTruthy();
    }
  });
});

describe('DecisionsPage', () => {
  let fixture: ComponentFixture<DecisionsPage>;
  let backend: HttpTestingController;

  async function render(decisions: StatementOfReasons[]): Promise<HTMLElement> {
    backend = configure();
    fixture = TestBed.createComponent(DecisionsPage);
    await fixture.whenStable();
    backend.expectOne(DECISIONS).flush(decisions);
    await fixture.whenStable();
    return fixture.nativeElement;
  }

  it('says so when no decision concerns the person', async () => {
    const root = await render([]);

    expect(text(root.querySelector('[data-empty]'))).toBe('Aucune décision de modération ne vous concerne.');
  });

  it('lists each decision in French, with what it was about and a link to it', async () => {
    const root = await render([STATEMENT, { ...STATEMENT, id: 's0', restriction: Restriction.ACCOUNT_SUSPENDED, subjectLabel: undefined, reversedAt: '2026-12-04T10:00:00Z' }]);

    const rows = Array.from(root.querySelectorAll('.row'));
    expect(rows).toHaveLength(2);
    expect(text(rows[0].querySelector('.row__title'))).toBe('Annonce retirée');
    expect(text(rows[0])).toContain('Peugeot 208 1.2 PureTech');
    expect(text(rows[0])).toContain('Suspicion de fraude');
    expect(rows[0].querySelector('a')?.getAttribute('href')).toBe('/mon-compte/decisions/s1');
    expect(rows[0].querySelector('.tag')).toBeNull();
    expect(text(rows[1].querySelector('.row__title'))).toBe('Compte suspendu');
    expect(text(rows[1].querySelector('.tag'))).toBe('Annulée');
    expect(text(root)).not.toContain('LISTING_REMOVED');
  });

  it('says until when a measure that ends on its own lasts', async () => {
    const root = await render([
      { ...STATEMENT, id: 's2', restriction: Restriction.ACCOUNT_SUSPENDED, subjectLabel: undefined, endsAt: '2027-01-16T10:00:00Z' },
      { ...STATEMENT, id: 's3', restriction: Restriction.ACCOUNT_WARNED, subjectLabel: undefined },
    ]);

    const rows = Array.from(root.querySelectorAll('.row'));
    expect(text(rows[0].querySelector('[data-until]'))).toBe('jusqu’au 16 janvier 2027');
    expect(text(rows[1].querySelector('.row__title'))).toBe('Avertissement');
    expect(rows[1].querySelector('[data-until]')).toBeNull();
  });

  it('offers to try again when the list cannot be loaded', async () => {
    backend = configure();
    fixture = TestBed.createComponent(DecisionsPage);
    await fixture.whenStable();
    backend.expectOne(DECISIONS).flush(null, { status: 500, statusText: 'Server Error' });
    await fixture.whenStable();

    const retry = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    expect(retry.textContent?.trim()).toBe('Réessayer');
    retry.click();
    backend.expectOne(DECISIONS).flush([]);
    await fixture.whenStable();
    expect(fixture.nativeElement.querySelector('[data-empty]')).not.toBeNull();
  });
});

describe('DecisionPage', () => {
  let backend: HttpTestingController;
  let fixture: ComponentFixture<DecisionPage>;

  async function render(statement: StatementOfReasons): Promise<HTMLElement> {
    backend = configure();
    fixture = TestBed.createComponent(DecisionPage);
    fixture.componentRef.setInput('id', statement.id);
    await fixture.whenStable();
    backend.expectOne(`${DECISIONS}/${statement.id}`).flush(statement);
    await fixture.whenStable();
    return fixture.nativeElement;
  }

  const part = (root: HTMLElement, name: string) => text(root.querySelector(`[data-part="${name}"] dd`));

  it('prints the five parts of the statement as they were sent', async () => {
    const root = await render(STATEMENT);

    expect(text(root.querySelector('h1'))).toBe('Annonce retirée');
    expect(text(root.querySelector('.lede'))).toBe('Décision du 3 décembre 2026');
    expect(part(root, 'what')).toBe(STATEMENT.summary);
    expect(part(root, 'why')).toBe(`Motif : Suspicion de fraude. ${STATEMENT.facts}`);
    expect(part(root, 'trigger')).toBe(STATEMENT.trigger);
    expect(part(root, 'rule')).toContain(STATEMENT.rule!);
    expect(part(root, 'contest')).toContain('Vous pouvez contester cette décision jusqu’au 3 juin 2099');
    expect(part(root, 'contest')).toContain('article 21');
  });

  it('says a reversed decision is cancelled and that there is nothing to contest', async () => {
    const root = await render({ ...STATEMENT, reversedAt: '2026-12-05T09:00:00Z' });

    expect(text(root.querySelector('app-alert'))).toContain('Cette décision a été annulée le 5 décembre 2026.');
    expect(part(root, 'contest')).toContain('il n’y a rien à contester');
  });

  it('says when the 6 months to contest are over', async () => {
    const root = await render({ ...STATEMENT, contestableUntil: '2020-01-01T00:00:00Z' });

    expect(part(root, 'contest')).toContain('Le délai de 6 mois pour contester cette décision est passé.');
  });

  it('prints no facts paragraph when the moderator wrote none', async () => {
    const root = await render({ ...STATEMENT, facts: undefined });

    expect(part(root, 'why')).toBe('Motif : Suspicion de fraude.');
    expect(root.querySelector('.decision__facts')).toBeNull();
  });

  /** Types into the appeal's text box as a person would. */
  async function type(root: HTMLElement, value: string): Promise<void> {
    const box = root.querySelector('#appeal-text') as HTMLTextAreaElement;
    box.value = value;
    box.dispatchEvent(new Event('input'));
    await fixture.whenStable();
  }

  const sendButton = (root: HTMLElement) => root.querySelector('[data-action="contest"]') as HTMLButtonElement;

  it('contests through the form, then shows the appeal as under review', async () => {
    const root = await render(STATEMENT);

    expect(sendButton(root).disabled).toBe(true);
    await type(root, 'Le prix est bas car la voiture a de la grêle, c’est écrit dans l’annonce.');
    expect(sendButton(root).disabled).toBe(false);
    sendButton(root).click();
    await fixture.whenStable();

    const call = backend.expectOne(`${DECISIONS}/s1/appeal`);
    expect(call.request.method).toBe('POST');
    expect(call.request.body).toEqual({ text: 'Le prix est bas car la voiture a de la grêle, c’est écrit dans l’annonce.' });
    call.flush({ status: AppealStatus.PENDING, submittedAt: '2026-12-04T08:00:00Z' });
    await fixture.whenStable();

    expect(root.querySelector('#appeal-text')).toBeNull();
    expect(root.querySelector('[data-appeal="PENDING"]')).not.toBeNull();
    expect(part(root, 'contest')).toContain('En cours d’examen');
    expect(part(root, 'contest')).toContain('contestation envoyée le 4 décembre 2026');
  });

  it('keeps the text and says why when the appeal is refused', async () => {
    const root = await render(STATEMENT);
    await type(root, 'Je conteste cette décision.');
    sendButton(root).click();
    await fixture.whenStable();

    backend
      .expectOne(`${DECISIONS}/s1/appeal`)
      .flush({ status: 409, title: 'Conflict', detail: 'Cette décision a déjà été contestée.' }, { status: 409, statusText: 'Conflict' });
    await fixture.whenStable();

    expect((root.querySelector('#appeal-text') as HTMLTextAreaElement).value).toBe('Je conteste cette décision.');
    expect(root.querySelector('[data-part="contest"] app-alert')).not.toBeNull();
  });

  it('shows the answer and the reasons once the appeal is decided, with no form', async () => {
    const root = await render({
      ...STATEMENT,
      reversedAt: '2026-12-06T09:00:00Z',
      appeal: {
        status: AppealStatus.REVERSED,
        submittedAt: '2026-12-04T08:00:00Z',
        decidedAt: '2026-12-06T09:00:00Z',
        reasons: 'Les photos montrent bien les impacts de grêle.',
      },
    });

    expect(root.querySelector('#appeal-text')).toBeNull();
    expect(part(root, 'contest')).toContain('Décision annulée');
    expect(part(root, 'contest')).toContain('Décidé le 6 décembre 2026.');
    expect(part(root, 'contest')).toContain('Les photos montrent bien les impacts de grêle.');
  });
});
