import { ModerationAccountStep, ModerationQueueSource, ModerationQueueWhy, UserRole } from '../../core/api';
import LABELS from '../../../../labels.fr.json';

/** The « why it's here » chips. */
export const WHY_LABELS: Record<ModerationQueueWhy, string> = {
  [ModerationQueueWhy.HELD]: 'Retenue avant publication',
  [ModerationQueueWhy.REPORTED]: 'Signalée',
  [ModerationQueueWhy.FLAGGED]: 'Suspecte',
  [ModerationQueueWhy.PENDING_REVIEW]: 'À vérifier',
  [ModerationQueueWhy.EDITED]: 'Modifiée après validation',
  [ModerationQueueWhy.MESSAGE_REPORTED]: 'Message signalé',
  [ModerationQueueWhy.APPEAL]: 'Contestation',
  [ModerationQueueWhy.TRUSTED_FLAGGER]: 'Signaleur de confiance',
  [ModerationQueueWhy.REPEAT_OFFENDER]: 'Récidive',
  [ModerationQueueWhy.REPORTER_MISUSE]: 'Signalements infondés',
  [ModerationQueueWhy.LOW_PRIORITY]: 'Priorité basse',
};

/** What the queue suggests about an account, as the button that applies it says it. */
export const STEP_LABELS: Record<ModerationAccountStep, string> = {
  [ModerationAccountStep.WARN]: 'Avertir le compte',
  [ModerationAccountStep.SUSPEND_30_DAYS]: 'Suspendre 30 jours',
  [ModerationAccountStep.SUSPEND_PERMANENTLY]: 'Suspendre définitivement',
  [ModerationAccountStep.WARN_REPORTER]: 'Avertir sur ses signalements',
  [ModerationAccountStep.DEPRIORITISE_REPORTS]: 'Examiner ses signalements après les autres',
};

/** Why the step is suggested, in one sentence: the rule (D11, reporter misuse), not a verdict. */
export const STEP_RULES: Record<ModerationAccountStep, string> = {
  [ModerationAccountStep.WARN]:
    'Deux annonces refusées ou retirées pour fraude, ou trois pour tout motif, en douze mois : un avertissement est suggéré.',
  [ModerationAccountStep.SUSPEND_30_DAYS]:
    'Une annonce refusée ou retirée après un avertissement : une suspension de 30 jours est suggérée.',
  [ModerationAccountStep.SUSPEND_PERMANENTLY]:
    'Une annonce refusée ou retirée après une suspension de 30 jours : une suspension définitive est suggérée.',
  [ModerationAccountStep.WARN_REPORTER]:
    'Au moins dix signalements examinés en 90 jours, moins d’un sur dix retenu : un avertissement est suggéré.',
  [ModerationAccountStep.DEPRIORITISE_REPORTS]:
    'Un signalement infondé de plus après l’avertissement : ses signalements peuvent passer après les autres pendant 90 jours (ce n’est pas une exclusion).',
};

/** The source filter, by the word it has in the URL (`?source=`). */
export const SOURCES: readonly { slug: string; value: ModerationQueueSource; label: string }[] = [
  { slug: 'retenues', value: ModerationQueueSource.HELD, label: 'Retenues' },
  { slug: 'a-verifier', value: ModerationQueueSource.REVIEW, label: 'À vérifier' },
  { slug: 'signalees', value: ModerationQueueSource.REPORTS, label: 'Signalées' },
  { slug: 'suspectes', value: ModerationQueueSource.FLAGGED, label: 'Suspectes' },
  { slug: 'messages', value: ModerationQueueSource.MESSAGES, label: 'Messages' },
  { slug: 'contestations', value: ModerationQueueSource.APPEALS, label: 'Contestations' },
  { slug: 'comptes', value: ModerationQueueSource.ACCOUNTS, label: 'Comptes' },
];

export const ROLES: readonly { slug: string; value: UserRole; label: string }[] = [
  { slug: 'particulier', value: UserRole.PARTICULIER, label: 'Particuliers' },
  { slug: 'pro', value: UserRole.PROFESSIONNEL, label: 'Professionnels' },
];

/** A report's reason in words, whether it was about a listing or a message. */
const REPORT_REASON_LABELS: Readonly<Record<string, string>> = {
  ...LABELS.enums.MessageReportReason,
  ...LABELS.enums.ListingReportReason,
};

export function reportReasonLabel(code: string): string {
  return REPORT_REASON_LABELS[code] ?? code;
}

/** Every reason the filter offers, listing reasons first, each once. */
export const REPORT_REASON_CHOICES: readonly { code: string; label: string }[] = Object.keys(REPORT_REASON_LABELS)
  .sort((a, b) => REPORT_REASON_LABELS[a].localeCompare(REPORT_REASON_LABELS[b], 'fr'))
  .map((code) => ({ code, label: REPORT_REASON_LABELS[code] }));

const MINUTE = 60_000;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;

/** How long a row has waited: « 12 min », « 5 h », « 3 j ». */
export function waited(since: string, now = Date.now()): string {
  const elapsed = Math.max(0, now - new Date(since).getTime());
  if (elapsed < HOUR) {
    return `${Math.max(1, Math.floor(elapsed / MINUTE))} min`;
  }
  if (elapsed < DAY) {
    return `${Math.floor(elapsed / HOUR)} h`;
  }
  return `${Math.floor(elapsed / DAY)} j`;
}

/** Past the plan's target of 48 hours for a report, the age is shown as late. */
export function late(since: string, now = Date.now()): boolean {
  return now - new Date(since).getTime() >= 2 * DAY;
}
