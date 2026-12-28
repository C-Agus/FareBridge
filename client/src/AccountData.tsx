import { type ReactNode, useEffect, useState } from 'react'
import { Navigate, useLocation, useNavigate } from 'react-router'
import type { SignInRequest } from './AccountForm'
import { Failure } from './Failure'
import { SlowStatus } from './SlowStatus'
import { type User, isSignedOut, messageFor } from './api'
import { usePageTitle } from './page'
import { useSession } from './session'

type State<T> =
  | { kind: 'loading' }
  | { kind: 'loaded'; data: T }
  | { kind: 'signed-out'; notice: string }
  | { kind: 'failed'; message: string }

/**
 * A page that needs an account. It always asks the API whether the session still works, and sends a guest to sign in and
 * back to the same address (NFR-11, BKG-01).
 */
export function AccountData<T>(props: {
  heading: string
  /** What to say while waiting for the API. */
  loading: string
  /** Must stay the same function while the page shows the same thing. */
  load: (user: User) => T | Promise<T>
  children: (data: T) => ReactNode
}) {
  const { heading, loading, load, children } = props
  usePageTitle(heading)
  const { pathname, search, key, state: passedOn } = useLocation()
  const address = pathname + search
  const navigate = useNavigate()
  const { refresh } = useSession()
  // What was loaded for another visit doesn't count, or the browser's history could show one trip at another's address.
  const [loaded, setLoaded] = useState<{ visit: string; state: State<T> } | null>(null)
  const visit = `${key} ${address}`
  const state: State<T> = loaded?.visit === visit ? loaded.state : { kind: 'loading' }

  useEffect(() => {
    let left = false
    const setState = (state: State<T>) => setLoaded({ visit, state })
    refresh()
      .then(load)
      .then(
        (data) => {
          if (!left) setState({ kind: 'loaded', data })
        },
        (error: unknown) => {
          if (left) return
          const message = messageFor(error)
          setState(isSignedOut(error) ? { kind: 'signed-out', notice: message } : { kind: 'failed', message })
        },
      )
    return () => {
      left = true
    }
  }, [refresh, load, visit])

  if (state.kind === 'signed-out') {
    const request: SignInRequest = { returnTo: address, notice: state.notice }
    return <Navigate to="/sign-in" replace state={request} />
  }

  return (
    <div className="account">
      <h2 tabIndex={-1}>{heading}</h2>
      <p aria-live="polite">{state.kind === 'loading' && <SlowStatus text={loading} />}</p>
      {state.kind === 'failed' && (
        <>
          <Failure message={state.message} />
          <button
            type="button"
            className="secondary"
            // Opens the page again, so its heading gets the focus.
            onClick={() => void navigate(address, { replace: true, state: passedOn })}
          >
            Try again
          </button>
        </>
      )}
      {state.kind === 'loaded' && children(state.data)}
    </div>
  )
}
