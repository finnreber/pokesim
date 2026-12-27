/**
 * Battle music and sound effects, made with Web Audio while playing: no audio files, and nothing borrowed from the real games.
 * The sound is that of an old console: two pulse waves, a triangle for the bass, and noise for the drums.
 */

// ---------------------------------------------------------------- the song

/** "E5:3 R:1" is an E for three sixteenths, then a rest. Every bar has 16. */
type Bar = { melody: string; chord: string; fill?: boolean }
const bar = (chord: string, melody: string, fill = false): Bar => ({ chord, melody, fill })

const INTRO = [
  bar('Em', 'E4:1 R:1 E4:1 R:1 G4:2 E4:2 B4:1 R:1 B4:1 R:1 D5:2 B4:2'),
  bar('B', 'B4:2 D#5:2 F#5:2 D#5:2 B5:4 F#5:2 B5:2', true),
]
const VERSE = [
  bar('Em', 'E5:3 B4:1 E5:2 G5:2 F#5:3 E5:1 D5:2 B4:2'),
  bar('Em', 'E5:6 R:2 B4:2 D5:2 E5:2 G5:2'),
  bar('C', 'E5:3 C5:1 E5:2 G5:2 A5:4 G5:2 E5:2'),
  bar('D', 'F#5:3 D5:1 F#5:2 A5:2 B5:4 A5:2 F#5:2'),
  bar('Em', 'G5:3 E5:1 G5:2 B5:2 E6:4 D6:2 B5:2'),
  bar('G', 'D6:3 B5:1 G5:2 B5:2 D6:4 B5:2 G5:2'),
  bar('C', 'C6:3 G5:1 E5:2 G5:2 C6:2 B5:2 A5:2 G5:2'),
  bar('B', 'F#5:4 D#5:2 F#5:2 B5:6 R:2', true),
]
const CHORUS = [
  bar('C', 'G5:6 E5:2 G5:4 C6:4'),
  bar('D', 'A5:6 F#5:2 A5:4 D6:4'),
  bar('G', 'B5:6 G5:2 B5:4 D6:4'),
  bar('Em', 'E6:8 D6:4 B5:4'),
  bar('Am', 'C6:6 A5:2 C6:4 E6:4'),
  bar('D', 'D6:6 A5:2 F#5:4 A5:4'),
  bar('C', 'G5:4 A5:4 B5:4 C6:4'),
  bar('B', 'B5:6 A5:2 F#5:4 D#5:4', true),
]
const BRIDGE = [
  bar('Em', 'E5:2 R:1 E5:1 G5:2 E5:2 A5:2 E5:2 A#5:2 B5:2'),
  bar('C', 'C5:2 R:1 C5:1 E5:2 C5:2 F#5:2 C5:2 G5:2 E5:2'),
  bar('Em', 'E5:2 R:1 E5:1 G5:2 E5:2 A5:2 E5:2 A#5:2 B5:2'),
  bar('B', 'B4:2 D#5:2 F#5:2 A5:2 B5:2 D#6:2 F#6:4', true),
]
export const SONG = { intro: INTRO, loop: [...VERSE, ...CHORUS, ...VERSE, ...BRIDGE] }

const CHORDS: Record<string, [root: string, notes: string[]]> = {
  Em: ['E2', ['E4', 'G4', 'B4']], C: ['C2', ['E4', 'G4', 'C5']], D: ['D2', ['F#4', 'A4', 'D5']], G: ['G2', ['G4', 'B4', 'D5']],
  Am: ['A2', ['E4', 'A4', 'C5']], B: ['B1', ['D#4', 'F#4', 'B4']],
}
const NAMES = ['C', 'C#', 'D', 'D#', 'E', 'F', 'F#', 'G', 'G#', 'A', 'A#', 'B']
export const frequency = (note: string) => 440 * 2 ** ((NAMES.indexOf(note.slice(0, -1)) - 9) / 12 + Number(note.slice(-1)) - 4)
export const notesOf = (melody: string) => melody.split(' ').map((n) => { const [note, steps] = n.split(':'); return { note, steps: Number(steps) } })

// ---------------------------------------------------------------- instruments

type Ctx = BaseAudioContext
const cache = new WeakMap<Ctx, { pulse: PeriodicWave; noise: AudioBuffer }>()
function tools(ctx: Ctx) {
  let t = cache.get(ctx)
  if (!t) {
    // A pulse that is high a quarter of the time, as a sum of sines.
    const n = 24, real = new Float32Array(n), imag = new Float32Array(n)
    for (let i = 1; i < n; i++) real[i] = (2 / (i * Math.PI)) * Math.sin(i * Math.PI * 0.25)
    const noise = ctx.createBuffer(1, ctx.sampleRate, ctx.sampleRate)
    const data = noise.getChannelData(0)
    for (let i = 0; i < data.length; i++) data[i] = Math.random() * 2 - 1
    t = { pulse: ctx.createPeriodicWave(real, imag), noise }
    cache.set(ctx, t)
  }
  return t
}

