import { useEffect, useRef, useState } from 'react'
import { api, ApiError, type Battle, type BattleEvent, eventsSince, watchBattle } from '../api'
import { type Field, fieldOf, pretty, readable, sentence } from '../replay'
import { playEffect, setTension, startMusic } from '../sound'
import { Log, SoundControls, Stage, useStage } from '../Stage'
import { ErrorText, Sprite, typeColor } from '../ui'

const LOCKS = {
  CHARGING: (name: string, move: string) => `${name} is in the middle of ${move}. Choose it again to attack.`,
  RECHARGING: (name: string, move: string) => `${name} must rest after ${move}. Choose it to pass this turn.`,
  ENCORE: (name: string, move: string) => `${name} got an encore and can only use ${move} for now.`,
  CHOICE: (name: string, move: string) => `Choice Band: ${name} can only use ${move} until it switches out.`,
}

/** The server sends 1 for moves whose power depends on the situation. */
const power = (n: number) => (n > 1 ? ` power ${n}` : '')

/** Makes the finished battle public, then shows and copies its link. */
function ShareReplay({ id }: { id: string }) {
  const [state, setState] = useState<{ link?: string; copied?: boolean; error?: string }>({})
  const share = async () => {
    try {
      await api(`/battles/${id}/share`, 'POST')
      const link = `${location.origin}/#/replay/${id}`
      setState({ link, copied: await navigator.clipboard.writeText(link).then(() => true, () => false) })
    } catch (e) { setState({ error: (e as Error).message }) }
  }
  if (!state.link) return <><button className="second" onClick={share}>Share replay</button><ErrorText>{state.error}</ErrorText></>
  return (
    <p>{state.copied ? 'Link copied. ' : 'Copy this link: '}Anyone who has it can watch this battle.<br /><a href={state.link}>{state.link}</a></p>
  )
}

type ActionResult = { battle: Battle; events: BattleEvent[] }

