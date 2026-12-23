import { type CSSProperties, useEffect, useState } from 'react'
import { all, type Move, type Species } from './api'
import { pretty } from './replay'

export const TYPES = ['NORMAL', 'FIRE', 'WATER', 'GRASS', 'ELECTRIC', 'ICE', 'FIGHTING', 'POISON', 'GROUND', 'FLYING',
  'PSYCHIC', 'BUG', 'ROCK', 'GHOST', 'DRAGON', 'DARK', 'STEEL']

/** Sets --type to a type's color for this element and its children. */
export const typeColor = (type: string) => ({ '--type': `var(--${type.toLowerCase()}, var(--normal))` }) as CSSProperties

const SPRITES = 'https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/versions/generation-iii/firered-leafgreen/'

export function Sprite({ dex, name, back }: { dex: number; name: string; back?: boolean }) {
  const src = `${SPRITES}${back ? 'back/' : ''}${dex === 386 ? 10001 : dex}.png`   // FireRed's Deoxys is the Attack Forme
  const [failed, setFailed] = useState('')
  // Without the sprite host the game must still be playable, so show the name's first letter.
  return failed === src
    ? <span className="sprite missing" role="img" aria-label={pretty(name)}>{pretty(name)[0]}</span>
    : <img className="sprite" src={src} alt={pretty(name)} loading="lazy" onError={() => setFailed(src)} />
}

export const TypeTag = ({ type }: { type: string }) => <span className="type" style={typeColor(type)}>{pretty(type)}</span>

export const ErrorText = ({ children }: { children?: string }) => (children ? <p className="error" role="alert">{children}</p> : null)

const REGIONS = [['Kanto', 1, 151], ['Johto', 152, 251], ['Hoenn', 252, 386]] as const
/** An empty region means all of them. */
export const inRegion = (dex: number, region: string) => !region || REGIONS.some(([name, from, to]) => name === region && dex >= from && dex <= to)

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
export const allSpecies = () => (species ??= all<Species>('/species').catch((e) => { species = undefined; throw e }))

let moves: Promise<Move[]> | undefined
export const allMoves = () => (moves ??= all<Move>('/moves').catch((e) => { moves = undefined; throw e }))
