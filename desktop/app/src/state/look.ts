import { create } from 'zustand';

/** How the full-screen player looks, and Ambient Mode. */
interface Look {
  /** The cover edge to edge, melting into the moving colours behind it. */
  fullCover: boolean;
  setFullCover: (on: boolean) => void;
  /** Ambient Mode is on the screen. */
  ambient: boolean;
  setAmbient: (on: boolean) => void;
  /** Minutes without a touch, with music playing in the full-screen player, before Ambient Mode starts by itself. 0 is never. */
  ambientAfter: number;
  setAmbientAfter: (minutes: number) => void;
  /** The sound around the cover, the beat and the sung words in Ambient Mode. Off, it is a still clock. */
  ambientMotion: boolean;
  setAmbientMotion: (on: boolean) => void;
}

const COVER_KEY = 'appy:full-cover';
const AFTER_KEY = 'appy:ambient-after';
const MOTION_KEY = 'appy:ambient-motion';
const after = Number(localStorage.getItem(AFTER_KEY));

export const useLook = create<Look>()((set) => ({
  fullCover: localStorage.getItem(COVER_KEY) !== '0',
  setFullCover: (fullCover) => {
    localStorage.setItem(COVER_KEY, fullCover ? '1' : '0');
    set({ fullCover });
  },
  ambient: false,
  setAmbient: (ambient) => set({ ambient }),
  ambientAfter: Number.isFinite(after) && after > 0 ? after : 0,
  setAmbientAfter: (ambientAfter) => {
    localStorage.setItem(AFTER_KEY, String(ambientAfter));
    set({ ambientAfter });
  },
  ambientMotion: localStorage.getItem(MOTION_KEY) !== '0',
  setAmbientMotion: (ambientMotion) => {
    localStorage.setItem(MOTION_KEY, ambientMotion ? '1' : '0');
    set({ ambientMotion });
  },
}));
