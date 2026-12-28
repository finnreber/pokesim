import type { Battle, BattleEvent, Condition, FieldEffect, Mark, Pokemon, Side, SideEffect, Weather } from './api'

export type Field = Record<Side, { active: number; team: Pokemon[]; effects: SideEffect[] }> & { weather: Weather }

/** In the order of the engine's Weather: a WEATHER event carries the position. */
const WEATHERS: Weather[] = ['NONE', 'RAIN', 'SUN', 'SANDSTORM', 'HAIL']

/** In the order of the engine's Mark and SideMark, which MARKED and SIDE_MARKED events point into. */
const MARKS: Mark[] = ['INFATUATED', 'TAUNTED', 'ENCORED', 'DISABLED', 'TORMENTED', 'DROWSY', 'CURSED', 'NIGHTMARE', 'PERISHING', 'INGRAINED', 'FOCUSED', 'IDENTIFIED',
  'EMBARGOED', 'HEAL_BLOCKED', 'AQUA_RING', 'LEVITATING', 'TELEKINESIS', 'GROUNDED', 'MIRACLE_EYE']
const FIELD_EFFECTS: FieldEffect[] = ['TRICK_ROOM', 'GRAVITY', 'MAGIC_ROOM', 'WONDER_ROOM']
const SIDE_EFFECTS: SideEffect[] = ['REFLECT', 'LIGHT_SCREEN', 'SAFEGUARD', 'MIST', 'SPIKES', 'TOXIC_SPIKES', 'STEALTH_ROCK', 'TAILWIND', 'LUCKY_CHANT', ...FIELD_EFFECTS]
/** What Baton Pass hands over. */
const PASSED: Condition[] = ['SUBSTITUTE', 'SEEDED', 'CURSED', 'PERISHING', 'INGRAINED', 'FOCUSED', 'EMBARGOED', 'HEAL_BLOCKED', 'AQUA_RING', 'LEVITATING', 'TELEKINESIS']
/** What a FORM_CHANGED event can turn a Pokemon into, by its number. */
const FORM_TYPES: Record<number, string[]> = {
  492: ['GRASS'], 555: ['FIRE'], 10017: ['FIRE', 'PSYCHIC'], 570: ['DARK'], 571: ['DARK'], 648: ['NORMAL', 'PSYCHIC'], 10018: ['NORMAL', 'FIGHTING'],
}

/** Same names as the engine's Stat labels, because the log only has the words. */
export const STATS: Record<string, string> = {
  ATTACK: 'Attack', DEFENSE: 'Defense', SP_ATTACK: 'Sp. Atk', SP_DEFENSE: 'Sp. Def', SPEED: 'Speed',
  ACCURACY: 'accuracy', EVASION: 'evasiveness',
}

const looks = ({ species, gender, dexNumber, types, ability }: Pokemon) => ({ species, gender, dexNumber, types, ability })

/** With Illusion the log names another team member than the one coming in. A player's own Pokemon (with moves) is shown as it is. */
const disguise = (team: Pokemon[], incoming: number, message: string) => {
  const named = (message.match(/[a-z][a-z0-9-]*/g) ?? []).reverse().map((word) => team.find((p) => p.species === word)).find(Boolean)
  return !named || team[incoming].moves || named.species === team[incoming].species ? {} : { ...looks(named), own: looks(team[incoming]) }
}

const without = (p: Pokemon, ...gone: Condition[]) => p.conditions.filter((c) => !gone.includes(c))

