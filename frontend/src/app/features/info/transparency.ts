import { DecisionSource, TransparencyCount, TransparencyFigures } from '../../core/api';
import { formatDateFr } from '../../shared/format/date';
import LABELS from '../../../../labels.fr.json';

/**
 * The « Transparence » figures (decision D9) as rows: one list, read by the public page and written
 * by the administrators' CSV, so both say the same thing in the same words.
 */
export interface TransparencyRow {
  /** The section's heading on the page. */
  readonly section: string;
  readonly label: string;
  /** A count, or a sentence for a median or a share. */
  readonly value: number | string;
  /** Indented under the row above it: a part of that total. */
  readonly part?: boolean;
}

/** Where a decision came from, in the public's words. */
export const DECISION_SOURCE_LABELS: Record<DecisionSource, string> = {
  [DecisionSource.USER_NOTICE]: 'Signalement d’un utilisateur',
  [DecisionSource.TRUSTED_FLAGGER]: 'Signalement d’un signaleur de confiance',
  [DecisionSource.AUTOMATED_DETECTION]: 'Détection automatique, décision humaine',
  [DecisionSource.OWN_INITIATIVE]: 'Initiative de l’équipe de modération',
  [DecisionSource.AUTHORITY_ORDER]: 'Injonction d’une autorité',
};

const RESTRICTIONS: Readonly<Record<string, string>> = LABELS.enums.Restriction;
const LISTING_REASONS: Readonly<Record<string, string>> = LABELS.enums.ListingReportReason;
const MESSAGE_REASONS: Readonly<Record<string, string>> = LABELS.enums.MessageReportReason;

export const SECTIONS = {
  notices: 'Signalements reçus',
  actions: 'Mesures prises',
  appeals: 'Contestations',
  detection: 'Détection automatique',
  accounts: 'Comptes',
} as const;

/** A median in hours as a reader says it: « 40 min », « 6 h », « 2,5 jours »; « — » with nothing decided. */
export function durationFr(hours: number | null | undefined): string {
  if (hours == null) {
    return '—';
  }
  if (hours < 1) {
    return `${Math.max(1, Math.round(hours * 60))} min`;
  }
  if (hours < 48) {
    return `${formatOne(hours)} h`;
  }
  return `${formatOne(hours / 24)} jours`;
}

/** « 3 sur 4 (75 %) »; « 0 » when there is nothing to divide. */
export function shareFr(part: number, whole: number): string {
  if (whole === 0) {
    return '0';
  }
  return `${part} sur ${whole} (${Math.round((100 * part) / whole)} %)`;
}

function formatOne(value: number): string {
  return (Math.round(value * 10) / 10).toLocaleString('fr-FR');
}

function counts(section: string, entries: readonly TransparencyCount[], labels: Readonly<Record<string, string>>): TransparencyRow[] {
  return entries.map((entry) => ({ section, label: labels[entry.code] ?? entry.code, value: entry.count, part: true }));
}

/** The period the figures cover, as the page heads them. */
export function periodFr(figures: TransparencyFigures): string {
  return `du ${formatDateFr(figures.from)} au ${formatDateFr(figures.to)}`;
}

