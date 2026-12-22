import { useState } from 'react'
import { all, type Move } from '../api'
import { pretty, statusName } from '../replay'
import { ErrorText, TypeFilter, TypeTag, useLoad } from '../ui'

const effect = (m: Move) => [
  m.ailment !== 'NONE' && (m.power ? `${m.ailmentChance}% chance: target is ${statusName(m.ailment)}` : `Target is ${statusName(m.ailment)}`),
  m.recoilDivisor > 0 && `User takes 1/${m.recoilDivisor} of the damage`,
  m.priority > 0 && 'Goes first',
  m.priority < 0 && 'Goes last',
].filter(Boolean).join('. ')

export function MoveTable({ moves }: { moves: Move[] }) {
  return (
    <div className="scroll">
      <table>
        <thead><tr><th>Move</th><th>Type</th><th>Kind</th><th className="num">Power</th><th className="num">Accuracy</th><th className="num">PP</th><th>Effect</th></tr></thead>
        <tbody>
          {moves.map((m) => (
            <tr key={m.id}>
              <th scope="row">{pretty(m.name)}</th><td><TypeTag type={m.type} /></td><td>{pretty(m.category)}</td>
              <td className="num">{m.power || '–'}</td><td className="num">{m.accuracy ? `${m.accuracy}%` : 'Always hits'}</td>
              <td className="num">{m.pp}</td><td>{effect(m)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

export function Moves() {
  const { data, error } = useLoad(() => all<Move>('/moves'))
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
