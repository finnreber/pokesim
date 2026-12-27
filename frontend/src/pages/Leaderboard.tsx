import { api, loadSession, type Page, type PlayerRating } from '../api'
import { ErrorText, useLoad } from '../ui'

const record = (p: PlayerRating) => `${p.wins} won, ${p.losses} lost${p.draws ? `, ${p.draws} drawn` : ''}`

export function Leaderboard() {
  const { data, error } = useLoad(() => api<Page<PlayerRating>>('/leaderboard?size=100'))
  const me = loadSession()?.username.toLowerCase()
  return (
    <>
      <h1>Leaderboard</h1>
      <p>Beat other players to climb. Beating someone stronger is worth more. Battles against the AI do not count.</p>
      {me && <p><a href={`#/player/${me}`}>Your rating</a></p>}
      <ErrorText>{error}</ErrorText>
      {data?.items.length === 0 && <p>Nobody has finished a rated battle yet. Host one and be the first.</p>}
      {!!data?.items.length && (
        <div className="scroll">
          <table className="ranking">
            <thead><tr><th className="num">Rank</th><th>Player</th><th className="num">Rating</th><th>Record</th></tr></thead>
            <tbody>
              {data.items.map((p) => (
                <tr key={p.username} data-me={p.username === me || undefined}>
                  <td className="num">{p.rank}</td>
                  <td><a href={`#/player/${p.username}`}>{p.username}</a></td>
                  <td className="num"><strong>{p.rating}</strong></td>
                  <td>{record(p)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {data && data.totalItems > data.items.length && <p className="hint">Showing the top {data.items.length} of {data.totalItems} players.</p>}
    </>
  )
}

export function Player({ name }: { name: string }) {
  const { data, error } = useLoad(() => api<PlayerRating>(`/players/${encodeURIComponent(name)}`))
  if (!data) return error ? <ErrorText>{error}</ErrorText> : <p>Loading the player…</p>
  return (
    <>
      <h1>{data.username}</h1>
      <p>Rating <strong>{data.rating}</strong>{data.rank ? `, rank ${data.rank}` : ''}</p>
      <p>{data.rank ? record(data) : 'No rated battles yet.'}</p>
      <a href="#/leaderboard">Leaderboard</a>
    </>
  )
}
