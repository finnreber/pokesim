export type Side = 'P1' | 'P2'
export type Ability = { name: string; description: string }
export type Item = Ability & { kind: 'BERRY' | 'TYPE_BOOST' | 'GEM' | 'OTHER' }
export type Species = { dexNumber: number; name: string; types: string[]; abilities: Ability[] }
export type BaseStats = { hp: number; attack: number; defense: number; spAttack: number; spDefense: number; speed: number }
export type SpeciesDetail = Species & { baseStats: BaseStats }
export type Move = {
  id: number; name: string; type: string; category: string; power: number; accuracy: number | null
  pp: number; priority: number; ailment: string; ailmentChance: number; recoilDivisor: number; description: string
}
export type Team = {
  id: string; name: string
  members: { dexNumber: number; species: string; ability: string; item: string; moves: { id: number; name: string }[] }[]
}
export type Pokemon = {
  dexNumber: number; species: string; types: string[]; gender: 'MALE' | 'FEMALE' | 'NONE'; level: number; currentHp: number; maxHp: number
  status: string; fainted: boolean; stages: Record<string, number>; confused: boolean; ability: Ability
  item: Item | null; hidden: boolean; conditions: Condition[]
  /** What it is behind Transform, Illusion or another form, only while events are being shown. */
  own?: Pick<Pokemon, 'species' | 'gender' | 'dexNumber' | 'types' | 'ability'>
  moves: { name: string; type: string; category: string | null; power: number; pp: number; maxPp: number; description: string }[] | null
}
export type Condition = 'SUBSTITUTE' | 'SEEDED' | 'TRAPPED' | Mark
export type Mark = 'INFATUATED' | 'TAUNTED' | 'ENCORED' | 'DISABLED' | 'TORMENTED' | 'DROWSY' | 'CURSED' | 'NIGHTMARE' | 'PERISHING' | 'INGRAINED' | 'FOCUSED' | 'IDENTIFIED'
  | 'EMBARGOED' | 'HEAL_BLOCKED' | 'AQUA_RING' | 'LEVITATING' | 'TELEKINESIS' | 'GROUNDED' | 'MIRACLE_EYE'
/** On one player's half of the field, whoever stands there. */
export type SideEffect = 'REFLECT' | 'LIGHT_SCREEN' | 'SAFEGUARD' | 'MIST' | 'SPIKES' | 'TOXIC_SPIKES' | 'STEALTH_ROCK' | 'TAILWIND' | 'LUCKY_CHANT' | FieldEffect
/** These cover both halves. */
export type FieldEffect = 'TRICK_ROOM' | 'GRAVITY' | 'MAGIC_ROOM' | 'WONDER_ROOM'
export type Weather = 'NONE' | 'RAIN' | 'SUN' | 'SANDSTORM' | 'HAIL'
export type SideView = { username: string; activeIndex: number; effects: SideEffect[]; team: Pokemon[] }
export type Battle = {
  id: string; phase: 'WAITING_FOR_OPPONENT' | 'AWAITING_ACTIONS' | 'AWAITING_REPLACEMENT' | 'FINISHED'
  turn: number; youAre: Side; awaitingYourAction: boolean; winner: 'YOU' | 'OPPONENT' | 'DRAW' | null
  usableMoves: number[]; moveLock: 'CHARGING' | 'RECHARGING' | 'CHOICE' | 'ENCORE' | null
  weather: Weather; weatherTurns: number
  trapped: boolean; you: SideView; opponent: SideView | null; ratingChange: number | null; ai: { comment: string | null; source: 'LLM' | 'RULES' | null } | null
}
export type BattleEvent = { turn: number; type: string; side: Side | null; message: string; amount: number }
export type BattleSummary = { id: string; phase: Battle['phase']; opponent: string | null; awaitingYourAction: boolean; updatedAt: string }
export type Lobby = { id: string; host: string; createdAt: string }
export type Simulation = {
  seed: number; turns: number; winner: Side | 'DRAW' | 'UNDECIDED'; p1: Pokemon[]; p2: Pokemon[]; events: BattleEvent[]
}
export type Replay = { turns: number; winner: Side | 'DRAW'; p1: SideView; p2: SideView; events: BattleEvent[] }
export type PlayerRating = { rank: number | null; username: string; rating: number; wins: number; losses: number; draws: number }
export type Page<T> = { items: T[]; totalItems: number; totalPages: number }

