import { useEffect, useRef, useState } from 'react'
import type { BattleEvent, Pokemon, Side } from './api'
import { applyEvent, delay, type Field, pretty, readable, sentence, STATS, statusName } from './replay'
import { Sprite, TypeTag, typeColor } from './ui'

/** What is on screen, and the ability to play events onto it one at a time. */
export function useStage(you: Side | null) {
  const [field, setField] = useState<Field | null>(null)
  const [log, setLog] = useState<{ turn: number; text: string }[]>([])
  const [current, setCurrent] = useState<BattleEvent | null>(null)
  const [playing, setPlaying] = useState(false)
  const run = useRef(0)
  const wake = useRef<(() => void) | null>(null)
  const fast = useRef(false)
  useEffect(() => () => { run.current++ }, [])

  /** Resolves to false if another run (or leaving the page) interrupted it. */
  const play = async (from: Field, events: BattleEvent[]) => {
    const mine = ++run.current
    wake.current?.()
    fast.current = false
    setPlaying(true)
    let now = from
    for (const e of events) {
      now = applyEvent(now, e)
      setField(now)
      setCurrent(e)
      const text = readable(e, now, you)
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

function Plate({ p, name, showHp }: { p: Pokemon; name: string; showHp: boolean }) {
  const percent = Math.ceil((100 * p.currentHp) / p.maxHp)
  const changes = Object.entries(p.stages).filter(([, stage]) => stage !== 0)
  return (
    <div className="plate">
      <div className="plate-owner"><span>{name}</span>{p.ability.name !== 'NONE' && <span title={p.ability.description}>{pretty(p.ability.name)}</span>}</div>
      <div className="plate-name"><strong>{pretty(p.species)}</strong> <span>Lv {p.level}</span></div>
      {p.item && <div className="plate-item" title={p.item.description}>Holding {pretty(p.item.name)}</div>}
      <div className="hp" role="meter" aria-label={`${pretty(p.species)} HP`} aria-valuemin={0} aria-valuemax={100} aria-valuenow={percent}
        data-level={percent > 50 ? 'high' : percent > 20 ? 'mid' : 'low'}>
        <i style={{ width: `${percent}%` }} />
      </div>
      <div className="plate-foot">
        <span>{p.types.map((t) => <TypeTag key={t} type={t} />)}</span>
        {p.status !== 'NONE' && <span className="status">{statusName(p.status)}</span>}
        {p.confused && <span className="status">confused</span>}
        {p.conditions.map((c) => <span key={c} className="status">{c.toLowerCase()}</span>)}
        <span className="num">{showHp ? `${p.currentHp} / ${p.maxHp}` : `${percent}%`}</span>
      </div>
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

type Props = { field: Field; near: Side; nearName: string; farName: string; current: BattleEvent | null; message: string; note?: string | null; weatherTurns?: number }

/** The battle scene. Its two halves take the type colors of the Pokemon standing on them. */
export function Stage({ field, near, nearName, farName, current, message, note, weatherTurns }: Props) {
  const far = near === 'P1' ? 'P2' : 'P1'
  const half = (side: Side, name: string, back: boolean) => {
    const { active, team } = field[side]
    const p = team[active]
    const hit = (current?.type === 'DAMAGE' || current?.type === 'CONFUSION_DAMAGE' || current?.type === 'SUBSTITUTE_HIT') && current.side === side
    return (
      <div className={`half ${back ? 'near' : 'far'}`} style={typeColor(p.types[0])}>
        <div key={`${active}`} className="mon" data-hit={hit || undefined} data-fainted={p.fainted || undefined} data-hidden={p.hidden || undefined}>
          <Sprite dex={p.dexNumber} name={p.species} back={back} />
        </div>
        <div className="info">
          <Plate p={p} name={name} showHp={back} />
          <Party team={team} label={name} />
          {!back && note && <blockquote className="says">{note}</blockquote>}
        </div>
      </div>
    )
  }
  return (
    <section className="stage" aria-label="Battle">
      {half(far, farName, false)}
      {half(near, nearName, true)}
      {field.weather !== 'NONE' && <div className="weather" data-weather={field.weather} aria-hidden="true" />}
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
