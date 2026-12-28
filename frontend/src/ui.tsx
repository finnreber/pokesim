import { type CSSProperties, useEffect, useState } from 'react'
import { all, type Move, type Species } from './api'
import { pretty } from './replay'

export const TYPES = ['NORMAL', 'FIRE', 'WATER', 'GRASS', 'ELECTRIC', 'ICE', 'FIGHTING', 'POISON', 'GROUND', 'FLYING',
  'PSYCHIC', 'BUG', 'ROCK', 'GHOST', 'DRAGON', 'DARK', 'STEEL']

/** Sets --type to a type's color for this element and its children. */
export const typeColor = (type: string) => ({ '--type': `var(--${type.toLowerCase()}, var(--normal))` }) as CSSProperties

/** Forms have ids from 10001 on; this is the number of the Pokemon each belongs to. */
const FORM_OF: Record<number, number> = {
  10001: 386, 10002: 386, 10003: 386, 10004: 413, 10005: 413, 10006: 492, 10007: 487, 10008: 479, 10009: 479, 10010: 479, 10011: 479, 10012: 479,
  10016: 550, 10017: 555, 10018: 648, 10019: 641, 10020: 642, 10021: 645, 10022: 646, 10023: 646,
}
export const nationalDex = (dex: number) => FORM_OF[dex] ?? dex

const SPRITES = 'https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/versions/'

/** The type only matters for Arceus, which changes color with it. */
export function Sprite({ dex, name, back, type }: { dex: number; name: string; back?: boolean; type?: string }) {
  const game = nationalDex(dex) <= 386 && dex !== 10003 ? 'generation-iii/firered-leafgreen/' : 'generation-v/black-white/'   // Deoxys' Speed Forme is not in FireRed
  const src = `${SPRITES}${game}${back ? 'back/' : ''}${dex}${dex === 493 && type && type !== 'NORMAL' ? `-${type.toLowerCase()}` : ''}.png`
  const [failed, setFailed] = useState('')
  // Without the sprite host the game must still be playable, so show the name's first letter.
  return failed === src
    ? <span className="sprite missing" role="img" aria-label={pretty(name)}>{pretty(name)[0]}</span>
    : <img className="sprite" src={src} alt={pretty(name)} loading="lazy" onError={() => setFailed(src)} />
}

export const TypeTag = ({ type }: { type: string }) => <span className="type" style={typeColor(type)}>{pretty(type)}</span>

export const ErrorText = ({ children }: { children?: string }) => (children ? <p className="error" role="alert">{children}</p> : null)

const REGIONS = [['Kanto', 1, 151], ['Johto', 152, 251], ['Hoenn', 252, 386], ['Sinnoh', 387, 493], ['Unova', 494, 649]] as const
/** An empty region means all of them. */
export const inRegion = (dex: number, region: string) => !region || REGIONS.some(([name, from, to]) => name === region && nationalDex(dex) >= from && nationalDex(dex) <= to)

export function RegionFilter({ value, onChange }: { value: string; onChange: (region: string) => void }) {
  return (
    <label>Region
      <select value={value} onChange={(e) => onChange(e.target.value)}>
        <option value="">All regions</option>
        {REGIONS.map(([name]) => <option key={name}>{name}</option>)}
      </select>
    </label>
  )
}

export function TypeFilter({ value, onChange }: { value: string; onChange: (type: string) => void }) {
  return (
    <label>Type
      <select value={value} onChange={(e) => onChange(e.target.value)}>
        <option value="">All types</option>
        {TYPES.map((t) => <option key={t} value={t}>{pretty(t)}</option>)}
      </select>
    </label>
  )
}

/** Loads once per `key`; the reference data never changes, so callers can share the promise. */
export function useLoad<T>(load: () => Promise<T>, key: unknown = null) {
  const [state, setState] = useState<{ data?: T; error?: string }>({})
  useEffect(() => {
    let current = true
    setState({})
    load().then((data) => current && setState({ data }), (e: Error) => current && setState({ error: e.message }))
    return () => { current = false }
  }, [key])
  return state
}

let species: Promise<Species[]> | undefined
export const allSpecies = () => (species ??= all<Species>('/species')
  .then((found) => found.sort((a, b) => nationalDex(a.dexNumber) - nationalDex(b.dexNumber) || a.dexNumber - b.dexNumber)).catch((e) => { species = undefined; throw e }))

let moves: Promise<Move[]> | undefined
export const allMoves = () => (moves ??= all<Move>('/moves').catch((e) => { moves = undefined; throw e }))
