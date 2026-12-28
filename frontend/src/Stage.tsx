import { useEffect, useRef, useState } from 'react'
import type { BattleEvent, Pokemon, Side, SideEffect } from './api'
import { createEffects, type Effects, PALETTE } from './effects'
import { applyEvent, delay, type Field, pretty, readable, sentence, STATS, statusName } from './replay'
import { changeSound, type Effect, playCast, playEffect, soundSettings } from './sound'
import { allMoves, Sprite, TypeTag, typeColor } from './ui'

/** The event being shown. `next` is the type of the one after it, because a miss or a charging turn looks different. */
export type Current = BattleEvent & { id: number; next?: string }

/** What is on screen, and the ability to play events onto it one at a time. */
export function useStage(you: Side | null) {
  const [field, setField] = useState<Field | null>(null)
  const [log, setLog] = useState<{ turn: number; text: string }[]>([])
  const [current, setCurrent] = useState<Current | null>(null)
  const [playing, setPlaying] = useState(false)
  const run = useRef(0)
  const shown = useRef(0)
  const wake = useRef<(() => void) | null>(null)
  const fast = useRef(false)
  useEffect(() => () => { run.current++ }, [])

  /** Resolves to false if another run (or leaving the page) interrupted it. */
  const play = async (from: Field, events: BattleEvent[], players?: Record<Side, string>) => {
    const mine = ++run.current
    wake.current?.()
    fast.current = false
    setPlaying(true)
    let now = from
    for (const [i, e] of events.entries()) {
      now = applyEvent(now, e)
      setField(now)
      setCurrent({ ...e, id: ++shown.current, next: events[i + 1]?.type })
      const text = readable(e, now, you, players)
      if (e.type !== 'TURN_START') setLog((l) => [...l, { turn: e.turn, text }])
      const ms = delay(e)
      if (ms && !fast.current) {
        await new Promise<void>((done) => { const t = setTimeout(done, ms); wake.current = () => { clearTimeout(t); done() } })
      }
      if (run.current !== mine) return false
    }
    setCurrent(null)
    setPlaying(false)
    return true
  }
  const skip = () => { fast.current = true; wake.current?.() }
  const show = (next: Field) => setField(next)
  return { field, log, current, playing, play, skip, show, setLog }
}

function Plate({ p, name, showHp, effects }: { p: Pokemon; name: string; showHp: boolean; effects: SideEffect[] }) {
  const percent = Math.ceil((100 * p.currentHp) / p.maxHp)
  const changes = Object.entries(p.stages).filter(([, stage]) => stage !== 0)
  return (
    <div className="plate">
      <div className="plate-owner"><span>{name}</span>{p.ability.name !== 'NONE' && <span title={p.ability.description}>{pretty(p.ability.name)}</span>}</div>
      <div className="plate-name"><strong>{pretty(p.species)}{p.gender !== 'NONE' && <span className="gender" role="img" aria-label={p.gender.toLowerCase()} data-gender={p.gender}>{p.gender === 'MALE' ? '♂' : '♀'}</span>}</strong> <span>Lv {p.level}</span></div>
      {p.item && <div className="plate-item" title={p.item.description}>Holding {pretty(p.item.name)}</div>}
      <div className="hp" role="meter" aria-label={`${pretty(p.species)} HP`} aria-valuemin={0} aria-valuemax={100} aria-valuenow={percent}
        data-level={percent > 50 ? 'high' : percent > 20 ? 'mid' : 'low'}>
        <i style={{ width: `${percent}%` }} />
      </div>
      <div className="plate-foot">
        <span>{p.types.map((t) => <TypeTag key={t} type={t} />)}</span>
        {p.status !== 'NONE' && <span className="status">{statusName(p.status)}</span>}
        {p.confused && <span className="status">confused</span>}
        {p.conditions.map((c) => <span key={c} className="status">{pretty(c).toLowerCase()}</span>)}
        <span className="num">{showHp ? `${p.currentHp} / ${p.maxHp}` : `${percent}%`}</span>
      </div>
      {effects.length > 0 && <div className="plate-item">{effects.map(pretty).join(', ')}</div>}
      {changes.length > 0 && (
        <ul className="stages" aria-label="Stat changes">
          {changes.map(([stat, stage]) => <li key={stat} data-down={stage < 0 || undefined}>{sentence(STATS[stat])} {stage > 0 ? `+${stage}` : `−${-stage}`}</li>)}
        </ul>
      )}
    </div>
  )
}

const Party = ({ team, label }: { team: Pokemon[]; label: string }) => (
  <div className="party" role="img" aria-label={`${label}: ${team.filter((p) => !p.fainted).length} of ${team.length} left`}>
    {team.map((p, i) => <i key={i} data-out={p.fainted || undefined} />)}
  </div>
)

type Props = { field: Field; near: Side; nearName: string; farName: string; current: Current | null; message: string; note?: string | null; weatherTurns?: number
  versus?: boolean; ending?: 'YOU' | 'OPPONENT' | 'DRAW' | null; silent?: boolean }