type Tone = { at: number; from: number; to?: number; for: number; gain: number; wave?: OscillatorType | 'pulse'; vibrato?: boolean }
function tone(ctx: Ctx, out: AudioNode, t: Tone) {
  const osc = ctx.createOscillator(), amp = ctx.createGain()
  if (!t.wave || t.wave === 'pulse') osc.setPeriodicWave(tools(ctx).pulse)
  else osc.type = t.wave
  osc.frequency.setValueAtTime(t.from, t.at)
  if (t.to) osc.frequency.exponentialRampToValueAtTime(t.to, t.at + t.for)
  if (t.vibrato) {
    const lfo = ctx.createOscillator(), depth = ctx.createGain()
    lfo.frequency.value = 6
    depth.gain.setValueAtTime(0, t.at)
    depth.gain.linearRampToValueAtTime(t.from * 0.008, t.at + t.for)
    lfo.connect(depth).connect(osc.frequency)
    lfo.start(t.at)
    lfo.stop(t.at + t.for)
  }
  amp.gain.setValueAtTime(0, t.at)
  amp.gain.linearRampToValueAtTime(t.gain, t.at + 0.004)
  amp.gain.setTargetAtTime(t.gain * 0.55, t.at + 0.01, 0.08)
  amp.gain.setTargetAtTime(0, t.at + t.for * 0.85, 0.015)
  osc.connect(amp).connect(out)
  osc.start(t.at)
  osc.stop(t.at + t.for + 0.08)
}

type Hiss = { at: number; for: number; gain: number; type?: BiquadFilterType; from: number; to?: number; q?: number }
function hiss(ctx: Ctx, out: AudioNode, h: Hiss) {
  const src = ctx.createBufferSource(), filter = ctx.createBiquadFilter(), amp = ctx.createGain()
  src.buffer = tools(ctx).noise
  src.loop = true
  filter.type = h.type ?? 'bandpass'
  filter.Q.value = h.q ?? 0.8
  filter.frequency.setValueAtTime(h.from, h.at)
  if (h.to) filter.frequency.exponentialRampToValueAtTime(h.to, h.at + h.for)
  amp.gain.setValueAtTime(h.gain, h.at)
  amp.gain.exponentialRampToValueAtTime(0.001, h.at + h.for)
  src.connect(filter).connect(amp).connect(out)
  src.start(h.at, Math.random() * 0.5)
  src.stop(h.at + h.for)
}

const kick = (ctx: Ctx, out: AudioNode, at: number) => tone(ctx, out, { at, from: 150, to: 42, for: 0.12, gain: 0.55, wave: 'sine' })
const snare = (ctx: Ctx, out: AudioNode, at: number, gain = 0.24) => {
  hiss(ctx, out, { at, for: 0.13, gain, type: 'highpass', from: 1400 })
  tone(ctx, out, { at, from: 230, to: 130, for: 0.07, gain: gain * 0.7, wave: 'triangle' })
}

/** Plays one bar at `at`. `step` is the length of a sixteenth. */
export function playBar(ctx: Ctx, out: AudioNode, { melody, chord, fill }: Bar, at: number, step: number) {
  let s = 0
  for (const { note, steps } of notesOf(melody)) {
    if (note !== 'R') {
      const f = frequency(note), time = at + s * step, len = steps * step
      tone(ctx, out, { at: time, from: f, for: len * 0.92, gain: 0.15, vibrato: steps >= 4 })
      tone(ctx, out, { at: time + step * 3, from: f, for: len * 0.6, gain: 0.035 })   // an echo
    }
    s += steps
  }
  const [root, notes] = CHORDS[chord]
  const bass = frequency(root)
  for (let i = 0; i < 16; i++) {
    const time = at + i * step
    tone(ctx, out, { at: time, from: frequency(notes[[0, 1, 2, 1][i % 4]]), for: step * 0.7, gain: 0.04, wave: 'square' })
    if (i % 2 === 0) tone(ctx, out, { at: time, from: bass * (i % 8 === 6 ? 2 : 1) * (i % 8 === 4 ? 1.5 : 1), for: step * 1.7, gain: 0.34, wave: 'triangle' })
    if ([0, 6, 8, 11].includes(i)) kick(ctx, out, time)
    if (i === 4 || i === 12) snare(ctx, out, time)
    if (fill && i > 12) snare(ctx, out, time, 0.13 + (i - 12) * 0.03)
    if (i % 2 === 0) hiss(ctx, out, { at: time, for: i % 4 === 2 ? 0.06 : 0.025, gain: 0.09, type: 'highpass', from: 7000 })
  }
}

