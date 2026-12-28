import { useEffect, useState } from 'react'
import { api, type Simulation } from '../api'
import { pretty } from '../replay'
import { Log, Stage, useStage } from '../Stage'
import { ErrorText } from '../ui'

export function Watch({ loggedIn }: { loggedIn: boolean }) {
  const [sim, setSim] = useState<Simulation | null>(null)
  const [error, setError] = useState('')
  const [size, setSize] = useState(3)
  const [seed, setSeed] = useState('')
  const stage = useStage(null)

  const start = async (teamSize: number, withSeed: string) => {
    setError('')
    try {
      // The seed is a 64-bit number, too big for a JavaScript number, so it is sent as text (the server converts it).
      const result = await api<Simulation>('/simulate', 'POST', { teamSize, ...(withSeed && { seed: withSeed }) })
      setSim(result)
      stage.setLog([])
      await stage.play({ P1: { active: 0, team: result.p1, effects: [] }, P2: { active: 0, team: result.p2, effects: [] }, weather: 'NONE' }, result.events)
    } catch (e) { setError((e as Error).message) }
  }
  useEffect(() => { start(3, '') }, [])

  const done = sim && !stage.playing
  const result = !sim ? '' : sim.winner === 'P1' ? 'Red wins.' : sim.winner === 'P2' ? 'Blue wins.' : 'Nobody wins.'
  return (
    <>
      <div className="intro">
        <h1>Build a team. Beat the AI.</h1>
        <p>Turn-based battles with Generation 5 rules and Pokémon from five regions, Kanto to Unova. Here are two random teams fighting it out right now.</p>
        <a className="button" href={loggedIn ? '#/battle' : '#/login'}>{loggedIn ? 'Start a battle' : 'Create an account'}</a>
      </div>
      <ErrorText>{error}</ErrorText>
      {stage.field && (
        <div className="arena">
          <div>
            <Stage field={stage.field} near="P1" nearName="Red" farName="Blue" current={stage.current} silent
              message={done ? `${result} It took ${sim.turns} turns.` : (stage.log.at(-1)?.text ?? 'Ready?')} />
            <form className="controls" onSubmit={(e) => { e.preventDefault(); start(size, seed.trim()) }}>
              <label>Team size
                <select value={size} onChange={(e) => setSize(Number(e.target.value))}>
                  {[1, 2, 3, 4, 5, 6].map((n) => <option key={n}>{n}</option>)}
                </select>
              </label>
              <label>Replay number (optional)
                <input value={seed} onChange={(e) => setSeed(e.target.value)} inputMode="numeric" pattern="-?[0-9]{1,18}"
                  title="A whole number of up to 18 digits" placeholder="Same number, same battle" />
              </label>
              <button>New battle</button>
              {stage.playing && <button type="button" className="quiet" onClick={stage.skip}>Skip to the end</button>}
            </form>
            {sim && <p className="hint">Red: {sim.p1.map((p) => pretty(p.species)).join(', ')}. Blue: {sim.p2.map((p) => pretty(p.species)).join(', ')}.</p>}
          </div>
          <Log log={stage.log} />
        </div>
      )}
    </>
  )
}