const HITS = ['DAMAGE', 'SUBSTITUTE_HIT', 'CONFUSION_DAMAGE', 'RECOIL', 'RESIDUAL_DAMAGE']
const CALLOUTS: Record<string, string> = {
  SUPER_EFFECTIVE: 'Super effective!', NOT_VERY_EFFECTIVE: 'Not very effective', CRITICAL_HIT: 'Critical hit!', MISSED: 'Missed!', NO_EFFECT: 'No effect',
}
const callout = (e: BattleEvent) => (e.type === 'MULTI_HIT' && e.amount > 1 ? `${e.amount} hits!` : CALLOUTS[e.type])
const WEATHER_TYPE: Record<string, string> = { RAIN: 'WATER', SUN: 'FIRE', SANDSTORM: 'ROCK', HAIL: 'ICE' }
/** Damage at the end of a turn takes the color of what causes it. */
const residualType = (message: string) =>
  /BURN/.test(message) ? 'FIRE' : /POISON/.test(message) ? 'POISON' : /Leech/.test(message) ? 'GRASS' : /hail/.test(message) ? 'ICE' : /sandstorm/.test(message) ? 'ROCK' : 'NORMAL'

/** Draws and sounds each event as it is shown. */
function useEffects(current: Current | null, field: Field, near: Side, silent: boolean, ending: Props['ending']) {
  const root = useRef<HTMLElement>(null)
  const canvas = useRef<HTMLCanvasElement>(null)
  const effects = useRef<Effects | null>(null)
  const moves = useRef(new Map<string, { type: string; category: string; power: number }>())
  const attackType = useRef('NORMAL')

  useEffect(() => {
    allMoves().then((all) => { for (const m of all) moves.current.set(m.name, m) }, () => { /* attacks then look like Normal ones */ })
    if (!matchMedia('(prefers-reduced-motion: reduce)').matches) effects.current = createEffects(canvas.current!)
    return () => effects.current?.stop()
  }, [])

  const moveOf = (e: BattleEvent) => moves.current.get(/ used (.+)!$/.exec(e.message)?.[1] ?? '') ?? { type: 'NORMAL', category: 'PHYSICAL', power: 1 }
  const at = (side: Side) => {
    const box = canvas.current!.getBoundingClientRect(), mon = root.current!.querySelector(`.${side === near ? 'near' : 'far'} .mon`)!.getBoundingClientRect()
    return { x: mon.left - box.left + mon.width / 2, y: mon.top - box.top + mon.height * 0.55 }
  }

  useEffect(() => {
    if (!current) return
    const fx = effects.current, e = current
    const sound = (name: Effect) => { if (!silent) playEffect(name) }
    const cast = (type: string) => { if (!silent) playCast(type) }
    if (e.type === 'WEATHER') { if (field.weather !== 'NONE') cast(WEATHER_TYPE[field.weather]); return }
    if (!e.side) return
    const here = at(e.side), p = field[e.side].team[field[e.side].active]
    switch (e.type) {
      case 'MOVE_USED': {
        const move = moveOf(e)
        attackType.current = move.type
        cast(move.type)
        if (!move.power || e.next === 'CHARGING' || e.next === 'FAILED') fx?.aura(PALETTE[move.type], here, true)
        else fx?.attack(move.type, move.category === 'PHYSICAL', here, at(e.side === 'P1' ? 'P2' : 'P1'))
        break
      }
      case 'DAMAGE': case 'SUBSTITUTE_HIT': {
        const strong = e.amount >= p.maxHp * 0.3 || e.next === 'SUPER_EFFECTIVE' || e.next === 'CRITICAL_HIT'
        sound(strong ? 'bigHit' : 'hit')
        fx?.impact(attackType.current, here, strong)
        break
      }
      case 'RESIDUAL_DAMAGE': case 'RECOIL': case 'CONFUSION_DAMAGE': sound('hurt'); fx?.impact(residualType(e.message), here, false); break
      case 'HEALED': sound('heal'); fx?.aura(['#ffffff', '#8ff0a8', '#3ecf6c'], here, true); break
      case 'STAT_CHANGED': sound(e.amount > 0 ? 'up' : 'down'); fx?.aura(e.amount > 0 ? ['#fff2a8', '#ffb53e'] : ['#9ab4ff', '#4a63c8'], here, e.amount > 0); break
      case 'STATUS_INFLICTED': case 'CONFUSED': case 'SEEDED': case 'TRAPPED': case 'MARKED': sound('status'); fx?.aura(PALETTE.POISON, here, false); break
      case 'PROTECTED': case 'SUBSTITUTE_MADE': case 'SIDE_MARKED': sound('guard'); fx?.shield(here); break
      case 'MISSED': case 'NO_EFFECT': case 'FAILED': sound('miss'); break
      case 'FAINTED': sound('faint'); break
      case 'SWITCH': case 'TRANSFORMED': case 'FORM_CHANGED': sound('enter'); fx?.enter(p.types[0], here); break
      case 'ABILITY': case 'ITEM': sound('select'); break
    }
  }, [current])
  useEffect(() => { if (ending === 'YOU') effects.current?.confetti() }, [ending])
  /** Physical attackers leap at the target; everyone else stays where they are. */
  const act = (e: Current) => (e.type !== 'MOVE_USED' ? undefined : moveOf(e).category === 'PHYSICAL' && moveOf(e).power && e.next !== 'CHARGING' && e.next !== 'FAILED' ? 'attack' : 'cast')
  return { root, canvas, act }
}

