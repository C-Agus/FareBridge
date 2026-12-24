import { type Ref, useEffect, useState } from 'react'
import { Required, StopField } from './StopField'
import type { FieldName, FormErrors, SearchForm as Form } from './search'

const SLOW_SEARCH_MS = 700

/** The trip search form (PLN-01). */
export function SearchForm(props: {
  form: Form
  errors: FormErrors
  /** Today in the town, or undefined while its time zone isn't known. */
  today: string | undefined
  searching: boolean
  fieldRef: (name: FieldName) => Ref<HTMLInputElement>
  onChange: (changes: Partial<Form>) => void
  onSubmit: () => void
}) {
  const { form, errors, today, searching, fieldRef, onChange, onSubmit } = props

  return (
    <form
      className="search"
      aria-labelledby="search-heading"
      noValidate // Our own messages, next to each field.
      onSubmit={(event) => {
        event.preventDefault()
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
              onChange={() => onChange({ leave: 'at', date: form.date || (today ?? '') })}
            />
            Leave at
          </label>
        </div>
        {form.leave === 'at' && (
          <div className="date-and-time">
            <WhenField
              label="Date"
              type="date"
              value={form.date}
              min={today}
              max="9999-12-31"
              error={errors.date}
              inputRef={fieldRef('date')}
              onChange={(date) => onChange({ date })}
            />
            <WhenField
              label="Time"
              type="time"
              value={form.time}
              error={errors.time}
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

function WhenField(props: {
  label: string
  type: 'date' | 'time'
  value: string
  min?: string | undefined
  max?: string
  error: string | undefined
  inputRef: Ref<HTMLInputElement>
  onChange: (value: string) => void
}) {
  const { label, type, value, min, max, error, inputRef, onChange } = props
  const id = `leave-${type}`
  return (
    <div className="field">
      <label htmlFor={id}>
        {label} <Required />
      </label>
      {error && (
        <p className="field-error" id={`${id}-error`}>
          {error}
        </p>
      )}
      <input
        id={id}
        ref={inputRef}
        type={type}
        required
        min={min}
        max={max}
        value={value}
        aria-invalid={error !== undefined}
        aria-describedby={error && `${id}-error`}
        onChange={(event) => onChange(event.target.value)}
      />
    </div>
  )
}
