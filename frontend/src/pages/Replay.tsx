import { useEffect, useState } from 'react'
import { api, type Replay } from '../api'
import { startMusic } from '../sound'
import { Log, SoundControls, Stage, useStage } from '../Stage'
import { ErrorText } from '../ui'

const shownName = (name: string) => (name === 'pokesim-ai' ? 'AI' : name)

export function ReplayPage({ id }: { id: string }) {
  const [replay, setReplay] = useState<Replay | null>(null)
  const [error, setError] = useState('')
  const names = replay && { P1: shownName(replay.p1.username), P2: shownName(replay.p2.username) }
  const stage = useStage(null)

  const start = (r: Replay) => {
    stage.setLog([])
    return stage.play({ P1: { active: 0, team: r.p1.team, effects: [] }, P2: { active: 0, team: r.p2.team, effects: [] }, weather: 'NONE' }, r.events,
      { P1: shownName(r.p1.username), P2: shownName(r.p2.username) })
  }
  useEffect(() => {
    let current = true
    api<Replay>(`/replays/${id}`).then((r) => { if (current) { setReplay(r); start(r) } }, (e: Error) => current && setError(e.message))
    return () => { current = false }
  }, [id])
  useEffect(() => (stage.playing ? startMusic() : undefined), [stage.playing])

  if (error) return <><h1>Replay</h1><ErrorText>{error}</ErrorText><p>Check the link, or ask one of the players to share it.</p></>
  if (!replay || !names || !stage.field) return <p>Loading the replay…</p>
  const result = replay.winner === 'DRAW' ? "It's a draw." : `${names[replay.winner]} wins.`
  return (
    <div className="arena">
      <div>
        <h1 className="visually-hidden">Replay: {names.P1} against {names.P2}</h1>
        <Stage field={stage.field} near="P1" nearName={names.P1} farName={names.P2} current={stage.current}
          message={stage.playing ? (stage.log.at(-1)?.text ?? '') : `${result} It took ${replay.turns} turns.`} />
        <SoundControls />
        <div className="actions">
          {stage.playing ? <button className="quiet" onClick={stage.skip}>Skip to the end</button> : <button onClick={() => start(replay)}>Watch again</button>}
        </div>
      </div>
      <Log log={stage.log} />
    </div>
  )
}
