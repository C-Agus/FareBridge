import { useEffect, useState } from 'react'
import { Navigate, useLocation, useNavigate } from 'react-router'
import type { SignInRequest } from './AccountForm'
import { Failure } from './Failure'
import { SlowStatus } from './SlowStatus'
import { type Role, type User, isSignedOut, messageFor } from './api'
import { usePageTitle } from './page'
import { useSession } from './session'

type State =
  | { kind: 'loading' }
  | { kind: 'loaded'; user: User }
  | { kind: 'signed-out'; notice: string }
  | { kind: 'failed'; message: string }

const ROLES: Record<Role, string> = {
  RIDER: 'Rider',
  OPERATOR_STAFF: 'Operator staff',
  PLATFORM_ADMIN: 'Platform admin',
}

/** Who is signed in. Needs an account, so it always asks the API whether the session still works (NFR-11). */
export function AccountPage() {
  usePageTitle('Your account')
  const { pathname, key } = useLocation()
  const navigate = useNavigate()
  const { refresh } = useSession()
  const [state, setState] = useState<State>({ kind: 'loading' })

  useEffect(() => {
    let left = false
    refresh().then(
      (user) => {
        if (!left) setState({ kind: 'loaded', user })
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
  }, [refresh, key])

  if (state.kind === 'signed-out') {
    const request: SignInRequest = { returnTo: pathname, notice: state.notice }
    return <Navigate to="/sign-in" replace state={request} />
  }

  return (
    <div className="account">
      <h2 tabIndex={-1}>Your account</h2>
      <p aria-live="polite">{state.kind === 'loading' && <SlowStatus text="Loading your account…" />}</p>
      {state.kind === 'failed' && (
        <>
          <Failure message={state.message} />
          <button
            type="button"
            className="secondary"
            onClick={() => {
              setState({ kind: 'loading' })
              void navigate(pathname, { replace: true }) // Opens the page again, so its heading gets the focus.
            }}
          >
            Try again
          </button>
        </>
      )}
      {state.kind === 'loaded' && (
        <dl className="details">
          <div>
            <dt>Name</dt>
            <dd>{state.user.name}</dd>
          </div>
          <div>
            <dt>Email</dt>
            <dd>{state.user.email}</dd>
          </div>
          <div>
            <dt>Account type</dt>
            <dd>{ROLES[state.user.role]}</dd>
          </div>
        </dl>
      )}
    </div>
  )
}
