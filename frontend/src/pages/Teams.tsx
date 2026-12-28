import { type FormEvent, useEffect, useState } from 'react'
import { all, api, type Item, type Move, type Species, type Team } from '../api'
import { pretty, sentence } from '../replay'
import { allSpecies, ErrorText, inRegion, RegionFilter, Sprite, typeColor, TypeTag, useLoad } from '../ui'

export function Teams() {
  const [reload, setReload] = useState(0)
  const { data, error } = useLoad(() => all<Team>('/teams'), reload)
  const [problem, setProblem] = useState('')
  const remove = async (t: Team) => {
    if (!confirm(`Delete ${t.name}? This cannot be undone.`)) return
    try { await api(`/teams/${t.id}`, 'DELETE'); setReload(reload + 1) } catch (e) { setProblem((e as Error).message) }
  }
  return (
    <>
      <div className="head"><h1>Teams</h1><a className="button" href="#/teams/new">Build a team</a></div>
      <ErrorText>{error ?? problem}</ErrorText>
      {data?.length === 0 && <p>You have no teams yet. Build one with 1 to 6 Pokémon to start battling.</p>}
      <ul className="rows">
        {data?.map((t) => (
          <li key={t.id}>
            <strong>{t.name}</strong>
            <span className="lineup">{t.members.map((m, i) => <Sprite key={i} dex={m.dexNumber} name={m.species} />)}</span>
            <span className="actions">
              <a href={`#/teams/${t.id}`}>Edit</a>
              <button className="quiet" onClick={() => remove(t)}>Delete</button>
            </span>
          </li>
        ))}
      </ul>
    </>
  )
}

const ITEM_GROUPS = { BERRY: 'Berries', TYPE_BOOST: 'Stronger attacks of one type', GEM: 'One attack 50% stronger, once', OTHER: 'Other items' }

type Draft = { species: Species; ability: string; item: string; learnset: Move[]; moveIds: number[] }

/** A sensible starting set: the strongest move of each type, up to four. */
const starterMoves = (learnset: Move[]) => {
  const strongest = [...learnset].sort((a, b) => b.power - a.power)
  const varied = strongest.filter((m, i) => m.power > 0 && strongest.findIndex((o) => o.type === m.type) === i)
  return [...varied, ...strongest.filter((m) => !varied.includes(m))].slice(0, 4).map((m) => m.id)
}

/** Giratina is only in its Origin Forme with this item. */
const ownItem = (s: Species) => (s.name === 'giratina-origin' ? 'GRISEOUS_ORB' : 'NONE')

const newDraft = async (species: Species): Promise<Draft> => {
  const learnset = await api<Move[]>(`/species/${species.dexNumber}/moves`)
  return { species, ability: species.abilities[0].name, item: ownItem(species), learnset, moveIds: starterMoves(learnset) }
}