export function SoundControls() {
  const [sound, setSound] = useState(soundSettings)
  const change = (patch: Partial<typeof sound>) => { changeSound(patch); setSound(soundSettings()) }
  return (
    <div className="sound" role="group" aria-label="Sound">
      <button className="toggle" aria-pressed={sound.music} onClick={() => change({ music: !sound.music })}>Music {sound.music ? 'on' : 'off'}</button>
      <button className="toggle" aria-pressed={sound.effects} onClick={() => change({ effects: !sound.effects })}>Effects {sound.effects ? 'on' : 'off'}</button>
      <label>Volume <input type="range" min={0} max={1} step={0.05} value={sound.volume} onChange={(e) => change({ volume: Number(e.target.value) })} /></label>
    </div>
  )
}

/** The battle scene. Its two halves take the type colors of the Pokemon standing on them. */
export function Stage({ field, near, nearName, farName, current, message, note, weatherTurns, versus, ending = null, silent = false }: Props) {
  const { root, canvas, act } = useEffects(current, field, near, silent, ending)
  const far = near === 'P1' ? 'P2' : 'P1'
  const half = (side: Side, name: string, back: boolean) => {
    const { active, team } = field[side]
    const p = team[active]
    const mine = current?.side === side ? current : null
    const hit = !!mine && HITS.includes(mine.type)
    const number = mine && (hit ? `−${mine.amount}` : mine.type === 'HEALED' ? `+${mine.amount}` : '')
    return (
      <div className={`half ${back ? 'near' : 'far'}`} style={typeColor(p.types[0])}>
        <div key={`${active}`} className="mon" data-act={mine ? act(mine) : undefined} data-hit={hit || undefined} data-fainted={p.fainted || undefined} data-hidden={p.hidden || undefined}>
          <Sprite dex={p.dexNumber} name={p.species} back={back} type={p.types[0]} />
          {number && <b key={mine.id} className="pop" data-good={mine.type === 'HEALED' || undefined} aria-hidden="true">{number}</b>}
          {mine && callout(mine) && <b key={`c${mine.id}`} className="callout" data-kind={mine.type} aria-hidden="true">{callout(mine)}</b>}
        </div>
        <div className="info">
          <Plate p={p} name={name} showHp={back} effects={field[side].effects} />
          <Party team={team} label={name} />
          {!back && note && <blockquote className="says">{note}</blockquote>}
        </div>
      </div>
    )
  }
  return (
    <section ref={root} className="stage" aria-label="Battle" data-shake={current && ['DAMAGE', 'SUBSTITUTE_HIT'].includes(current.type) ? current.id % 2 : undefined}
      data-night={field.weather === 'RAIN' || undefined}>
      {half(far, farName, false)}
      {half(near, nearName, true)}
      {field.weather !== 'NONE' && <div className="weather" data-weather={field.weather} aria-hidden="true" />}
      <canvas ref={canvas} aria-hidden="true" />
      {versus && (
        <div className="versus" aria-hidden="true">
          <div style={typeColor(field[far].team[field[far].active].types[0])}><strong>{farName}</strong></div>
          <div style={typeColor(field[near].team[field[near].active].types[0])}><strong>{nearName}</strong></div>
          <b>VS</b>
        </div>
      )}
      {ending && <div className="ending" data-won={ending === 'YOU' || undefined} aria-hidden="true"><strong>{{ YOU: 'You win!', OPPONENT: 'Defeated', DRAW: 'Draw' }[ending]}</strong></div>}
      <div className="message">
        <p aria-live="polite">{message}</p>
        {field.weather !== 'NONE' && <span>{pretty(field.weather)}{weatherTurns ? `, ${weatherTurns} ${weatherTurns === 1 ? 'turn' : 'turns'} left` : ''}</span>}
      </div>
    </section>
  )
}

export function Log({ log }: { log: { turn: number; text: string }[] }) {
  const box = useRef<HTMLOListElement>(null)
  useEffect(() => { box.current?.scrollTo(0, box.current.scrollHeight) }, [log.length])
  return (
    <section className="log">
      <h2>Battle log</h2>
      {log.length === 0 && <p className="hint">Moves show up here as they happen.</p>}
      <ol ref={box} tabIndex={0} aria-label="Battle log">
        {log.map((l, i) => (
          <li key={i}>{(i === 0 || log[i - 1].turn !== l.turn) && l.turn > 0 && <b>Turn {l.turn}</b>}{l.text}</li>
        ))}
      </ol>
    </section>
  )
}
