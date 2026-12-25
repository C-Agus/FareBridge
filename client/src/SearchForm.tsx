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
  // How often each error was announced. Sending the form can also move the focus to a field, and that must count once:
  // both set the same number, because neither uses the updated one.
  const [dateCount, setDateCount] = useState(0)
  const [timeCount, setTimeCount] = useState(0)
  const announceDate = () => setDateCount(dateCount + 1)
  const announceTime = () => setTimeCount(timeCount + 1)

  return (
    <form
      className="search"
      aria-labelledby="search-heading"
      noValidate // Our own messages, next to each field.
      onSubmit={(event) => {
        event.preventDefault()
        announceDate()
        announceTime()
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
        <WhenError id="leave-date-error" error={errors.date} count={dateCount} />
        <WhenError id="leave-time-error" error={errors.time} count={timeCount} />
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
              onFocus={announceDate}
              onChange={(date) => onChange({ date })}
            />
            <WhenField
              label="Time"
              type="time"
              value={form.time}
              invalid={errors.time !== undefined}
              inputRef={fieldRef('time')}
              onFocus={announceTime}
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
function WhenError({ id, error, count }: { id: string; error: string | undefined; count: number }) {
  // Orca ignores an announcement with the same text as the last one, so a repeated error would be silent. Every second
  // one ends in a space that is neither seen nor read.
  const text = count % 2 === 0 ? error : `${error}\u00a0`
  return (
    <div id={id} aria-live="polite">
      {error && (
        <p key={count} className="field-error">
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
  /** Announces the error again when the rider comes back to the field. */
  onFocus: () => void
  onChange: (value: string) => void
}) {
  const { label, type, value, min, max, invalid, inputRef, onFocus, onChange } = props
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
        onFocus={onFocus}
        onChange={(event) => onChange(event.target.value)}
      />
    </div>
  )
}
