/**
 * Dates, in French, from the ISO instants the API returns.
 *
 * <p>`Intl.DateTimeFormat` rather than Angular's `DatePipe`. The pipe needs locale data
 * registered for whatever `LOCALE_ID` resolves to, and its formats are Angular's own
 * patterns; `Intl` is in the platform, needs nothing registered, and renders the formats a
 * French reader expects — "3 mars 2026 à 14:05" — without a pattern string to maintain.
 *
 * <p>Every timestamp in the API is UTC. These render in the viewer's own zone, which is the
 * only answer that makes sense on a sessions list: "created at 02:14" has to mean 02:14
 * where the person was, or they cannot recognise their own sign-in.
 */

const DATE_ONLY = new Intl.DateTimeFormat('fr-FR', {
  day: 'numeric',
  month: 'long',
  year: 'numeric',
});

const DATE_AND_TIME = new Intl.DateTimeFormat('fr-FR', {
  day: 'numeric',
  month: 'long',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
});

/** "3 mars 2026", or `null` for a missing or unparseable value. */
export function formatDateFr(iso: string | null | undefined): string | null {
  const date = parse(iso);
  return date ? DATE_ONLY.format(date) : null;
}

/** "3 mars 2026, 14:05". */
export function formatDateTimeFr(iso: string | null | undefined): string | null {
  const date = parse(iso);
  return date ? DATE_AND_TIME.format(date) : null;
}

/**
 * Returns `null` rather than rendering "Invalid Date".
 *
 * <p>Every date field on a generated response model is an optional string, because the
 * backend's output schemas carry no `required` markers. So the absent case is not
 * hypothetical, and a screen showing "Invalid Date" where a timestamp should be is a bug
 * the user reports instead of a field the screen simply omits.
 */
function parse(iso: string | null | undefined): Date | null {
  if (!iso) {
    return null;
  }
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? null : date;
}

const DAY_MS = 24 * 60 * 60 * 1000;

/**
 * How long ago, as a listing card says it: « aujourd’hui », « hier », « il y a 3 jours », « il y a
 * 2 semaines », then the date itself (« le 3 mars 2026 »). Days are counted in the viewer's own
 * calendar, so a listing published at 23:50 is « hier » ten minutes later. `null` for a missing or
 * unparseable value, or a date in the future, which a clock out of step can give.
 */
export function relativeDateFr(iso: string | null | undefined, now: Date = new Date()): string | null {
  const date = parse(iso);
  if (!date) {
    return null;
  }
  const startOf = (d: Date) => new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
  const days = Math.round((startOf(now) - startOf(date)) / DAY_MS);
  if (days < 0) {
    return null;
  }
  if (days === 0) {
    return 'aujourd’hui';
  }
  if (days === 1) {
    return 'hier';
  }
  if (days < 7) {
    return `il y a ${days} jours`;
  }
  if (days < 35) {
    const weeks = Math.floor(days / 7);
    return weeks === 1 ? 'il y a 1 semaine' : `il y a ${weeks} semaines`;
  }
  return `le ${DATE_ONLY.format(date)}`;
}