export function TeamEditor({ id }: { id: string | null }) {
  const dex = useLoad(allSpecies)
  const items = useLoad(() => api<Item[]>('/items'))
  const [name, setName] = useState('')
  const [members, setMembers] = useState<Draft[]>([])
  const [search, setSearch] = useState('')
  const [region, setRegion] = useState('Kanto')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  const attempt = async (work: () => Promise<void>) => {
    setBusy(true)
    setError('')
    try { await work() } catch (e) { setError((e as Error).message) } finally { setBusy(false) }
  }

  useEffect(() => {
    if (id) attempt(async () => {
      const [team, species] = await Promise.all([api<Team>(`/teams/${id}`), allSpecies()])
      const drafts = await Promise.all(team.members.map(async (m) => ({
        ...(await newDraft(species.find((s) => s.dexNumber === m.dexNumber)!)), ability: m.ability, item: m.item, moveIds: m.moves.map((x) => x.id),
      })))
      setName(team.name)
      setMembers(drafts)
    })
  }, [id])

  const change = (i: number, patch: Partial<Draft>) => setMembers((all) => all.map((m, j) => (j === i ? { ...m, ...patch } : m)))
  const toggle = (i: number, move: number) => {
    const { moveIds } = members[i]
    change(i, { moveIds: moveIds.includes(move) ? moveIds.filter((x) => x !== move) : [...moveIds, move] })
  }
  const add = (s: Species) => attempt(async () => {
    const draft = await newDraft(s)
    setMembers((all) => (all.length < 6 ? [...all, draft] : all))
    setSearch('')
  })
  const randomize = () => attempt(async () => {
    const shuffled = [...dex.data!].map((s) => [Math.random(), s] as const).sort((a, b) => a[0] - b[0]).map(([, s]) => s)
    const berries = items.data?.filter((i) => i.kind === 'BERRY') ?? []   // useful to any Pokemon
    const berry = () => berries[Math.floor(Math.random() * berries.length)]?.name ?? 'NONE'
    setMembers(await Promise.all(shuffled.slice(0, 6).map(async (s) => {
      const draft = await newDraft(s)
      return draft.item === 'NONE' ? { ...draft, item: berry() } : draft
    })))
    setName((n) => n || 'Random team')
  })
  const save = (e: FormEvent) => {
    e.preventDefault()
    attempt(async () => {
      const body = { name: name.trim(), members: members.map((m) => ({ dexNumber: m.species.dexNumber, ability: m.ability, item: m.item, moveIds: m.moveIds })) }
      await api(id ? `/teams/${id}` : '/teams', id ? 'PUT' : 'POST', body)
      location.hash = '#/teams'
    })
  }

  const problem = !members.length ? 'Add at least one Pokémon.'
    : members.some((m) => !m.moveIds.length) ? 'Every Pokémon needs at least one move.' : ''
  const term = search.trim().toLowerCase()
  const matches = dex.data?.filter((s) => (term ? pretty(s.name).toLowerCase().includes(term) : inRegion(s.dexNumber, region)))   // a search covers every region
  return (
    <form onSubmit={save}>
      <a href="#/teams">All teams</a>
      <div className="head">
        <h1>{id ? 'Edit team' : 'Build a team'}</h1>
        <button type="button" className="second" disabled={busy || !dex.data} onClick={randomize}>Fill with random Pokémon</button>
      </div>
      <label className="field">Team name <input value={name} onChange={(e) => setName(e.target.value)} required maxLength={40} /></label>
      <p className="hint">Every Pokémon battles at level 50.</p>

      <ol className="drafts">
        {members.map((m, i) => (
          <li key={`${i}-${m.species.dexNumber}`} style={typeColor(m.species.types[0])}>
            <div className="draft-head">
              <Sprite dex={m.species.dexNumber} name={m.species.name} />
              <div><strong>{pretty(m.species.name)}</strong><br />{m.species.types.map((t) => <TypeTag key={t} type={t} />)}</div>
              <button type="button" className="quiet" onClick={() => setMembers(members.filter((_, j) => j !== i))}>Remove</button>
            </div>
            <div className="ability">
              {m.species.abilities.length > 1
                ? (
                  <label>Ability
                    <select value={m.ability} onChange={(e) => change(i, { ability: e.target.value })}>
                      {m.species.abilities.map((a) => <option key={a.name} value={a.name}>{pretty(a.name)}</option>)}
                    </select>
                  </label>
                )
                : <strong>{pretty(m.ability)}</strong>}
              <span>{m.species.abilities.find((a) => a.name === m.ability)?.description}</span>
            </div>
            <div className="ability">
              <label>Item
                <select value={m.item} onChange={(e) => change(i, { item: e.target.value })}>
                  <option value="NONE">None</option>
                  {Object.entries(ITEM_GROUPS).map(([kind, label]) => (
                    <optgroup key={kind} label={label}>
                      {items.data?.filter((x) => x.kind === kind).map((x) => <option key={x.name} value={x.name}>{pretty(x.name)}</option>)}
                    </optgroup>
                  ))}
                </select>
              </label>
              <span>{items.data?.find((x) => x.name === m.item)?.description}</span>
            </div>
            <fieldset>
              <legend>Moves ({m.moveIds.length} of 4)</legend>
              {m.learnset.map((move) => (
                <label key={move.id} className="pick" style={typeColor(move.type)} title={sentence(move.description) || undefined}>
                  <input type="checkbox" checked={m.moveIds.includes(move.id)} disabled={m.moveIds.length >= 4 && !m.moveIds.includes(move.id)} onChange={() => toggle(i, move.id)} />
                  {pretty(move.name)} <span className="num">{move.category.toLowerCase()} {move.power > 1 ? move.power : ''}</span>
                </label>
              ))}
            </fieldset>
          </li>
        ))}
      </ol>

      {members.length < 6 && (
        <section>
          <h2>Add a Pokémon</h2>
          <div className="controls">
          <label>Name <input type="search" value={search} onChange={(e) => setSearch(e.target.value)}
            onKeyDown={(e) => { if (e.key === 'Enter') { e.preventDefault(); if (matches?.length) add(matches[0]) } }} /></label>
          {!term && <RegionFilter value={region} onChange={setRegion} />}
          </div>
          <ul className="picker">
            {matches?.map((s) => (
              <li key={s.dexNumber}><button type="button" disabled={busy} style={typeColor(s.types[0])} onClick={() => add(s)}>
                <Sprite dex={s.dexNumber} name={s.name} />{pretty(s.name)}</button></li>
            ))}
          </ul>
          {matches?.length === 0 && <p>No Pokémon match that name.</p>}
        </section>
      )}
      <div className="savebar">
        <ErrorText>{error || dex.error || items.error}</ErrorText>
        <button disabled={busy || !!problem}>Save team</button>
        {problem && <span className="hint">{problem}</span>}
      </div>
    </form>
  )
}