export class ApiError extends Error {
  constructor(readonly status: number, message: string) { super(message) }
}

// sessionStorage, not localStorage: each tab can be a different player.
const KEY = 'pokesim-session'
export type Session = { username: string; token: string }
export const loadSession = (): Session | null => JSON.parse(sessionStorage.getItem(KEY) ?? 'null')
export const saveSession = (s: Session | null) => {
  if (s) sessionStorage.setItem(KEY, JSON.stringify(s))
  else sessionStorage.removeItem(KEY)
  dispatchEvent(new Event('session'))
}

export async function api<T>(path: string, method = 'GET', body?: unknown): Promise<T> {
  const session = loadSession()
  let res: Response
  try {
    res = await fetch('/api/v1' + path, {
      method,
      headers: {
        ...(body !== undefined && { 'Content-Type': 'application/json' }),
        ...(session && { Authorization: `Bearer ${session.token}` }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    })
  } catch {
    throw new ApiError(0, 'Cannot reach the server. Check that it is running, then try again.')
  }
  if (res.ok) return res.status === 204 ? (undefined as T) : res.json()
  if (res.status === 401 && session) {
    saveSession(null)
    throw new ApiError(401, 'Your session ended. Log in again.')
  }
  const problem = await res.json().catch(() => ({}))
  const details = problem.errors ? Object.entries(problem.errors).map(([k, v]) => (Array.isArray(problem.errors) ? v : `${k} ${v}`)) : []
  throw new ApiError(res.status, details.length ? details.join('. ') : (problem.detail ?? `Request failed (${res.status})`))
}

/** Every page of a list endpoint. */
export async function all<T>(path: string): Promise<T[]> {
  const items: T[] = []
  for (let page = 0; ; page++) {
    const res = await api<Page<T>>(`${path}?size=100&page=${page}`)
    items.push(...res.items)
    if (page + 1 >= res.totalPages) return items
  }
}

/**
 * Calls onChange whenever the server says this battle changed. Without a connection (or if a message gets lost) it falls
 * back to asking: every 3 seconds while disconnected, every 30 while connected. Returns a function that stops it.
 */
export function watchBattle(battleId: string, onChange: () => void): () => void {
  let socket: WebSocket | null = null
  let live = false
  let ticks = 0
  const connect = () => {
    const mine = new WebSocket(`${location.origin.replace(/^http/, 'ws')}/api/v1/live`)
    socket = mine
    mine.onopen = () => mine.send(JSON.stringify({ token: loadSession()?.token, battleId }))
    mine.onmessage = () => { live = true; onChange() }
    mine.onclose = () => { if (socket === mine) { socket = null; live = false } }
  }
  connect()
  const timer = setInterval(() => {
    ticks++
    if (!live || ticks % 10 === 0) onChange()
    if (!socket && ticks % 5 === 0) connect()
    if (live && ticks % 8 === 0) socket?.send('.')   // keeps proxies from closing a quiet connection
  }, 3000)
  return () => { clearInterval(timer); const last = socket; socket = null; last?.close() }
}

/** Events from position `seen` onwards (the server pages them 200 at a time). */
export async function eventsSince(battleId: string, seen: number): Promise<BattleEvent[]> {
  const items: BattleEvent[] = []
  for (;;) {
    const at = seen + items.length
    const res = await api<Page<BattleEvent>>(`/battles/${battleId}/events?size=200&page=${Math.floor(at / 200)}`)
    items.push(...res.items.slice(at % 200))
    if (seen + items.length >= res.totalItems) return items
  }
}