/** Applies one logged event to what is on screen, so HP and status change in step with the messages. */
export function applyEvent(field: Field, e: BattleEvent): Field {
  if (e.type === 'WEATHER') return { ...field, weather: WEATHERS[e.amount] ?? 'NONE' }
  if (e.type === 'STAGES_RESET') {
    const calm = (s: Side) => ({ ...field[s], team: field[s].team.map((p) => ({ ...p, stages: {} })) })
    return { ...field, P1: calm('P1'), P2: calm('P2') }
  }
  if (!e.side) return field
  const side = field[e.side]
  if (e.type === 'SIDE_MARKED' || e.type === 'SIDE_UNMARKED') {
    const effect = SIDE_EFFECTS[e.amount]
    const changed = (s: Side) => {
      const others = field[s].effects.filter((x) => x !== effect)
      return { ...field[s], effects: e.type === 'SIDE_MARKED' ? [...others, effect] : others }
    }
    return FIELD_EFFECTS.includes(effect as FieldEffect) ? { ...field, P1: changed('P1'), P2: changed('P2') } : { ...field, [e.side]: changed(e.side) }
  }
  const other = e.side === 'P1' ? 'P2' : 'P1'
  if (e.type === 'SWITCH') {   // what a Pokemon brought on itself, or did to its opponent, ends when it leaves
    const out = side.team[side.active], passed = e.message.includes('passed everything on')
    const team = side.team.map((p) => ({ ...p, ...p.own, own: undefined, stages: {}, confused: false, hidden: false, conditions: [] as Condition[] }))
    team[e.amount] = { ...team[e.amount], ...disguise(team, e.amount, e.message) }
    if (passed) team[e.amount] = { ...team[e.amount], stages: out.stages, confused: out.confused, conditions: out.conditions.filter((c) => PASSED.includes(c)) }
    const freed = field[other].team.map((p) => ({ ...p, conditions: without(p, 'TRAPPED', 'INFATUATED') }))
    return { ...field, [other]: { ...field[other], team: freed }, [e.side]: { ...side, active: e.amount, team } }
  }

  const foe = field[other].team[field[other].active]
  const change = (p: Pokemon): Partial<Pokemon> => {
    switch (e.type) {
      case 'DAMAGE': case 'RESIDUAL_DAMAGE': case 'RECOIL': case 'CONFUSION_DAMAGE': return { currentHp: Math.max(0, p.currentHp - e.amount) }
      case 'SUBSTITUTE_MADE': return { currentHp: Math.max(0, p.currentHp - e.amount), conditions: [...without(p, 'TRAPPED'), 'SUBSTITUTE'] }
      case 'SUBSTITUTE_BROKE': return { conditions: without(p, 'SUBSTITUTE') }
      case 'SEEDED': return { conditions: [...without(p, 'SEEDED'), 'SEEDED'] }
      case 'TYPE_CHANGED': return { types: /became ([\w/]+) type/.exec(e.message)?.[1].split('/') ?? p.types, own: p.own ?? looks(p) }
      case 'TRAPPED': return { conditions: [...without(p, 'TRAPPED'), 'TRAPPED'] }
      case 'FREED': return { conditions: e.amount ? without(p, 'TRAPPED', 'SEEDED') : without(p, 'TRAPPED') }
      case 'MARKED': return { conditions: [...without(p, MARKS[e.amount]), MARKS[e.amount]] }
      case 'UNMARKED': return { conditions: without(p, MARKS[e.amount]) }
      case 'TRANSFORMED': return { own: p.own ?? looks(p), dexNumber: foe.dexNumber, types: foe.types, ability: foe.ability, stages: foe.stages }
      case 'FORM_CHANGED': {
        if (p.own?.dexNumber === e.amount) return { ...p.own, own: undefined }
        return { species: / it is ([\w-]+)!$/.exec(e.message)?.[1] ?? p.species, dexNumber: e.amount, types: FORM_TYPES[e.amount] ?? p.types, own: p.own ?? looks(p) }
      }
      case 'STAGES_COPIED': return { stages: foe.stages }
      case 'HEALED': return { currentHp: Math.min(p.maxHp, p.currentHp + e.amount) }
      case 'STAT_CHANGED': {
        const label = /'s (.+?)( sharply)? (rose|fell)!$/.exec(e.message)?.[1]
        const stat = Object.keys(STATS).find((s) => STATS[s] === label)
        return stat ? { stages: { ...p.stages, [stat]: (p.stages[stat] ?? 0) + e.amount } } : {}
      }
      case 'CHARGING': return { hidden: e.amount === 1 }
      case 'MOVE_USED': case 'CANT_MOVE': return { hidden: false }
      case 'CONFUSED': return { confused: true }
      case 'CONFUSION_ENDED': return { confused: false }
      case 'STATUS_INFLICTED': return { status: /afflicted: (\w+)/.exec(e.message)?.[1] ?? p.status }
      case 'WOKE_UP': case 'THAWED': case 'STATUS_CURED': return { status: 'NONE' }
      case 'FAINTED': return { currentHp: 0, fainted: true, hidden: false }
      default: return {}
    }
  }
  return { ...field, [e.side]: { ...side, team: side.team.map((p, i) => (i === side.active ? { ...p, ...change(p) } : p)) } }
}

