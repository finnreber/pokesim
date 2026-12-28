import { describe, expect, it } from 'vitest'
import type { BattleEvent, Pokemon, Side } from './api'
import { applyEvent, type Field, pretty, readable, statusName } from './replay'

const mon = (species: string): Pokemon => ({
  dexNumber: 1, species, types: ['NORMAL'], gender: 'NONE', level: 50, currentHp: 100, maxHp: 100, status: 'NONE', fainted: false, stages: {}, confused: false,
  ability: { name: 'NONE', description: '' }, item: null, hidden: false, conditions: [], moves: null,
})
const field = (): Field => ({ P1: { active: 0, team: [mon('pikachu'), mon('mr-mime')], effects: [] }, P2: { active: 0, team: [mon('muk')], effects: [] }, weather: 'NONE' })
const ev = (type: string, side: Side | null, message = '', amount = 0): BattleEvent => ({ turn: 1, type, side, message, amount })

describe('applyEvent', () => {
  it('replays a switch, damage, status and a faint on the active Pokemon only', () => {
    const events = [
      ev('SWITCH', 'P1', '', 1), ev('DAMAGE', 'P1', '', 30), ev('STATUS_INFLICTED', 'P1', 'mr-mime was afflicted: BADLY_POISONED.'),
      ev('RESIDUAL_DAMAGE', 'P1', '', 6), ev('RECOIL', 'P2', '', 10), ev('FAINTED', 'P2'),
    ]
    const end = events.reduce(applyEvent, field())
    expect(end.P1.team[0].currentHp).toBe(100)
    expect(end.P1.team[1]).toMatchObject({ currentHp: 64, status: 'BADLY_POISONED', fainted: false })
    expect(end.P2.team[0]).toMatchObject({ currentHp: 0, fainted: true })
  })
  it('clears sleep on waking and ignores events without a side', () => {
    const asleep = applyEvent(field(), ev('STATUS_INFLICTED', 'P2', 'muk was afflicted: SLEEP.'))
    expect(asleep.P2.team[0].status).toBe('SLEEP')
    expect(applyEvent(asleep, ev('WOKE_UP', 'P2')).P2.team[0].status).toBe('NONE')
    expect(applyEvent(asleep, ev('TURN_START', null, '', 1))).toBe(asleep)
  })
})

it('replays stat changes, confusion and healing, and clears them on a switch', () => {
  const end = [
    ev('DAMAGE', 'P1', '', 50), ev('HEALED', 'P1', '', 20), ev('STAT_CHANGED', 'P1', "pikachu's Sp. Atk sharply rose!", 2),
    ev('STAT_CHANGED', 'P1', "pikachu's Sp. Atk fell!", -1), ev('CONFUSED', 'P1'), ev('CONFUSION_DAMAGE', 'P1', '', 10),
  ].reduce(applyEvent, field())
  expect(end.P1.team[0]).toMatchObject({ currentHp: 60, stages: { SP_ATTACK: 1 }, confused: true })
  expect(applyEvent(end, ev('SWITCH', 'P1', '', 1)).P1.team[0]).toMatchObject({ currentHp: 60, stages: {}, confused: false })
})

it('hides a Pokemon in the air until it attacks, is stopped, or leaves', () => {
  const up = applyEvent(field(), ev('CHARGING', 'P1', '', 1))
  expect(up.P1.team[0].hidden).toBe(true)
  for (const e of [ev('MOVE_USED', 'P1'), ev('CANT_MOVE', 'P1'), ev('SWITCH', 'P1', '', 1)]) expect(applyEvent(up, e).P1.team[0].hidden).toBe(false)
  expect(applyEvent(up, ev('MOVE_USED', 'P2')).P1.team[0].hidden).toBe(true)
  expect(applyEvent(field(), ev('CHARGING', 'P1')).P1.team[0].hidden).toBe(false)   // Solar Beam stays in place
})

