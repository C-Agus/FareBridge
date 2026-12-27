import { useState } from 'react'
import { Link, NavLink, useNavigate } from 'react-router'
import { Failure } from './Failure'
import { messageFor, signOut } from './api'
import { useSession } from './session'

export function SiteHeader() {
  const { user, news } = useSession()
  return (
    <header>
      <h1>
        <Link to="/">FareBridge</Link>
      </h1>
      {/* Nothing until it is known who it is. Otherwise "Sign in" would flash up for someone who is signed in. */}
      {user === null && (
        <nav aria-label="Account">
          <NavLink to="/sign-in">Sign in</NavLink>
          <NavLink to="/register">Create account</NavLink>
        </nav>
      )}
      {user && <SignedIn />}
      <p className="visually-hidden" aria-live="polite">
        {news}
      </p>
    </header>
  )
}

/** A component of its own, so that a failure to sign out is forgotten once nobody is signed in. */
function SignedIn() {
  const { change } = useSession()
  const navigate = useNavigate()
  const [failure, setFailure] = useState<{ message: string; number: number } | null>(null)

  async function leave() {
    try {
      await signOut()
      change(null, 'You’re signed out.')
      void navigate('/')
    } catch (error) {
      const message = `You’re not signed out yet. ${messageFor(error)}`
      setFailure((previous) => ({ message, number: (previous?.number ?? 0) + 1 }))
    }
  }

  return (
    <>
      <nav aria-label="Account">
        <NavLink to="/account">Your account</NavLink>
        <button type="button" onClick={() => void leave()}>
          Sign out
        </button>
      </nav>
      {failure && <Failure key={failure.number} message={failure.message} />}
    </>
  )
}