export function fieldOf(b: Battle): Field {
  const you = { active: b.you.activeIndex, team: b.you.team, effects: b.you.effects }
  const foe = { active: b.opponent!.activeIndex, team: b.opponent!.team, effects: b.opponent!.effects }
  return b.youAre === 'P1' ? { P1: you, P2: foe, weather: b.weather } : { P1: foe, P2: you, weather: b.weather }
}

const SPECIAL: Record<string, string> = {
  'nidoran-f': 'Nidoran♀', 'nidoran-m': 'Nidoran♂', 'mr-mime': 'Mr. Mime', farfetchd: "Farfetch'd", 'ho-oh': 'Ho-Oh', 'mime-jr': 'Mime Jr.', 'porygon-z': 'Porygon-Z',
  KINGS_ROCK: "King's Rock",
}
const STATUS: Record<string, string> = {
  BADLY_POISONED: 'badly poisoned', BURN: 'burned', POISON: 'poisoned', PARALYSIS: 'paralyzed', SLEEP: 'asleep', FREEZE: 'frozen',
}
export const statusName = (status: string) => STATUS[status] ?? ''
/** "karate-chop" -> "Karate Chop". */
export const pretty = (name: string) =>
  SPECIAL[name] ?? name.toLowerCase().split(/[-_ ]/).map((w) => w.charAt(0).toUpperCase() + w.slice(1)).join(' ')

export const sentence = (text: string) => text.charAt(0).toUpperCase() + text.slice(1)

/** The engine logs "P1's pikachu used quick-attack!"; players should read "Your Pikachu used Quick Attack!". */
export function readable(e: BattleEvent, field: Field, you: Side | null, players: Record<Side, string> = { P1: 'Red', P2: 'Blue' }): string {
  let text = e.message
  const names = new Set([...field.P1.team, ...field.P2.team].map((p) => p.species))
  text = text.replace(/[a-z][a-z0-9-]*[a-z0-9]/g, (word) => (names.has(word) ? pretty(word) : word))
  text = text.replace(/ used (.+)!$/, (_, move) => ` used ${pretty(move)}!`)
  text = text.replace(/ was afflicted: (\w+)\.$/, (_, s) => (s === 'SLEEP' ? ' fell asleep!' : ` was ${statusName(s)}!`))
  text = text.replace(/hurt by its (\w+)!/, (_, s) => `hurt by its ${s === 'BURN' ? 'burn' : 'poison'}!`)
  text = text.replace(/ became ([\w/]+) type!$/, (_, types) => ` became ${types.split('/').map(pretty).join('/')} type!`)
  text = text.replace(/ it is ([\w-]+)!$/, (_, name) => ` it is ${pretty(name)}!`)
  if (!you) return text.replace(/\bP[12]\b/g, (side) => players[side as Side])
  const foe = you === 'P1' ? 'P2' : 'P1'
  return text
    .replaceAll(` ${you}'s`, ' your').replaceAll(` ${foe}'s`, " the opponent's")
    .replaceAll(`${you}'s`, 'Your').replaceAll(`${foe}'s`, "The opponent's")
    .replaceAll(`${you} wins`, 'You win').replaceAll(you, 'You')
    .replaceAll(`. ${foe}`, '. The opponent').replaceAll(foe, 'The opponent')
}

export const delay = (e: BattleEvent) =>
  ({ TURN_START: 0, MOVE_USED: 850, DAMAGE: 900, CONFUSION_DAMAGE: 900, SUBSTITUTE_HIT: 900, FAINTED: 1000, SWITCH: 900, BATTLE_END: 0 })[e.type] ?? 650
