import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';

import { AppealStatus, BASE_PATH, ReportAppealView } from '../../core/api';
import { TOKEN_STORE } from '../../core/auth/token-store';
import { APPEAL_STATUS_LABELS } from './appeal-status';
import { NoticeConfirmPage } from './notice-confirm-page';
import { ReportAppealPage } from './report-appeal-page';

const BASE = 'http://api.test';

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

describe('APPEAL_STATUS_LABELS', () => {
  it('names every state of an appeal', () => {
    for (const status of Object.values(AppealStatus)) {
      expect(APPEAL_STATUS_LABELS[status]).toBeTruthy();
    }
  });
});

/** The link in a notice's confirmation e-mail: one POST with the token, and the outcome. */
describe('NoticeConfirmPage', () => {
  let backend: HttpTestingController;

  async function open(token: string): Promise<{ fixture: ComponentFixture<NoticeConfirmPage>; root: HTMLElement }> {
    backend = configure();
    const fixture = TestBed.createComponent(NoticeConfirmPage);
    fixture.componentRef.setInput('jeton', token);
    await fixture.whenStable();
    return { fixture, root: fixture.nativeElement };
  }

  it('posts the token, without a session, and says the notice has reached the moderators', async () => {
    const { fixture, root } = await open('abc');

    const call = backend.expectOne(`${BASE}/api/v1/notices/confirm`);
    expect(call.request.method).toBe('POST');
    expect(call.request.body).toEqual({ token: 'abc' });
    expect(call.request.headers.has('Authorization')).toBe(false);
    call.flush({ listingId: 'l1', listingTitle: 'Renault Clio V' });
    await fixture.whenStable();

    expect(text(root.querySelector('[data-notice-confirmed]'))).toContain(
      'Votre signalement de l’annonce « Renault Clio V » est confirmé',
    );
    expect(root.querySelector('a[href="/annonces/l1"]')).not.toBeNull();
  });

  it('says the link is not valid when the API refuses it', async () => {
    const { fixture, root } = await open('used');

    backend.expectOne(`${BASE}/api/v1/notices/confirm`).flush(null, { status: 404, statusText: 'Not Found' });
    await fixture.whenStable();

    expect(text(root.querySelector('[data-notice-failed]'))).toContain('Ce lien n’est pas valable');
  });

  it('calls nothing without a token', async () => {
    const { root } = await open('  ');

    backend.expectNone(`${BASE}/api/v1/notices/confirm`);
    expect(root.querySelector('[data-notice-failed]')).not.toBeNull();
  });
});

/** « Contester cette décision » in a report's outcome e-mail. */
describe('ReportAppealPage', () => {
  let backend: HttpTestingController;
  let fixture: ComponentFixture<ReportAppealPage>;

  const DISMISSED: ReportAppealView = {
    what: 'l’annonce « Renault Clio V »',
    decidedAt: '2026-12-02T10:00:00Z',
    contestableUntil: '2099-06-02T10:00:00Z',
  };

  async function open(view: ReportAppealView): Promise<HTMLElement> {
    backend = configure();
    fixture = TestBed.createComponent(ReportAppealPage);
    fixture.componentRef.setInput('jeton', 'tok');
    await fixture.whenStable();
    const lookup = backend.expectOne(`${BASE}/api/v1/report-appeals/lookup`);
    expect(lookup.request.body).toEqual({ token: 'tok' });
    lookup.flush(view);
    await fixture.whenStable();
    return fixture.nativeElement;
  }

  it('says what was reported and decided, and sends the appeal with the token', async () => {
    const root = await open(DISMISSED);

    expect(text(root.querySelector('.panel'))).toContain(
      'Vous avez signalé l’annonce « Renault Clio V ». Le 2 décembre 2026, notre équipe a décidé de ne pas le retirer.',
    );
    const send = root.querySelector('[data-action="send-appeal"]') as HTMLButtonElement;
    expect(send.disabled).toBe(true);

    const box = root.querySelector('#appeal-text') as HTMLTextAreaElement;
    box.value = 'Le vendeur demande un paiement par mandat cash.';
    box.dispatchEvent(new Event('input'));
    await fixture.whenStable();
    send.click();
    await fixture.whenStable();

    const call = backend.expectOne(`${BASE}/api/v1/report-appeals`);
    expect(call.request.body).toEqual({ token: 'tok', text: 'Le vendeur demande un paiement par mandat cash.' });
    expect(call.request.headers.has('Authorization')).toBe(false);
    call.flush({ status: AppealStatus.PENDING, submittedAt: '2026-12-03T08:00:00Z' });
    await fixture.whenStable();

    expect(root.querySelector('#appeal-text')).toBeNull();
    expect(root.querySelector('[data-appeal="PENDING"]')).not.toBeNull();
  });

  it('shows the appeal already made instead of the form', async () => {
    const root = await open({
      ...DISMISSED,
      appeal: { status: AppealStatus.UPHELD, submittedAt: '2026-12-03T08:00:00Z', decidedAt: '2026-12-05T08:00:00Z', reasons: 'Rien d’illicite.' },
    });

    expect(root.querySelector('#appeal-text')).toBeNull();
    expect(text(root.querySelector('[data-appeal="UPHELD"]'))).toContain('Décision maintenue');
    expect(text(root.querySelector('[data-appeal="UPHELD"]'))).toContain('Rien d’illicite.');
  });

  it('says when the 6 months are over', async () => {
    const root = await open({ ...DISMISSED, contestableUntil: '2020-01-01T00:00:00Z' });

    expect(root.querySelector('#appeal-text')).toBeNull();
    expect(root.querySelector('[data-appeal-closed]')).not.toBeNull();
  });

  it('says the link is not valid when the API does not know it', async () => {
    backend = configure();
    fixture = TestBed.createComponent(ReportAppealPage);
    fixture.componentRef.setInput('jeton', 'nope');
    await fixture.whenStable();
    backend.expectOne(`${BASE}/api/v1/report-appeals/lookup`).flush(null, { status: 404, statusText: 'Not Found' });
    await fixture.whenStable();

    expect(fixture.nativeElement.querySelector('[data-appeal-link-failed]')).not.toBeNull();
  });
});
