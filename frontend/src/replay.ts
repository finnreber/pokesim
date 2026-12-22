import type { Battle, BattleEvent, Pokemon, Side } from './api'

export type Field = Record<Side, { active: number; team: Pokemon[] }>

/** Applies one logged event to what is on screen, so HP and status change in step with the messages. */
export function applyEvent(field: Field, e: BattleEvent): Field {
  if (!e.side) return field
  const side = field[e.side]
  if (e.type === 'SWITCH') return { ...field, [e.side]: { ...side, active: e.amount } }

  const change = (p: Pokemon): Partial<Pokemon> => {
    switch (e.type) {
      case 'DAMAGE': case 'RESIDUAL_DAMAGE': case 'RECOIL': return { currentHp: Math.max(0, p.currentHp - e.amount) }
      case 'STATUS_INFLICTED': return { status: /afflicted: (\w+)/.exec(e.message)?.[1] ?? p.status }
      case 'WOKE_UP': case 'THAWED': return { status: 'NONE' }
      case 'FAINTED': return { currentHp: 0, fainted: true }
      default: return {}
    }
  }
  return { ...field, [e.side]: { ...side, team: side.team.map((p, i) => (i === side.active ? { ...p, ...change(p) } : p)) } }
}

export function fieldOf(b: Battle): Field {
  const you = { active: b.you.activeIndex, team: b.you.team }
  const foe = { active: b.opponent!.activeIndex, team: b.opponent!.team }
  return b.youAre === 'P1' ? { P1: you, P2: foe } : { P1: foe, P2: you }
}

const SPECIAL: Record<string, string> = {
  'nidoran-f': 'Nidoran♀', 'nidoran-m': 'Nidoran♂', 'mr-mime': 'Mr. Mime', farfetchd: "Farfetch'd",
}
const STATUS: Record<string, string> = {
  BADLY_POISONED: 'badly poisoned', BURN: 'burned', POISON: 'poisoned', PARALYSIS: 'paralyzed', SLEEP: 'asleep', FREEZE: 'frozen',
}
export const statusName = (status: string) => STATUS[status] ?? ''
/** "karate-chop" -> "Karate Chop". */
export const pretty = (name: string) =>
  SPECIAL[name] ?? name.toLowerCase().split(/[-_ ]/).map((w) => w.charAt(0).toUpperCase() + w.slice(1)).join(' ')

/** The engine logs "P1's pikachu used quick-attack!"; players should read "Your Pikachu used Quick Attack!". */
export function readable(e: BattleEvent, field: Field, you: Side | null): string {
  let text = e.message
  const names = new Set([...field.P1.team, ...field.P2.team].map((p) => p.species))
  text = text.replace(/[a-z][a-z-]*[a-z]/g, (word) => (names.has(word) ? pretty(word) : word))
  text = text.replace(/ used (.+)!$/, (_, move) => ` used ${pretty(move)}!`)
  text = text.replace(/ was afflicted: (\w+)\.$/, (_, s) => (s === 'SLEEP' ? ' fell asleep!' : ` was ${statusName(s)}!`))
  text = text.replace(/hurt by its (\w+)!/, (_, s) => `hurt by its ${s === 'BURN' ? 'burn' : 'poison'}!`)
  if (!you) return text.replace(/\bP1\b/g, 'Red').replace(/\bP2\b/g, 'Blue')
  const foe = you === 'P1' ? 'P2' : 'P1'
  return text
    .replaceAll(`${you}'s`, 'Your').replaceAll(`${foe}'s`, "The opponent's")
    .replaceAll(`${you} wins`, 'You win').replaceAll(you, 'You')
    .replaceAll(`. ${foe}`, '. The opponent').replaceAll(foe, 'The opponent')
}

export const delay = (e: BattleEvent) =>
  ({ TURN_START: 0, DAMAGE: 900, FAINTED: 1000, SWITCH: 900, BATTLE_END: 0 })[e.type] ?? 650
