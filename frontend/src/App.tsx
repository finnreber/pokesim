import { type ReactNode, useEffect, useState } from 'react'
import { loadSession, saveSession } from './api'
import { Auth } from './pages/Auth'
import { BattlePage } from './pages/Battle'
import { Dex } from './pages/Dex'
import { Leaderboard, Player } from './pages/Leaderboard'
import { Lobby } from './pages/Lobby'
import { Moves } from './pages/Moves'
import { ReplayPage } from './pages/Replay'
import { TeamEditor, Teams } from './pages/Teams'
import { Watch } from './pages/Watch'

const NAV = [['battle', 'Battle'], ['teams', 'Teams'], ['dex', 'Pokédex'], ['moves', 'Moves'], ['leaderboard', 'Leaderboard'], ['watch', 'Watch']]

// Hash routes, so the server only ever has to serve index.html.
const readRoute = () => location.hash.replace(/^#\/?/, '').split('/')

export function App() {
  const [route, setRoute] = useState(readRoute)
  const [session, setSession] = useState(loadSession)
  useEffect(() => {
    const onRoute = () => { setRoute(readRoute()); scrollTo(0, 0) }
    const onSession = () => setSession(loadSession())
    addEventListener('hashchange', onRoute)
    addEventListener('session', onSession)
    return () => { removeEventListener('hashchange', onRoute); removeEventListener('session', onSession) }
  }, [])

  const [page = '', id] = route
  const scene = !page || page === 'watch' || page === 'replay' || (page === 'battle' && !!id && !!session)   // the pages with a battle on them are dark
  useEffect(() => { document.documentElement.classList.toggle('night', scene) }, [scene])
  const needsLogin = (what: string, view: ReactNode) => (session ? view : <Auth reason={`Log in to ${what}.`} />)
  const view = () => {
    switch (page) {
      case 'battle': return needsLogin('battle', id ? <BattlePage key={id} id={id} /> : <Lobby />)
      case 'teams': return needsLogin('build teams', id ? <TeamEditor key={id} id={id === 'new' ? null : id} /> : <Teams />)
      case 'dex': return <Dex dex={id ? Number(id) : null} />
      case 'moves': return <Moves />
      case 'leaderboard': return <Leaderboard />
      case 'player': return needsLogin('see player ratings', <Player key={id} name={id ?? ''} />)
      case 'replay': return <ReplayPage key={id} id={id ?? ''} />
      case 'login': return session ? <Lobby /> : <Auth reason="Log in, or create an account to start." />
      default: return <Watch loggedIn={!!session} />
    }
  }

  return (
    <>
      <header className="bar">
        <a className="brand" href="#/">Pokesim</a>
        <nav aria-label="Main">
          {NAV.map(([path, label]) => (
            <a key={path} href={`#/${path}`} aria-current={page === path || (!page && path === 'watch') ? 'page' : undefined}>{label}</a>
          ))}
        </nav>
        {session
          ? <span className="who">{session.username} <button className="quiet" onClick={() => saveSession(null)}>Log out</button></span>
          : <a className="who" href="#/login">Log in</a>}
      </header>
      <main>{view()}</main>
      <footer>
        Unofficial, non-commercial fan project. Pokémon is a trademark of Nintendo, Creatures and GAME FREAK.
        Data and sprites from <a href="https://pokeapi.co">PokéAPI</a>.
      </footer>
    </>
  )
}