// ---------------------------------------------------------------- effects

/** How an attack of each type sounds: where its noise starts and ends, and a tone under it. */
const CAST: Record<string, { noise: [number, number]; tone?: [number, number, OscillatorType] }> = {
  NORMAL: { noise: [900, 2600] }, FIGHTING: { noise: [500, 1800] }, FLYING: { noise: [1200, 5000] },
  FIRE: { noise: [400, 1800], tone: [90, 160, 'sawtooth'] }, WATER: { noise: [600, 1400], tone: [300, 900, 'sine'] },
  GRASS: { noise: [2500, 5500], tone: [500, 700, 'triangle'] }, ELECTRIC: { noise: [5000, 2500], tone: [1400, 180, 'sawtooth'] },
  ICE: { noise: [6000, 9000], tone: [1900, 2600, 'sine'] }, POISON: { noise: [350, 800], tone: [180, 420, 'sine'] },
  GROUND: { noise: [90, 220], tone: [60, 38, 'triangle'] }, ROCK: { noise: [200, 500], tone: [90, 50, 'square'] },
  PSYCHIC: { noise: [1800, 3500], tone: [440, 1320, 'sine'] }, BUG: { noise: [3000, 4500], tone: [210, 260, 'sawtooth'] },
  GHOST: { noise: [300, 900], tone: [520, 130, 'sine'] }, DRAGON: { noise: [250, 1400], tone: [110, 330, 'sawtooth'] },
  DARK: { noise: [700, 200], tone: [260, 70, 'sawtooth'] }, STEEL: { noise: [4500, 7000], tone: [1250, 1180, 'square'] },
}

type Play = (ctx: Ctx, out: AudioNode, at: number) => void
const run = (notes: string, step: number, gain = 0.14, wave: OscillatorType | 'pulse' = 'pulse'): Play => (ctx, out, at) => {
  let s = 0
  for (const { note, steps } of notesOf(notes)) {
    if (note !== 'R') tone(ctx, out, { at: at + s * step, from: frequency(note), for: steps * step * 0.95, gain, wave, vibrato: steps > 5 })
    s += steps
  }
}
const bigHit: Play = (ctx, out, at) => {
  hiss(ctx, out, { at, for: 0.34, gain: 0.75, from: 1800, to: 160 })
  tone(ctx, out, { at, from: 320, to: 45, for: 0.28, gain: 0.45, wave: 'square' })
  tone(ctx, out, { at: at + 0.05, from: 900, to: 200, for: 0.16, gain: 0.12 })
}
export const EFFECTS = {
  select: run('E6:1 B6:1', 0.035, 0.16),
  enter: (ctx, out, at) => { tone(ctx, out, { at, from: 300, to: 1200, for: 0.16, gain: 0.22 }); hiss(ctx, out, { at, for: 0.2, gain: 0.12, from: 1500, to: 6000 }) },
  hit: (ctx, out, at) => { hiss(ctx, out, { at, for: 0.16, gain: 0.5, from: 1100, to: 300 }); tone(ctx, out, { at, from: 220, to: 70, for: 0.13, gain: 0.32, wave: 'square' }) },
  bigHit,
  hurt: (ctx, out, at) => tone(ctx, out, { at, from: 340, to: 140, for: 0.16, gain: 0.3, wave: 'square' }),
  miss: (ctx, out, at) => hiss(ctx, out, { at, for: 0.22, gain: 0.5, from: 3000, to: 700 }),
  up: run('C5:1 E5:1 G5:1 C6:2', 0.05, 0.22),
  down: run('C5:1 G#4:1 E4:1 C4:2', 0.06, 0.22),
  heal: run('G5:1 B5:1 D6:1 G6:3', 0.06, 0.3, 'triangle'),
  status: run('D#5:1 R:1 D#5:1 A4:3', 0.05, 0.22),
  guard: (ctx, out, at) => { tone(ctx, out, { at, from: 1500, for: 0.25, gain: 0.16, wave: 'square' }); tone(ctx, out, { at, from: 2250, for: 0.3, gain: 0.14, wave: 'sine' }) },
  faint: (ctx, out, at) => { tone(ctx, out, { at, from: 520, to: 55, for: 0.6, gain: 0.38 }); hiss(ctx, out, { at: at + 0.5, for: 0.2, gain: 0.4, from: 300, to: 90 }) },
  versus: (ctx, out, at) => { hiss(ctx, out, { at, for: 0.5, gain: 0.25, from: 300, to: 5000 }); bigHit(ctx, out, at + 0.45) },
  win: run('E5:2 E5:1 E5:1 G5:2 A5:2 B5:4 G5:2 B5:2 E6:10', 0.085, 0.34),
  lose: run('B4:3 A4:3 G4:3 F#4:3 E4:10', 0.12, 0.4, 'triangle'),
} satisfies Record<string, Play>
export type Effect = keyof typeof EFFECTS

