import { it, expect } from 'vitest';
import { hardwareOutputs } from './externalPlayer';
it('selects ALSA playback hardware, excluding capture and onboard', () => {
  const rows = '00-00: Onboard : PCH : playback 1\n02-01: USB Audio : USB Audio : playback 1\n03-00: USB Mic : USB : capture 1';
  expect(hardwareOutputs(false, rows).map(d => d.id)).toEqual(['alsa/hw:2,1']);
});
it('keeps CoreAudio UIDs and excludes wireless and built-in endpoints', () => {
  expect(hardwareOutputs(true, "'coreaudio/USB:1' (My DAC)\n'coreaudio/BuiltIn' (Built-in)\n'coreaudio/Bluetooth' (DAC)").map(d => d.id)).toEqual(['coreaudio/USB:1']);
});
