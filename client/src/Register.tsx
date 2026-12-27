import { Link, useLocation } from 'react-router'
import { AccountForm, type Errors, type Values } from './AccountForm'
import { register } from './api'

// The API has the same limits (`Passwords`), and has the last word.
const SHORTEST_PASSWORD = 12
const LONGEST_PASSWORD = 128

/** Creating a rider's account, which also signs in (ACC-01). */
export function Register() {
  const { state } = useLocation()
  return (
    <AccountForm
      heading="Create an account"
      action="Create account"
      sending="Creating your account…"
      news="Your account is ready, and you’re signed in."
      withName
      passwordHint={`Use ${SHORTEST_PASSWORD} to ${LONGEST_PASSWORD} characters. A few random words work well.`}
      passwordKind="new-password"
      findErrors={findErrors}
      send={register}
    >
      Already have an account?{' '}
      <Link to="/sign-in" state={state}>
        Sign in
      </Link>
    </AccountForm>
  )
}

function findErrors({ name, email, password }: Values): Errors {
  const errors: Errors = {}
  if (name.trim() === '') errors.name = 'Required: enter your name.'
  if (email === '') errors.email = 'Required: enter your email address.'
  else if (!/^[^@\s]+@[^@\s]+$/.test(email)) errors.email = 'Enter an address like name@example.com.'
  // Counts an emoji as one character, as the API does.
  const length = [...password].length
  if (length === 0) errors.password = 'Required: choose a password.'
  else if (length < SHORTEST_PASSWORD) errors.password = `Use at least ${SHORTEST_PASSWORD} characters.`
  else if (length > LONGEST_PASSWORD) errors.password = `Use at most ${LONGEST_PASSWORD} characters.`
  return errors
}