const cast = (type: string): Play => (ctx, out, at) => {
  const c = CAST[type] ?? CAST.NORMAL
  hiss(ctx, out, { at, for: 0.42, gain: 0.3, from: c.noise[0], to: c.noise[1], q: 1.4 })
  if (c.tone) tone(ctx, out, { at, from: c.tone[0], to: c.tone[1], for: 0.38, gain: 0.2, wave: c.tone[2] })
}

// ---------------------------------------------------------------- the player's settings and the live output

export type Settings = { music: boolean; effects: boolean; volume: number }
const KEY = 'pokesim-sound'
const stored = (): Settings => {
  const fallback = { music: true, effects: true, volume: 0.6 }
  try { return { ...fallback, ...JSON.parse(localStorage.getItem(KEY) ?? '{}') } } catch { return fallback }
}
let settings = stored()
export const soundSettings = () => settings

const MUSIC = 0.28   // well below the effects, which must stay easy to hear
let live: { ctx: AudioContext; master: GainNode; music: GainNode; effects: GainNode } | null = null
function output() {
  if (live) return live
  const ctx = new AudioContext(), master = ctx.createGain(), music = ctx.createGain(), effects = ctx.createGain(), limit = ctx.createDynamicsCompressor()
  music.connect(master)
  effects.connect(master)
  master.connect(limit).connect(ctx.destination)
  live = { ctx, master, music, effects }
  apply()
  // Browsers keep sound off until the first click or key press, for example after a reload.
  const wake = () => { if (!document.hidden) ctx.resume() }
  addEventListener('pointerdown', wake)
  addEventListener('keydown', wake)
  document.addEventListener('visibilitychange', () => { if (document.hidden) ctx.suspend(); else ctx.resume() })
  return live
}
function apply() {
  if (!live) return
  live.master.gain.value = settings.volume ** 2   // closer to how loudness is heard
  live.music.gain.cancelScheduledValues(0)
  live.music.gain.value = settings.music ? MUSIC : 0
  live.effects.gain.value = settings.effects ? 0.9 : 0
}
export function changeSound(patch: Partial<Settings>) {
  settings = { ...settings, ...patch }
  try { localStorage.setItem(KEY, JSON.stringify(settings)) } catch { /* private mode: lasts until the page closes */ }
  apply()
}

function now(play: Play) {
  if (!settings.effects) return
  const { ctx, effects, music } = output()
  if (ctx.state !== 'running') return
  play(ctx, effects, ctx.currentTime + 0.01)
  if (!settings.music) return
  music.gain.cancelScheduledValues(0)   // the music steps back while something happens
  music.gain.setTargetAtTime(MUSIC * 0.3, ctx.currentTime, 0.03)
  music.gain.setTargetAtTime(MUSIC, ctx.currentTime + 0.7, 0.3)
}
export const playEffect = (name: Effect) => now(EFFECTS[name])
export const playCast = (type: string) => now(cast(type))

let tense = false
/** Speeds the music up while your Pokemon is in danger. */
export const setTension = (on: boolean) => { tense = on }

/** Starts the battle music and returns a function that ends it. */
export function startMusic(): () => void {
  const { ctx, music } = output()
  const out = ctx.createGain()
  out.connect(music)
  ctx.resume()
  let next = 0, at = 0
  const tick = () => {
    if (ctx.state !== 'running') return
    if (at < ctx.currentTime) at = ctx.currentTime + 0.05
    while (at < ctx.currentTime + 0.5) {   // written half a second ahead, so a busy page does not make it stutter
      const step = 60 / (tense ? 178 : 160) / 4
      playBar(ctx, out, next < SONG.intro.length ? SONG.intro[next] : SONG.loop[(next - SONG.intro.length) % SONG.loop.length], at, step)
      at += 16 * step
      next++
    }
  }
  tick()
  const timer = setInterval(tick, 100)
  return () => {
    clearInterval(timer)
    out.gain.setTargetAtTime(0, ctx.currentTime, 0.12)
    setTimeout(() => out.disconnect(), 1000)
  }
}