it('replays weather, a substitute, Leech Seed and trapping', () => {
  expect(applyEvent(field(), ev('WEATHER', null, '', 1)).weather).toBe('RAIN')
  const made = [ev('SEEDED', 'P1'), ev('TRAPPED', 'P1'), ev('SUBSTITUTE_MADE', 'P1', '', 25), ev('SUBSTITUTE_HIT', 'P1', '', 20)].reduce(applyEvent, field())
  expect(made.P1.team[0]).toMatchObject({ currentHp: 75, conditions: ['SEEDED', 'SUBSTITUTE'] })
  expect(applyEvent(made, ev('SUBSTITUTE_BROKE', 'P1')).P1.team[0].conditions).toEqual(['SEEDED'])
  expect(applyEvent(made, ev('SWITCH', 'P1', '', 1)).P1.team[0].conditions).toEqual([])
  const trapped = applyEvent(field(), ev('TRAPPED', 'P1'))
  expect(applyEvent(trapped, ev('SWITCH', 'P2')).P1.team[0].conditions).toEqual([])   // the trapper left
  expect(applyEvent(trapped, ev('FREED', 'P1')).P1.team[0].conditions).toEqual([])
})

it('replays Transform, and gives the old look back when it leaves', () => {
  const start = field()
  start.P2.team[0] = { ...mon('muk'), dexNumber: 89, types: ['POISON'], stages: { ATTACK: 2 }, ability: { name: 'STENCH', description: '' } }
  const copy = applyEvent(start, ev('TRANSFORMED', 'P1'))
  expect(copy.P1.team[0]).toMatchObject({ species: 'pikachu', dexNumber: 89, types: ['POISON'], stages: { ATTACK: 2 }, ability: { name: 'STENCH' } })
  expect(applyEvent(copy, ev('SWITCH', 'P1', '', 1)).P1.team[0]).toMatchObject({ dexNumber: 1, types: ['NORMAL'], stages: {}, ability: { name: 'NONE' } })
})

it('replays marks, effects on a side, Haze and Baton Pass', () => {
  const marked = [ev('MARKED', 'P1', '', 1), ev('MARKED', 'P1', '', 6), ev('SIDE_MARKED', 'P1', '', 4), ev('STAT_CHANGED', 'P1', "pikachu's Attack rose!", 1)].reduce(applyEvent, field())
  expect(marked.P1.team[0].conditions).toEqual(['TAUNTED', 'CURSED'])
  expect(applyEvent(marked, ev('UNMARKED', 'P1', '', 1)).P1.team[0].conditions).toEqual(['CURSED'])
  const passed = applyEvent(marked, ev('SWITCH', 'P1', "P1's pikachu passed everything on to mr-mime!", 1))
  expect(passed.P1.team[1]).toMatchObject({ conditions: ['CURSED'], stages: { ATTACK: 1 } })
  expect(passed.P1.effects).toEqual(['SPIKES'])   // they stay for whoever comes in
  expect(applyEvent(passed, ev('SIDE_UNMARKED', 'P1', '', 4)).P1.effects).toEqual([])
  expect(applyEvent(marked, ev('STAGES_RESET', null)).P1.team[0].stages).toEqual({})
})

it('shows the disguise of Illusion to others, until it wears off', () => {
  const start = field()
  start.P1.team[1] = { ...mon('zoroark'), dexNumber: 571, types: ['DARK'] }
  start.P1.team.push({ ...mon('scizor'), dexNumber: 212, types: ['BUG', 'STEEL'] })
  const e = ev('SWITCH', 'P1', 'P1 withdrew pikachu and sent out scizor!', 1)
  const seen = applyEvent(start, e)
  expect(seen.P1.team[1]).toMatchObject({ species: 'scizor', dexNumber: 212, types: ['BUG', 'STEEL'] })
  const worn = ev('FORM_CHANGED', 'P1', 'The illusion wore off: it is zoroark!', 571)
  expect(applyEvent(seen, worn).P1.team[1]).toMatchObject({ species: 'zoroark', dexNumber: 571, types: ['DARK'], own: undefined })
  expect(readable(worn, seen, null)).toBe('The illusion wore off: it is Zoroark!')
  expect(applyEvent(start, { ...e, message: 'P1 withdrew scizor and sent out zoroark!' }).P1.team[1].species).toBe('zoroark')
  start.P1.team[1].moves = []   // the player's own
  expect(applyEvent(start, e).P1.team[1].species).toBe('zoroark')
})

