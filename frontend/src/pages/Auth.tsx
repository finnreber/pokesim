import { type FormEvent, useState } from 'react'
import { api, saveSession } from '../api'
import { ErrorText } from '../ui'

export function Auth({ reason }: { reason: string }) {
  const [isNew, setIsNew] = useState(false)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault()
    const form = new FormData(e.currentTarget)
    const username = String(form.get('username')).trim()
    const body = { username, password: String(form.get('password')) }
    setBusy(true)
    setError('')
    try {
      if (isNew) await api('/auth/register', 'POST', body)
      const { accessToken } = await api<{ accessToken: string }>('/auth/login', 'POST', body)
      saveSession({ username: username.toLowerCase(), token: accessToken })
      if (location.hash === '#/login') location.hash = '#/battle'
    } catch (err) {
      setError((err as Error).message)
      setBusy(false)
    }
  }

  return (
    <form className="auth" onSubmit={submit}>
      <h1>{isNew ? 'Create an account' : 'Log in'}</h1>
      <p>{reason}</p>
      <label>Username
        <input name="username" autoComplete="username" required {...(isNew && { pattern: '[A-Za-z0-9_]{3,20}', title: '3 to 20 letters, digits or underscores' })} />
      </label>
      <label>Password
        <input name="password" type="password" autoComplete={isNew ? 'new-password' : 'current-password'} required minLength={isNew ? 8 : undefined} maxLength={72} />
      </label>
      {isNew && <p className="hint">At least 8 characters.</p>}
      <ErrorText>{error}</ErrorText>
      <button disabled={busy}>{isNew ? 'Create account' : 'Log in'}</button>
      <button type="button" className="quiet" onClick={() => { setIsNew(!isNew); setError('') }}>
        {isNew ? 'I already have an account' : 'Create an account instead'}
      </button>
    </form>
  )
}