export function BattlePage({ id }: { id: string }) {
  const [battle, setBattle] = useState<Battle | null>(null)
  const [error, setError] = useState('')
  const [sending, setSending] = useState(false)
  const [versus, setVersus] = useState(false)
  const [ending, setEnding] = useState<Battle['winner']>(null)
  const stage = useStage(battle?.youAre ?? null)
  const seen = useRef(0)
  const missed = useRef(false) // something changed while busy
  const busy = useRef(false)   // sending or animating: the poller must not interfere
  const epoch = useRef(0)      // changes with every send and update, so an answer to an older poll can be recognised

  /** Animates whatever is new, then shows the server's state, which is always the truth. */
  const advance = async (next: Battle, events: BattleEvent[]) => {
    epoch.current++
    seen.current += events.length
    if (!stage.field && next.opponent) return load()   // someone just joined: show everything from the start
    if (events.length && stage.field) { if (!(await stage.play(stage.field, events))) return }
    if (next.opponent) stage.show(fieldOf(next))
    setBattle(next)
    if (next.phase === 'FINISHED' && events.length) {
      setEnding(next.winner)
      playEffect(next.winner === 'YOU' ? 'win' : 'lose')
    }
    if (next.ai?.comment && events.length) stage.setLog((l) => [...l, { turn: next.turn, text: `AI: “${next.ai!.comment}”` }])
  }

  const load = async () => {
    const [b, events] = await Promise.all([api<Battle>(`/battles/${id}`), eventsSince(id, 0)])
    seen.current = events.length
    if (b.opponent) {
      const now: Field = fieldOf(b)
      stage.show(now)
      stage.setLog(events.filter((e) => e.type !== 'TURN_START').map((e) => ({ turn: e.turn, text: readable(e, now, b.youAre) })))
    }
    setBattle(b)
    if (b.opponent && b.turn === 0 && b.phase === 'AWAITING_ACTIONS') {
      setVersus(true)
      playEffect('versus')
      setTimeout(() => setVersus(false), 2000)
    }
  }
  useEffect(() => { load().catch((e: Error) => setError(e.message)) }, [id])

  // Against a human, listen for changes, on your own turn too: they may give up. The AI answers within the request.
  const live = !!battle && !battle.ai && battle.phase !== 'FINISHED'
  const fighting = !!battle?.opponent && battle.phase !== 'FINISHED'
  useEffect(() => (fighting ? startMusic() : undefined), [fighting])
  const mon = battle?.you.team[battle.you.activeIndex]
  const inDanger = !!mon && mon.currentHp > 0 && mon.currentHp * 4 <= mon.maxHp
  useEffect(() => { setTension(inDanger); return () => setTension(false) }, [inDanger])

  const free = () => {
    busy.current = false
    if (missed.current) { missed.current = false; setTimeout(() => latestPoll.current()) }
  }
  const poll = async () => {
    if (busy.current) { missed.current = true; return }
    const asked = epoch.current
    try {
      const next = await api<Battle>(`/battles/${id}`)
      if (JSON.stringify(next) === JSON.stringify(battle)) return
      const events = await eventsSince(id, seen.current)
      if (busy.current || epoch.current !== asked) return   // the player acted meanwhile
      busy.current = true
      try { await advance(next, events) } finally { free() }
    } catch (e) { setError((e as Error).message) }
  }
  const latestPoll = useRef(poll)
  latestPoll.current = poll
  useEffect(() => {
    if (!live) return
    return watchBattle(id, () => latestPoll.current())
  }, [live, id])

  const send = async (work: () => Promise<void>) => {
    if (busy.current) return
    busy.current = true
    epoch.current++
    setSending(true)
    setError('')
    try { await work() } catch (e) {
      setError((e as Error).message)
      // A conflict means our picture of the battle is out of date.
      if (e instanceof ApiError && e.status === 409) await load().catch(() => {})
    } finally { free(); setSending(false) }
  }
  const act = (type: 'MOVE' | 'SWITCH', index: number) => send(async () => {
    playEffect('select')
    const result = await api<ActionResult>(`/battles/${id}/actions`, 'POST', { type, index })
    await advance(result.battle, result.events)
  })
  const forfeit = () => confirm('Give up this battle? Your opponent wins.') && send(async () => {
    const next = await api<Battle>(`/battles/${id}/forfeit`, 'POST')
    await advance(next, await eventsSince(id, seen.current))
  })
  const cancel = () => send(async () => { await api(`/battles/${id}`, 'DELETE'); location.hash = '#/battle' })

  if (!battle) return <><ErrorText>{error}</ErrorText>{!error && <p>Loading the battle…</p>}</>
  if (!battle.opponent || !stage.field) {
    return (
      <>
        <h1>Waiting for a player to join</h1>
        <p>Your battle is listed under “Join another player”. It starts by itself when someone joins, so keep this page open.</p>
        <ErrorText>{error}</ErrorText>
        <button className="second" onClick={cancel}>Cancel this battle</button>
      </>
    )
  }

  const foeName = battle.ai ? 'AI' : battle.opponent.username
  const active = battle.you.team[battle.you.activeIndex]
  const canAct = battle.awaitingYourAction && !sending && !stage.playing
  const mustReplace = battle.phase === 'AWAITING_REPLACEMENT'
  const struggling = battle.usableMoves.length === 0
  const over = battle.phase === 'FINISHED'
  const rating = battle.ratingChange === null ? '' : ` Your rating: ${battle.ratingChange < 0 ? '−' : '+'}${Math.abs(battle.ratingChange)}.`
  const message = stage.playing ? (stage.log.at(-1)?.text ?? '')
    : sending ? `${foeName} is thinking…`
      : over ? { YOU: 'You win!', OPPONENT: `${battle.ai ? 'The AI' : foeName} wins.`, DRAW: "It's a draw." }[battle.winner!] + rating
        : !battle.awaitingYourAction ? `Waiting for ${foeName}…`
          : mustReplace ? active.fainted ? `${pretty(active.species)} fainted. Who goes next?` : `Who takes over from ${pretty(active.species)}?`
            : `What will ${pretty(active.species)} do?`

  return (
    <div className="arena">
      <div>
        <h1 className="visually-hidden">Battle against {foeName}</h1>
        <Stage field={stage.field} near={battle.youAre} nearName={battle.you.username} farName={foeName} current={stage.current} message={message} versus={versus} ending={ending}
          weatherTurns={stage.playing ? undefined : battle.weatherTurns} note={!stage.playing && !sending ? battle.ai?.comment : null} />
        <SoundControls />
        <ErrorText>{error}</ErrorText>
        {stage.playing && <button className="quiet" onClick={stage.skip}>Skip animation</button>}
        {over && !stage.playing ? <div className="finished"><a className="button" href="#/battle">Battle again</a><ShareReplay id={id} /></div> : !over && (
          <div className="choices">
            {!mustReplace && (
              <div className="moves" role="group" aria-label="Moves">
                {struggling
                  ? <button disabled={!canAct} onClick={() => act('MOVE', 0)}>Struggle <small>It has no move left to use</small></button>
                  : active.moves!.map((m, i) => (
                    <button key={i} disabled={!canAct || !battle.usableMoves.includes(i)} style={typeColor(m.type)} onClick={() => act('MOVE', i)}>
                      {pretty(m.name)}
                      <small>{pretty(m.type)}, {m.power ? `${m.category?.toLowerCase() ?? ''}${power(m.power)}` : 'status'}<span className="num">PP {m.pp}/{m.maxPp}</span></small>
                      {m.description && <small>{sentence(m.description)}</small>}
                    </button>
                  ))}
              </div>
            )}
            {battle.moveLock && !mustReplace && !struggling && <p className="hint">{LOCKS[battle.moveLock](pretty(active.species), pretty(active.moves![battle.usableMoves[0]].name))}</p>}
            <div className="bench" role="group" aria-label="Switch Pokémon">
              {battle.you.team.map((p, i) => (
                <button key={i} disabled={!canAct || p.fainted || i === battle.you.activeIndex || (battle.trapped && !mustReplace)} style={typeColor(p.types[0])} onClick={() => act('SWITCH', i)}
                  aria-label={`Switch to ${pretty(p.species)}, ${p.currentHp} of ${p.maxHp} HP`}>
                  <Sprite dex={p.dexNumber} name={p.species} type={p.types[0]} />
                  <span>{pretty(p.species)}</span>
                  <small className="num">{p.fainted ? 'Fainted' : i === battle.you.activeIndex ? 'In battle' : `${p.currentHp}/${p.maxHp}`}</small>
                </button>
              ))}
            </div>
            {battle.trapped && !mustReplace && (!battle.moveLock || ['CHOICE', 'ENCORE'].includes(battle.moveLock)) && battle.you.team.length > 1 && (
              <p className="hint">{active.conditions.includes('TRAPPED') || active.conditions.includes('INGRAINED') ? `${pretty(active.species)} is trapped and cannot switch out.`
                : `${pretty(battle.opponent.team[battle.opponent.activeIndex].ability.name)} keeps ${pretty(active.species)} from switching out.`}</p>
            )}
            <button className="quiet" disabled={sending || stage.playing} onClick={forfeit}>Give up</button>
          </div>
        )}
        {battle.ai?.source && (
          <p className="hint">{battle.ai.source === 'LLM' ? 'The language model chose the AI’s last move.' : 'The AI’s last move came from its built-in rules, because the language model was not available.'}</p>
        )}
      </div>
      <Log log={stage.log} />
    </div>
  )
}
