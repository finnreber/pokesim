import { useState } from 'react'
import { api, type BaseStats, type Move, type SpeciesDetail } from '../api'
import { pretty } from '../replay'
import { allSpecies, ErrorText, inRegion, nationalDex, RegionFilter, Sprite, typeColor, TypeFilter, TypeTag, useLoad } from '../ui'
import { MoveTable } from './Moves'

const STATS: [keyof BaseStats, string][] = [['hp', 'HP'], ['attack', 'Attack'], ['defense', 'Defense'],
  ['spAttack', 'Sp. Atk'], ['spDefense', 'Sp. Def'], ['speed', 'Speed']]

export function Dex({ dex }: { dex: number | null }) {
  const { data, error } = useLoad(allSpecies)
  const [name, setName] = useState('')
  const [type, setType] = useState('')
  const [region, setRegion] = useState('')
  if (dex) return <Entry dex={dex} />
  const shown = data?.filter((s) => inRegion(s.dexNumber, region) && (!type || s.types.includes(type)) && pretty(s.name).toLowerCase().includes(name.trim().toLowerCase()))
  return (
    <>
      <h1>Pokédex</h1>
      <div className="controls">
        <label>Name <input type="search" value={name} onChange={(e) => setName(e.target.value)} /></label>
        <RegionFilter value={region} onChange={setRegion} />
        <TypeFilter value={type} onChange={setType} />
      </div>
      <ErrorText>{error}</ErrorText>
      {shown?.length === 0 && <p>No Pokémon match. Try another name, region or type.</p>}
      <ul className="dex">
        {shown?.map((s) => (
          <li key={s.dexNumber}>
            <a href={`#/dex/${s.dexNumber}`} style={typeColor(s.types[0])}>
              <Sprite dex={s.dexNumber} name={s.name} />
              <strong>{pretty(s.name)}</strong>
              <span className="num">{nationalDex(s.dexNumber)}</span>
            </a>
          </li>
        ))}
      </ul>
    </>
  )
}

function Entry({ dex }: { dex: number }) {
  const { data, error } = useLoad(() => Promise.all([
    api<SpeciesDetail>(`/species/${dex}`), api<Move[]>(`/species/${dex}/moves`)]), dex)
  if (!data) return <><a href="#/dex">All Pokémon</a><ErrorText>{error}</ErrorText></>
  const [s, moves] = data
  return (
    <>
      <a href="#/dex">All Pokémon</a>
      <div className="entry">
        <div className="portrait" style={typeColor(s.types[0])}><Sprite dex={s.dexNumber} name={s.name} /></div>
        <div>
          <h1>{pretty(s.name)}</h1>
          <p>{s.types.map((t) => <TypeTag key={t} type={t} />)}</p>
          <ul className="abilities">
            {s.abilities.map((a) => <li key={a.name}><strong>{pretty(a.name)}</strong> {a.description}</li>)}
          </ul>
          <dl className="stats">
            {STATS.map(([key, label]) => (
              <div key={key}>
                <dt>{label}</dt>
                <dd className="num">{s.baseStats[key]}</dd>
                <span className="stat"><i style={{ width: `${Math.min(100, s.baseStats[key] / 1.6)}%` }} /></span>
              </div>
            ))}
          </dl>
        </div>
      </div>
      <h2>Moves it can learn</h2>
      <MoveTable moves={moves} />
    </>
  )
}
