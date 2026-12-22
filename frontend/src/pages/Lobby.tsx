import { useEffect, useState } from 'react'
import { all, api, type Battle, type BattleSummary, type Lobby as OpenLobby, type Page, type Team } from '../api'
import { ErrorText, Sprite, useLoad } from '../ui'

const STATE = (b: BattleSummary) =>
  b.phase === 'FINISHED' ? 'Finished' : b.phase === 'WAITING_FOR_OPPONENT' ? 'Waiting for a player to join' : b.awaitingYourAction ? 'Your turn' : "Opponent's turn"
const opponentName = (name: string | null) => (name === 'pokesim-ai' ? 'the AI' : name)

export function Lobby() {
  const teams = useLoad(() => all<Team>('/teams'))
  const [teamId, setTeamId] = useState('')
  const [open, setOpen] = useState<OpenLobby[]>([])
  const [mine, setMine] = useState<BattleSummary[]>([])
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const team = teams.data?.find((t) => t.id === teamId) ?? teams.data?.[0]

  useEffect(() => {
    let current = true
    const refresh = () => Promise.all([api<Page<OpenLobby>>('/battles/open'), api<Page<BattleSummary>>('/battles')])
      .then(([o, m]) => { if (current) { setOpen(o.items); setMine(m.items) } }, (e: Error) => current && setError(e.message))
    refresh()
    const timer = setInterval(refresh, 5000)
    return () => { current = false; clearInterval(timer) }
  }, [])

  const start = async (path: string) => {
    setBusy(true)
    setError('')
    try {
      const battle = await api<Battle>(path, 'POST', { teamId: team!.id })
      location.hash = `#/battle/${battle.id}`
    } catch (e) { setError((e as Error).message); setBusy(false) }
  }

  if (teams.data?.length === 0) {
    return <><h1>Battle</h1><p>You need a team first.</p><a className="button" href="#/teams/new">Build a team</a></>
  }
  return (
    <>
      <h1>Battle</h1>
      <ErrorText>{error || teams.error}</ErrorText>
      {team && (
        <div className="ready">
          <label>Your team
            <select value={team.id} onChange={(e) => setTeamId(e.target.value)}>
              {teams.data!.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}
            </select>
          </label>
          <span className="lineup">{team.members.map((m, i) => <Sprite key={i} dex={m.dexNumber} name={m.species} />)}</span>
          <div className="actions">
            <button disabled={busy} onClick={() => start('/battles/ai')}>Battle the AI</button>
            <button className="second" disabled={busy} onClick={() => start('/battles')}>Host a battle</button>
          </div>
        </div>
      )}
      <div className="columns">
        <section>
          <h2>Join another player</h2>
          {open.length === 0 && <p>Nobody is waiting right now. Host a battle and share this site with a friend.</p>}
          <ul className="rows">
            {open.map((l) => <li key={l.id}><strong>{l.host}</strong><button disabled={busy || !team} onClick={() => start(`/battles/${l.id}/join`)}>Join</button></li>)}
          </ul>
        </section>
        <section>
          <h2>Your battles</h2>
          {mine.length === 0 && <p>Battles you start or join are listed here.</p>}
          <ul className="rows">
            {mine.map((b) => (
              <li key={b.id}>
                <span><strong>{b.opponent ? `Against ${opponentName(b.opponent)}` : 'Hosted battle'}</strong><br />{STATE(b)}</span>
                <a href={`#/battle/${b.id}`}>{b.phase === 'FINISHED' ? 'View' : 'Open'}</a>
              </li>
            ))}
          </ul>
        </section>
      </div>
    </>
  )
}
