import { useState } from 'react'
import { Link, NavLink, useNavigate } from 'react-router'
import { Failure } from './Failure'
import { ApiFailure, signOut } from './api'
import { useSession } from './session'

export function SiteHeader() {
  const { user, news, change } = useSession()
  const navigate = useNavigate()
  const [failure, setFailure] = useState<{ message: string; number: number } | null>(null)

  async function leave() {
    try {
      await signOut()
      setFailure(null)
      change(null, 'You’re signed out.')
      void navigate('/')
    } catch (error) {
      const reason = error instanceof ApiFailure ? error.message : 'Try again in a moment.'
      setFailure((previous) => ({ message: `You’re not signed out yet. ${reason}`, number: (previous?.number ?? 0) + 1 }))
    }
  }

  return (
    <header>
      <h1>
        <Link to="/">FareBridge</Link>
      </h1>
      {/* Empty until it is known who it is. Otherwise "Sign in" would flash up for someone who is signed in. */}
      <nav aria-label="Account">
        {user === null && (
          <>
            <NavLink to="/sign-in">Sign in</NavLink>
            <NavLink to="/register">Create account</NavLink>
          </>
        )}
        {user && (
          <>
            <NavLink to="/account">Your account</NavLink>
            <button type="button" onClick={() => void leave()}>
              Sign out
            </button>
          </>
        )}
      </nav>
      <p className="visually-hidden" aria-live="polite">
        {news}
      </p>
      {user && failure && <Failure key={failure.number} message={failure.message} />}
    </header>
  )
}
