import { Link, useLocation } from 'react-router'
import { AccountForm, type Errors, type Values } from './AccountForm'
import { signIn } from './api'

/** Signing in, for every role (ACC-02). */
export function SignIn() {
  const { state } = useLocation()
  return (
    <AccountForm
      heading="Sign in"
      action="Sign in"
      sending="Signing in…"
      news="You’re signed in."
      passwordKind="current-password"
      findErrors={findErrors}
      send={({ email, password }) => signIn({ email, password })}
    >
      New to FareBridge?{' '}
      <Link to="/register" state={state}>
        Create an account
      </Link>
    </AccountForm>
  )
}

/** Only what is missing. The API answers anything else that is wrong with one message, on purpose (ACC-02). */
function findErrors({ email, password }: Values): Errors {
  const errors: Errors = {}
  if (email === '') errors.email = 'Required: enter your email address.'
  if (password === '') errors.password = 'Required: enter your password.'
  return errors
}
