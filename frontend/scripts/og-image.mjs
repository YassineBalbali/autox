/**
 * The link-preview image, public/og-image.png (1200 × 630): what LinkedIn and messaging apps show
 * for a shared AutoX address. Rendered from scripts/og-image.html by a headless Chrome, so it is
 * the site's own icon, wordmark, faces and colours; run scripts/site-icons.mjs first if the icon
 * changed.
 *
 *   node scripts/og-image.mjs              # Chrome at its usual Windows path
 *   CHROME=/path/to/chrome node scripts/og-image.mjs
 *
 * Kept in the repository like the icons: the build does not need Chrome.
 */
import { execFileSync } from 'node:child_process';
import { existsSync, mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const frontend = join(dirname(fileURLToPath(import.meta.url)), '..');
const chrome = process.env.CHROME ?? 'C:/Program Files/Google/Chrome/Application/chrome.exe';
if (!existsSync(chrome)) throw new Error(`No Chrome at ${chrome}: set CHROME to its path.`);

const profile = mkdtempSync(join(tmpdir(), 'autox-og-'));
const output = join(frontend, 'public/og-image.png');
try {
  execFileSync(chrome, [
    '--headless=new',
    '--disable-gpu',
    '--hide-scrollbars',
    '--allow-file-access-from-files',
    `--user-data-dir=${profile}`,
    '--force-device-scale-factor=1',
    '--window-size=1200,630',
    '--virtual-time-budget=3000',
    `--screenshot=${output}`,
    pathToFileURL(join(frontend, 'scripts/og-image.html')).href,
  ]);
} finally {
  rmSync(profile, { recursive: true, force: true });
}
console.log(`Written ${output}`);
