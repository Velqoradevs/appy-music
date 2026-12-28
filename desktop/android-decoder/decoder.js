// Reads YouTube's player with the same library the desktop app uses, inside the phone apps.
// Built by build.mjs into android/app/src/main/assets and ios/shared/assets.
import { Platform } from '../app/node_modules/youtubei.js/dist/src/utils/index.js';
import Player from '../app/node_modules/youtubei.js/dist/src/core/Player.js';

Platform.load({
  runtime: 'browser',
  server: false,
  Cache: class {},
  sha1Hash: async () => '',
  uuidv4: () => '',
  // The page has no network of its own: the app fetches the player and hands it over.
  fetch: async () => new Response(Phone.source()),
  Request, Response, Headers, FormData, File, ReadableStream, CustomEvent,
  eval: async (data, env) => {
    const parts = [];
    if (env.n) parts.push(`n: exportedVars.nFunction(${JSON.stringify(env.n)})`);
    if (env.sig) parts.push(`sig: exportedVars.sigFunction(${JSON.stringify(env.sig)})`);
    return new Function(`${data.output}\nreturn { ${parts.join(', ')} }`)();
  },
});

let player;
const told = (id, work) => work().then((value) => Phone.done(id, String(value)), (error) => Phone.failed(id, String(error)));

/** Takes in the player called [name]. Answers with its signature timestamp. */
globalThis.load = (id, name) =>
  told(id, async () => {
    player = await Player.create(undefined, Platform.shim.fetch, undefined, name);
    return player.signature_timestamp;
  });

/** The plain address of a format, whether it came with one or with a ciphered one. */
globalThis.address = (id, url, cipher) => told(id, async () => player.decipher(url || undefined, cipher || undefined));

/** What was read of the player, to be kept: reading it again takes a phone seconds. */
globalThis.keep = (id) => told(id, async () => JSON.stringify([player.player_id, player.signature_timestamp, { output: player.data.output }]));

/** Takes in what `keep` gave. Answers as `load` does. */
globalThis.restore = (id, kept) =>
  told(id, async () => {
    player = new Player(...JSON.parse(kept));
    return player.signature_timestamp;
  });
