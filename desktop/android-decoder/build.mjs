// node build.mjs: makes the Android app's decoder.js out of the desktop app's youtubei.js.
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
const here = (path) => fileURLToPath(new URL(path, import.meta.url));
const { build } = createRequire(createRequire(here('../app/package.json')).resolve('vite'))('esbuild');
await build({
  entryPoints: [here('decoder.js')],
  outfile: here('../../android/app/src/main/assets/decoder.js'),
  bundle: true, minify: true, format: 'iife', target: 'chrome80', charset: 'utf8', legalComments: 'inline',
});
