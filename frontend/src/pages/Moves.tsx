import { useState } from 'react'
import type { Move } from '../api'
import { pretty, sentence } from '../replay'
import { allMoves, ErrorText, TypeFilter, TypeTag, useLoad } from '../ui'

export function MoveTable({ moves }: { moves: Move[] }) {
  return (
    <div className="scroll">
      <table>
        <thead><tr><th>Move</th><th>Type</th><th>Kind</th><th className="num">Power</th><th className="num">Accuracy</th><th className="num">PP</th><th>Effect</th></tr></thead>
        <tbody>
          {moves.map((m) => (
            <tr key={m.id}>
              <th scope="row">{pretty(m.name)}</th><td><TypeTag type={m.type} /></td><td>{pretty(m.category)}</td>
              <td className="num">{m.power > 1 ? m.power : m.power ? 'Varies' : '–'}</td><td className="num">{m.accuracy ? `${m.accuracy}%` : 'Always hits'}</td>
              <td className="num">{m.pp}</td><td>{sentence(m.description)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

export function Moves() {
  const { data, error } = useLoad(allMoves)
  const [name, setName] = useState('')
  const [type, setType] = useState('')
  const shown = data?.filter((m) => (!type || m.type === type) && pretty(m.name).toLowerCase().includes(name.trim().toLowerCase()))
  return (
    <>
      <h1>Moves</h1>
      <div className="controls">
        <label>Name <input type="search" value={name} onChange={(e) => setName(e.target.value)} /></label>
        <TypeFilter value={type} onChange={setType} />
      </div>
      <ErrorText>{error}</ErrorText>
      {shown && (shown.length ? <MoveTable moves={shown} /> : <p>No moves match. Try another name or type.</p>)}
    </>
  )
}
