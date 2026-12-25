import { type Ref, useEffect, useState } from 'react'
import { FieldLabel, StopField } from './StopField'
import type { FieldName, FormErrors, SearchForm as Form } from './search'

const SLOW_SEARCH_MS = 700

/** The trip search form (PLN-01). */
export function SearchForm(props: {
  form: Form
  errors: FormErrors
  /** Today at the origin, or undefined while there is none. */
  today: string | undefined
  searching: boolean
  fieldRef: (name: FieldName) => Ref<HTMLInputElement>
  onChange: (changes: Partial<Form>) => void
  onSubmit: () => void
}) {
  const { form, errors, today, searching, fieldRef, onChange, onSubmit } = props
  const [attempt, setAttempt] = useState(0)

  return (
    <form
      className="search"
      aria-labelledby="search-heading"
      noValidate // Our own messages, next to each field.
      onSubmit={(event) => {
        event.preventDefault()
        setAttempt((current) => current + 1)
        onSubmit()
      }}
    >
      <h2 id="search-heading">Where to?</h2>
      <StopField
        label="From"
        value={form.from}
        error={errors.from}
        inputRef={fieldRef('from')}
        onChange={(from) => onChange({ from })}
      />
      <StopField
        label="To"
        value={form.to}
        error={errors.to}
        inputRef={fieldRef('to')}
        onChange={(to) => onChange({ to })}
      />
      <fieldset>
        <legend>When</legend>
        <div className="choices">
          <label className="choice">
            <input type="radio" name="leave" checked={form.leave === 'now'} onChange={() => onChange({ leave: 'now' })} />
            Leave now
          </label>
          <label className="choice">
            <input
              type="radio"
              name="leave"
              checked={form.leave === 'at'}
              onChange={() => onChange({ leave: 'at' })}
            />
            Leave at
          </label>
        </div>
        <WhenError id="leave-date-error" error={errors.date} attempt={attempt} />
        <WhenError id="leave-time-error" error={errors.time} attempt={attempt} />
        {form.leave === 'at' && (
          <div className="date-and-time">
            <WhenField
              label="Date"
              type="date"
              value={form.date}
              min={today}
              max="9999-12-31"
              invalid={errors.date !== undefined}
              inputRef={fieldRef('date')}
              onChange={(date) => onChange({ date })}
            />
            <WhenField
              label="Time"
              type="time"
              value={form.time}
              invalid={errors.time !== undefined}
              inputRef={fieldRef('time')}
              onChange={(time) => onChange({ time })}
            />
          </div>
        )}
      </fieldset>
      <button type="submit" className="primary">
        Find trips
      </button>
      <p aria-live="polite">{searching && <Searching />}</p>
    </form>
  )
}

/** Only for a slow search. Otherwise a screen reader would say it after the results, which arrive first. */
function Searching() {
  const [slow, setSlow] = useState(false)
  useEffect(() => {
    const timer = setTimeout(() => setSlow(true), SLOW_SEARCH_MS)
    return () => clearTimeout(timer)
  }, [])
  return slow && <span className="field-status">Searching…</span>
}

/**
 * The error of the date or time: a live region that is always on the page, which Orca reads once. It reads the label or
 * description of a date field twice, because the browser puts another field inside it, for the month (D22).
 */
function WhenError({ id, error, attempt }: { id: string; error: string | undefined; attempt: number }) {
  // Orca ignores an announcement with the same text as the last one, so a repeated mistake would be silent. Every second
  // attempt ends in a space that is neither seen nor read.
  const text = attempt % 2 === 0 ? error : `${error}\u00a0`
  return (
    <div id={id} aria-live="polite">
      {error && (
        <p key={attempt} className="field-error">
          {text}
        </p>
      )}
    </div>
  )
}

function WhenField(props: {
  label: string
  type: 'date' | 'time'
  value: string
  min?: string | undefined
  max?: string
  invalid: boolean
  inputRef: Ref<HTMLInputElement>
  onChange: (value: string) => void
}) {
  const { label, type, value, min, max, invalid, inputRef, onChange } = props
  const id = `leave-${type}`
  return (
    <div className="field">
      <FieldLabel htmlFor={id} text={label} />
      <input
        id={id}
        ref={inputRef}
        type={type}
        required
        min={min}
        max={max}
        value={value}
        aria-invalid={invalid}
        aria-errormessage={invalid ? `${id}-error` : undefined}
        onChange={(event) => onChange(event.target.value)}
      />
    </div>
  )
}
