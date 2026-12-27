import { expect, it } from 'vitest'
import { frequency, notesOf } from './sound'

it('tunes A4 to 440 Hz, and an octave doubles it', () => {
  expect([frequency('A4'), frequency('A5')]).toEqual([440, 880])
  expect(frequency('E4')).toBeCloseTo(329.63, 1)
  expect(notesOf('E5:3 R:1')).toEqual([{ note: 'E5', steps: 3 }, { note: 'R', steps: 1 }])
})
