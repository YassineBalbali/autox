/**
 * "{length} caractères au maximum." with its placeholders replaced.
 *
 * <p>On its own, without Angular's forms, so that pages and services that only fill a sentence
 * do not bring the forms package into the first download.
 */
export function fill(template: string, values: Readonly<Record<string, string>>): string {
  return template.replace(/\{(\w+)\}/g, (whole, name: string) => values[name] ?? whole);
}
