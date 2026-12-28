import { spawn, spawnSync, type ChildProcess } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import { createInterface } from 'node:readline';
import type { Duplex } from 'node:stream';
import type { NativeWasapiModule, ExclusiveState, ExclusiveOutputDevice } from './exclusiveAudio';

export function hardwareOutputs(mac: boolean, listing: string): ExclusiveOutputDevice[] {
  const devices: ExclusiveOutputDevice[] = [];
  for (const row of listing.split('\n')) {
    const found = mac ? row.match(/^\s*'(coreaudio\/[^']+)'\s+\((.+)\)/)
      : row.match(/^([0-9]+)-([0-9]+):\s*(.+?)\s*:\s*.*playback [1-9]/);
    if (!found) continue;
    const id = mac ? found[1] : 'alsa/hw:' + Number(found[1]) + ',' + Number(found[2]);
    const name = mac ? found[2] : found[3];
    if (!id || !name) continue;
    if (!/usb|dac|thunderbolt/i.test(id + ' ' + name) || /bluetooth|built.in|airplay/i.test(id + name)) continue;
    devices.push({id, name, kind:'external', enumerator: mac ? 'CoreAudio' : 'ALSA',
      isDefault:false, isExternal:true, defaultSampleRateHz:0, defaultBitDepth:0, defaultChannels:0});
  }
  return devices;
}

export function externalPlayer(platform: string, empty: ExclusiveState): NativeWasapiModule | null {
  const mac = platform === 'darwin';
  const exe = (mac ? ['/opt/homebrew/bin/mpv','/usr/local/bin/mpv','/Applications/mpv.app/Contents/MacOS/mpv'] : ['/usr/bin/mpv','/usr/local/bin/mpv']).find(p => existsSync(p));
  if (!exe) return null;
  const listDevices = () => {
    try {
      return hardwareOutputs(mac, mac ? spawnSync(exe,['--no-config','--audio-device=help'],{encoding:'utf8',timeout:1800}).stdout :
        readFileSync('/proc/asound/pcm','utf8'));
    } catch { return []; }
  };
  let state = {...empty};
  let current: ChildProcess | undefined;
  let send: (...cmd: unknown[]) => void = () => {};
  function stop() {
    const old = current;
    current = undefined;
    send = () => {};
    old?.kill();
    state = {...empty};
  }
  return {
    listDevices, stop, async stopAsync() { stop(); },
    getState: () => ({...state}),
    pause: () => send('set_property','pause',true),
    resume: () => send('set_property','pause',false),
    seek: sec => send('seek',sec,'absolute+exact'),
    start: () => ({ok:false,error:'Use asynchronous playback',state:{...empty}}),
    async startAsync(opts) {
      stop();
      const device = listDevices().find(d => d.id === opts.deviceId);
      const source = opts.bytes ? '-' : opts.path;
      if (!device || !source || !(source === '-' || source.startsWith('/') || /^http:\/\/127\.0\.0\.1:\d+\//.test(source)))
        return {ok:false,error:'Unsupported input or disconnected DAC',state:{...empty}};
      return new Promise(resolve => {
        const child = spawn(exe, ['--no-config','--no-video','--no-terminal','--no-ytdl','--load-scripts=no',
          '--input-ipc-client=fd://3','--audio-device='+device.id,'--audio-exclusive=yes','--audio-fallback-to-null=no',
          '--start='+Math.max(0,opts.startSec || 0), '--pause='+(opts.paused ? 'yes':'no'),'--',source],
          {stdio:['pipe','ignore','ignore','pipe']});
        current = child;
        const ipc = child.stdio[3] as Duplex;
        let ready = false;
        const timeout = setTimeout(() => fail('DAC did not open'),10000);
        function fail(error:string) {
          clearTimeout(timeout);
          if (current === child) {
            state = {...state,active:false,deviceLost:!state.ended,error};
            child.kill();
          }
          if (!ready) resolve({ok:false,error,state:{...empty,error}});
        }
        child.on('error',e => fail(e.message));
        child.on('close',() => fail(state.ended ? '' : 'Output closed'));
        if (!ipc) return fail('No audio control channel');
        ipc.on('error',() => fail('Audio control channel closed'));
        child.stdin?.on('error',() => {});
        child.stdin?.end(opts.bytes);
        send = (...command) => { if (ipc.writable) ipc.write(JSON.stringify({command})+'\n'); };
        createInterface({input:ipc}).on('line',line => {
          if (current !== child) return;
          let msg;
          try { msg = JSON.parse(line); } catch { return; }
          if (msg.event === 'end-file') {
            if (msg.reason === 'eof') state.ended = true;
            else fail('Unsupported format or output lost');
          }
          if (msg.event !== 'property-change' || msg.data == null) return;
          switch (msg.name) {
            case 'time-pos': state.currentTimeSec = msg.data; break;
            case 'duration': state.durationSec = msg.data; break;
            case 'pause': state.paused = msg.data; state.clockFlowing = !msg.data; break;
            case 'audio-params': state.sourceSampleRateHz = msg.data.samplerate; state.sourceChannels = msg.data['channel-count']; break;
            case 'audio-out-params':
              state.outputSampleRateHz = msg.data.samplerate;
              if (!ready && state.outputSampleRateHz > 0) {
                clearTimeout(timeout);
                ready = true;
                state = {...state,active:true,deviceId:device.id,deviceName:device.name};
                resolve({ok:true,error:'',state:{...state}});
              }
          }
        });
        ['time-pos','duration','pause','audio-params','audio-out-params'].forEach((name,k) => send('observe_property',k+1,name));
      });
    }
  };
}
