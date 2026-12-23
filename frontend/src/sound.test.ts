import { expect, it } from 'vitest'
import { frequency, notesOf, SONG } from './sound'

it('fills every bar with exactly 16 sixteenths of notes that exist', () => {
  const bars = [...SONG.intro, ...SONG.loop]
  expect(bars.length).toBe(30)
  for (const { melody } of bars) {
    expect(notesOf(melody).reduce((sum, n) => sum + n.steps, 0), melody).toBe(16)
    for (const { note } of notesOf(melody)) if (note !== 'R') expect(frequency(note), note).toBeGreaterThan(60)
  }
})

it('tunes A4 to 440 Hz, and an octave doubles it', () => {
  expect([frequency('A4'), frequency('A5')]).toEqual([440, 880])
  expect(frequency('E4')).toBeCloseTo(329.63, 1)
})
