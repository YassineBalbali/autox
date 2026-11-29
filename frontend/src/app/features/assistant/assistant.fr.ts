import { AssistantBlockType, AssistantNoAnswerReason, AssistantQuestion } from '../../core/api';
import { fill } from '../../shared/forms/validation';
import { NBSP, formatIntegerFr } from '../../shared/format/number';
import LABELS from '../../../../labels.fr.json';

/**
 * Assistant AutoX's French, from frontend/labels.fr.json, which the Android app generates from too.
 * The maps over the API's enums are typed as `Record`s: a reason or a question the server adds
 * does not compile until it is worded.
 */
export const WORDS = LABELS.assistant;
export const REASON_TEXT: Record<AssistantNoAnswerReason, string> = LABELS.enums.AssistantNoAnswerReason;
export const QUESTION_TEXT: Record<AssistantQuestion, string> = LABELS.enums.AssistantQuestion;
export const BLOCK_HEADING: Record<AssistantBlockType, string> = LABELS.enums.AssistantBlockType;

export { fill };

/** « 40 000 km », with the space every font draws. */
export function kilometres(value: number): string {
  return `${formatIntegerFr(value)}${NBSP}km`;
}

/** A site path as a link: « /confidentialite#assistant » is the path and its fragment. */
export function routeOf(path: string): { readonly path: string; readonly fragment: string | undefined } {
  const at = path.indexOf('#');
  return at < 0 ? { path, fragment: undefined } : { path: path.slice(0, at), fragment: path.slice(at + 1) };
}