export function transparencyRows(figures: TransparencyFigures): TransparencyRow[] {
  const { notices, actions, appeals, detection, accounts } = figures;
  return [
    { section: SECTIONS.notices, label: 'Signalements reçus', value: notices.total },
    { section: SECTIONS.notices, label: 'De personnes ayant un compte', value: notices.fromAccounts, part: true },
    { section: SECTIONS.notices, label: 'De personnes sans compte', value: notices.fromPeopleWithoutAccount, part: true },
    { section: SECTIONS.notices, label: 'De signaleurs de confiance', value: notices.fromTrustedFlaggers, part: true },
    { section: SECTIONS.notices, label: 'Sur une annonce, par motif', value: notices.listingReasons.reduce((sum, c) => sum + c.count, 0) },
    ...counts(SECTIONS.notices, notices.listingReasons, LISTING_REASONS),
    { section: SECTIONS.notices, label: 'Sur un message, par motif', value: notices.messageReasons.reduce((sum, c) => sum + c.count, 0) },
    ...counts(SECTIONS.notices, notices.messageReasons, MESSAGE_REASONS),
    { section: SECTIONS.notices, label: 'Suivis d’une mesure', value: notices.upheld },
    { section: SECTIONS.notices, label: 'Classés sans suite', value: notices.dismissed },
    { section: SECTIONS.notices, label: 'En cours d’examen', value: notices.open },
    { section: SECTIONS.notices, label: 'Délai médian de décision', value: durationFr(notices.medianHoursToDecision) },

    { section: SECTIONS.actions, label: 'Mesures prises', value: actions.total },
    ...counts(SECTIONS.actions, actions.byRestriction, RESTRICTIONS),
    { section: SECTIONS.actions, label: 'Selon ce qui y a conduit', value: actions.total },
    ...counts(SECTIONS.actions, actions.bySource, DECISION_SOURCE_LABELS),
    { section: SECTIONS.actions, label: 'Décidées sans intervention humaine', value: actions.automatedDecisions },
    { section: SECTIONS.actions, label: 'Annulées depuis', value: actions.reversed },

    { section: SECTIONS.appeals, label: 'Contestations reçues', value: appeals.received },
    { section: SECTIONS.appeals, label: 'Décision maintenue', value: appeals.upheld, part: true },
    { section: SECTIONS.appeals, label: 'Décision annulée', value: appeals.reversed, part: true },
    { section: SECTIONS.appeals, label: 'En cours d’examen', value: appeals.open, part: true },
    { section: SECTIONS.appeals, label: 'Délai médian de réponse', value: durationFr(appeals.medianHoursToDecision) },

    { section: SECTIONS.detection, label: 'Annonces signalées aux modérateurs par la détection', value: detection.listingsFlagged },
    {
      section: SECTIONS.detection,
      label: 'Dont refusées ou retirées ensuite par une personne',
      value: shareFr(detection.flaggedThenRemoved, detection.listingsFlagged),
      part: true,
    },
    { section: SECTIONS.detection, label: 'Annonces retenues avant publication', value: detection.listingsHeld },
    {
      section: SECTIONS.detection,
      label: 'Dont refusées ou retirées ensuite par une personne',
      value: shareFr(detection.heldThenRemoved, detection.listingsHeld),
      part: true,
    },

    { section: SECTIONS.accounts, label: 'Avertissements', value: accounts.warnings },
    { section: SECTIONS.accounts, label: 'Suspensions de 30 jours', value: accounts.suspensionsFor30Days },
    { section: SECTIONS.accounts, label: 'Suspensions sans date de fin', value: accounts.suspensionsWithoutEnd },
    { section: SECTIONS.accounts, label: 'Avertissements pour signalements infondés', value: accounts.reporterWarnings },
    { section: SECTIONS.accounts, label: 'Signalements examinés après les autres (90 jours)', value: accounts.reportersDeprioritised },
  ];
}

/**
 * The same rows as a CSV for a French spreadsheet: semicolons, a byte-order mark so the accents
 * survive, and the period and the demo label first, so a file read on its own says what it is.
 */
export function transparencyCsv(figures: TransparencyFigures): string {
  const rows: (string | number)[][] = [['Rubrique', 'Indicateur', 'Valeur']];
  rows.push(['Période', `Année ${figures.year}`, periodFr(figures)]);
  rows.push([
    'Période',
    'Nature des chiffres',
    figures.demoPeriod ? 'Période de démonstration : pas une activité réelle' : 'Activité réelle',
  ]);
  if (figures.yearInProgress) {
    rows.push(['Période', 'Année en cours', `chiffres arrêtés le ${formatDateFr(figures.computedAt)}`]);
  }
  for (const row of transparencyRows(figures)) {
    rows.push([row.section, row.part ? `  ${row.label}` : row.label, row.value]);
  }
  return '﻿' + rows.map((row) => row.map(cell).join(';')).join('\r\n') + '\r\n';
}

/** "autox-transparence-2026.csv". */
export function transparencyCsvName(figures: TransparencyFigures): string {
  return `autox-transparence-${figures.year}.csv`;
}

function cell(value: string | number): string {
  const text = String(value);
  return /[";\r\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text;
}