it('replays a change of form, and effects on the whole field', () => {
  const zen = applyEvent(field(), ev('FORM_CHANGED', 'P1', 'pikachu changed form!', 10017))
  expect(zen.P1.team[0]).toMatchObject({ species: 'pikachu', dexNumber: 10017, types: ['FIRE', 'PSYCHIC'] })
  expect(applyEvent(zen, ev('FORM_CHANGED', 'P1', 'pikachu changed form!', 1)).P1.team[0]).toMatchObject({ dexNumber: 1, types: ['NORMAL'] })
  const room = applyEvent(field(), ev('SIDE_MARKED', 'P2', '', 9))
  expect([room.P1.effects, room.P2.effects]).toEqual([['TRICK_ROOM'], ['TRICK_ROOM']])
  expect(applyEvent(room, ev('SIDE_UNMARKED', 'P1', '', 9)).P2.effects).toEqual([])
  expect(applyEvent(field(), ev('TYPE_CHANGED', 'P1', 'pikachu became WATER/GROUND type!')).P1.team[0].types).toEqual(['WATER', 'GROUND'])
})

it('replays a type change', () => {
  const e = ev('TYPE_CHANGED', 'P1', 'pikachu became WATER type!')
  expect(applyEvent(field(), e).P1.team[0].types).toEqual(['WATER'])
  expect(readable(e, field(), 'P1')).toBe('Pikachu became Water type!')
})

describe('readable', () => {
  const read = (message: string, you: Side | null = 'P1') => readable(ev('X', 'P1', message), field(), you)
  it('speaks to the player', () => {
    expect(read("P1's mr-mime used quick-attack!")).toBe('Your Mr. Mime used Quick Attack!')
    expect(read("P1's mr-mime used quick-attack!", 'P2')).toBe("The opponent's Mr. Mime used Quick Attack!")
    expect(read('P1 withdrew pikachu and sent out mr-mime!')).toBe('You withdrew Pikachu and sent out Mr. Mime!')
    expect(read('P1 wins the battle!')).toBe('You win the battle!')
    expect(read('P2 forfeited. P1 wins the battle!')).toBe('The opponent forfeited. You win the battle!')
    expect(read('P1 forfeited. P2 wins the battle!')).toBe('You forfeited. The opponent wins the battle!')
    expect(read('muk was afflicted: PARALYSIS.')).toBe('Muk was paralyzed!')
  })
  it('handles names with digits and hyphens', () => {
    const f = { ...field(), P1: { active: 0, team: [mon('porygon2'), mon('ho-oh')], effects: [] } }
    expect(readable(ev('X', 'P1', 'P1 withdrew porygon2 and sent out ho-oh!'), f, 'P1')).toBe('You withdrew Porygon2 and sent out Ho-Oh!')
  })
  it('writes sides in lower case inside a sentence', () => {
    expect(readable(ev('SIDE_MARKED', 'P1', "Reflect protects P1's team!"), field(), 'P1')).toBe('Reflect protects your team!')
    expect(readable(ev('SIDE_MARKED', 'P2', "Spikes were scattered around P2's team!", 4), field(), 'P1')).toBe("Spikes were scattered around the opponent's team!")
  })
  it('names abilities', () => {
    expect(read("P2's muk's Sticky Hold!")).toBe("The opponent's Muk's Sticky Hold!")
  })
  it('names items', () => {
    expect(read("P2's muk's Oran Berry!")).toBe("The opponent's Muk's Oran Berry!")
    expect(read("P1's pikachu took muk's Sitrus Berry!")).toBe("Your Pikachu took Muk's Sitrus Berry!")
  })
  it('names the sides when watching', () => {
    expect(read("P2's muk is fast asleep.", null)).toBe("Blue's Muk is fast asleep.")
  })
})

it('keeps the Poison type and the poisoned status apart', () =>
  expect([pretty('karate-chop'), pretty('nidoran-f'), pretty('POISON'), statusName('POISON')]).toEqual(['Karate Chop', 'Nidoran♀', 'Poison', 'poisoned']))

it('uses player names in a shared replay, even odd ones', () => {
  const players = { P1: 'pikachu', P2: 'p1' }
  expect(readable(ev('MOVE_USED', 'P1', "P1's pikachu used quick-attack!"), field(), null, players)).toBe("pikachu's Pikachu used Quick Attack!")
  expect(readable(ev('BATTLE_END', null, 'P2 wins!'), field(), null, players)).toBe('p1 wins!')
})
