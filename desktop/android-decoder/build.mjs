// node build.mjs: makes the phone apps' decoder.js out of the desktop app's youtubei.js.
import { readFileSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
const here = (path) => fileURLToPath(new URL(path, import.meta.url));
const { build } = createRequire(createRequire(here('../app/package.json')).resolve('vite'))('esbuild');
const { outputFiles } = await build({
  entryPoints: [here('decoder.js')],
  write: false,
  bundle: true, minify: true, format: 'iife', target: 'chrome80', charset: 'utf8', legalComments: 'inline',
});
writeFileSync(here('../../android/app/src/main/assets/decoder.js'), outputFiles[0].text);
// The iPhone app has no page to run it on, only the engine.
writeFileSync(here('../../ios/shared/assets/decoder.js'), `(() => {\n${readFileSync(here('bare.js'), 'utf8')}})();\n${outputFiles[0].text}`);
