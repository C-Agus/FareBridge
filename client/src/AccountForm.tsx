import { type ReactNode, useId, useRef, useState } from 'react'
import { Navigate, useLocation } from 'react-router'
import { Failure } from './Failure'
import { SlowStatus } from './SlowStatus'
import { FieldLabel } from './StopField'
import { type User, messageFor } from './api'
import { usePageTitle } from './page'
import { useSession } from './session'

export type FieldName = 'name' | 'email' | 'password'
export type Values = Record<FieldName, string>
export type Errors = Partial<Values>

const FIELD_ORDER: FieldName[] = ['name', 'email', 'password']

/** What a page can pass on when it sends the user to sign in. Only this website can set it, not a link to it. */
export type SignInRequest = { returnTo: string; notice: string }

/** The form to sign in or to create an account. Leaves once somebody is signed in. */
export function AccountForm(props: {
  heading: string
  /** What the button says. */
  action: string
  /** What to say while waiting for the API. */
  sending: string
  news: string
  withName?: boolean
  passwordHint?: string
  /** Lets a password manager offer a saved password, or a new one. */
  passwordKind: 'current-password' | 'new-password'
  findErrors: (values: Values) => Errors
  send: (values: Values) => Promise<User>
  /** The way to the other form. */
  children: ReactNode
}) {
  const { heading, action, sending, news, withName, passwordHint, passwordKind, findErrors, send, children } = props
  usePageTitle(heading)
  const id = useId()
  const session = useSession()
  const request = signInRequest(useLocation().state)
  const [values, setValues] = useState<Values>({ name: '', email: '', password: '' })
  const [errors, setErrors] = useState<Errors>({})
  const [showPassword, setShowPassword] = useState(false)
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState<{ message: string; number: number } | null>(null)
  // An error in the field that already has the focus. Orca reads a label when its field gets the focus, not when it changes.
  const [repeated, setRepeated] = useState({ error: '', number: 0 })
  const inputs = useRef<Partial<Record<FieldName, HTMLInputElement | null>>>({})

  // Also for someone who was already signed in.
  if (session.user) return <Navigate to={request?.returnTo ?? '/'} replace />

  async function submit() {
    if (busy) return
    const found = findErrors(values)
    setErrors(found)
    setRepeated({ ...repeated, error: '' })
    const first = FIELD_ORDER.find((name) => found[name] !== undefined)
    if (first !== undefined) {
      setFailure(null)
      const input = inputs.current[first]
      if (input === document.activeElement) setRepeated({ error: found[first] ?? '', number: repeated.number + 1 })
      input?.focus()
      return
    }
    setShowPassword(false) // Browsers remember what was typed in a field that isn't for a password.
    setBusy(true)
    try {
      session.change(await send(values), news)
    } catch (error) {
      const message = messageFor(error)
      setFailure((previous) => ({ message, number: (previous?.number ?? 0) + 1 }))
    } finally {
      setBusy(false)
    }
  }

  const field = (name: FieldName) => ({
    id: `${id}-${name}`,
    ref: (input: HTMLInputElement | null) => {
      inputs.current[name] = input
    },
    required: true,
    'aria-invalid': errors[name] !== undefined,
    value: values[name],
    onChange: (event: { target: { value: string } }) => {
      setValues({ ...values, [name]: event.target.value })
      setErrors({ ...errors, [name]: undefined })
    },
  })

  const notice = failure === null ? request?.notice : undefined

  return (
    <form
      className="sign"
      aria-labelledby={`${id}-heading`}
      noValidate // Our own messages, next to each field.
      onSubmit={(event) => {
        event.preventDefault()
        void submit()
      }}
    >
      <h2 id={`${id}-heading`} tabIndex={-1} aria-describedby={notice ? `${id}-notice` : undefined}>
        {heading}
      </h2>
      {notice && (
        <p id={`${id}-notice`} className="notice">
          {notice}
        </p>
      )}
      {failure && <Failure key={failure.number} message={failure.message} />}
      <p className="visually-hidden" aria-live="polite">
        {/* Orca skips the same text the second time, so every second one ends in a space that it doesn't read (D22). */}
        {repeated.error && (repeated.number % 2 === 0 ? repeated.error : `${repeated.error}\u00a0`)}
      </p>
      {withName && (
        <div className="field">
          <FieldLabel htmlFor={`${id}-name`} text="Name" error={errors.name} />
          <input {...field('name')} type="text" autoComplete="name" />
        </div>
      )}
      <div className="field">
        <FieldLabel htmlFor={`${id}-email`} text="Email" error={errors.email} />
        {/* The address is the user name, which is how a password manager stores it. */}
        <input {...field('email')} type="email" autoComplete="username" />
      </div>
      <div className="field">
        <FieldLabel htmlFor={`${id}-password`} text="Password" error={errors.password} />
        {passwordHint && (
          <p id={`${id}-password-hint`} className="field-hint">
            {passwordHint}
          </p>
        )}
        <input
          {...field('password')}
          type={showPassword ? 'text' : 'password'}
          autoComplete={passwordKind}
          autoCapitalize="none"
          spellCheck={false} // Some browsers send the text of a field to a spelling service.
          aria-describedby={passwordHint ? `${id}-password-hint` : undefined}
        />
        <label className="choice">
          <input type="checkbox" checked={showPassword} onChange={() => setShowPassword(!showPassword)} />
          Show password
        </label>
      </div>
      <button type="submit" className="primary">
        {action}
      </button>
      <p aria-live="polite">{busy && <SlowStatus text={sending} />}</p>
      <p>{children}</p>
    </form>
  )
}

function signInRequest(state: unknown): SignInRequest | null {
  // The browser keeps it with the page's history, also after an update of the client that changes its shape.
  if (typeof state !== 'object' || state === null) return null
  const { returnTo, notice } = state as Partial<Record<string, unknown>>
  return typeof returnTo === 'string' && typeof notice === 'string' ? { returnTo, notice } : null
}
