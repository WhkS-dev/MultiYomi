import { build } from 'esbuild';
import { fileURLToPath } from 'node:url';
import { dirname, resolve } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const outfile = resolve(here, '../src/main/resources/multiyomi/novel/runtime.js');

await build({
  entryPoints: [resolve(here, 'runtime-entry.js')],
  bundle: true,
  format: 'iife',
  // Browser builds of cheerio avoid Node-only dependencies (undici, Buffer, fs).
  platform: 'browser',
  target: 'es2020',
  minify: true,
  legalComments: 'eof',
  define: { 'process.env.NODE_ENV': '"production"' },
  outfile,
});

console.log(`Wrote ${outfile}`);
