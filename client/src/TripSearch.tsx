import { useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import { type Outcome, Results } from './Results'
import { SearchForm } from './SearchForm'
import { ApiFailure, fetchItineraries } from './api'
import { type ExactTime, nowIn } from './localTime'
import { EMPTY_FORM, type FieldName, type FormErrors, type Search, type SearchForm as Form, findErrors } from './search'

const FIELD_ORDER: FieldName[] = ['from', 'to', 'date', 'time']

/** The trip search: the form, and what the last search found (PLN-01, PLN-03, PLN-06). */
export function TripSearch() {
  const [form, setForm] = useState(EMPTY_FORM)
  const [errors, setErrors] = useState<FormErrors>({})
  const [searching, setSearching] = useState(false)
  const [outcome, setOutcome] = useState<Outcome | null>(null)
  const inputs = useRef<Partial<Record<FieldName, HTMLInputElement | null>>>({})
  const lastRequest = useRef<AbortController | null>(null)

  function change(changes: Partial<Form>) {
    // Its results would take the focus away while the rider is typing.
    lastRequest.current?.abort()
    setSearching(false)
    setForm((current) => {
      const next = { ...current, ...changes }
      if (changes.date !== undefined) next.dateIsDefault = changes.date === ''
      // Starts at today, which is only known once there is an origin, and changes with it.
      else if ((changes.leave || changes.from) && next.leave === 'at' && next.dateIsDefault) next.date = todayAt(next) ?? ''
      return next
    })
    // An error disappears when its field is changed. The two stops share one, and so do the date and time. The
    // origin decides what has passed.
    setErrors((current) => {
      const remaining = { ...current }
      if (changes.from) delete remaining.from
      if (changes.from || changes.to) delete remaining.to
      if (changes.from || changes.leave || changes.date !== undefined) delete remaining.date
      if (changes.from || changes.leave || changes.date !== undefined || changes.time !== undefined) {
        delete remaining.time
      }
      return remaining
    })
  }

  /** Shows the errors in the form and moves to the first. Returns whether there were any. */
  function refuse(found: FormErrors): boolean {
    setErrors(found)
    const first = FIELD_ORDER.find((name) => found[name] !== undefined)
    if (first === undefined) return false
    inputs.current[first]?.focus()
    return true
  }

  /** @param later the exact date and time in the form, if they came from an earlier answer */
  async function submit(submitted: Form, later?: ExactTime) {
    lastRequest.current?.abort()
    const request = new AbortController()
    lastRequest.current = request
    setSearching(false)

    if (refuse(findErrors(submitted))) return
    const { from, to } = submitted
    if (from.stop === null || to.stop === null) return // Refused above.

    const finish = (result: DistributiveOmit<Outcome, 'number'>) => {
      if (request.signal.aborted) return // A newer search replaced this one.
      setSearching(false)
      setOutcome((previous) => ({ ...result, number: (previous?.number ?? 0) + 1 }))
    }

    setSearching(true)
    try {
      const when =
        submitted.leave === 'now' ? nowIn(from.stop.timeZone) : (later ?? { date: submitted.date, time: submitted.time })
      const search: Search = { from: from.stop, to: to.stop, when }
      const result = await fetchItineraries(
        { from: search.from.id, to: search.to.id, ...when },
        request.signal,
      )
      finish({ kind: 'answered', search, result })
    } catch (error) {
      if (!(error instanceof ApiFailure)) console.error('The search failed unexpectedly', error)
      finish({ kind: 'failed', message: messageFor(error) })
    }
  }

  function searchLater({ from, to }: Search, when: ExactTime) {
    // The form changes too, so that it always says what was searched.
    const later: Form = {
      from: { text: from.name, stop: from },
      to: { text: to.name, stop: to },
      leave: 'at',
      date: when.date,
      dateIsDefault: false,
      time: when.time,
    }
    // At once, because a refused search moves the focus to the date or time, which may not be on the page yet.
    flushSync(() => setForm(later))
    void submit(later, when)
  }

  return (
    <div className="trip-search">
      <SearchForm
        form={form}
        errors={errors}
        today={todayAt(form)}
        searching={searching}
        fieldRef={(name) => (input) => {
          inputs.current[name] = input
        }}
        onChange={change}
        onSubmit={() => void submit(form)}
      />
      <div className="results">
        {outcome === null ? (
          <p className="hint">Pick two stops to see the direct trips that leave within three hours.</p>
        ) : (
          <Results key={outcome.number} outcome={outcome} onSearchLater={searchLater} />
        )}
      </div>
    </div>
  )
}

/** The date at the origin, if there is one. */
function todayAt(form: Form): string | undefined {
  return form.from.stop === null ? undefined : nowIn(form.from.stop.timeZone).date
}

/** Omit on each member of a union, instead of on what they have in common. */
type DistributiveOmit<T, K extends PropertyKey> = T extends unknown ? Omit<T, K> : never

function messageFor(error: unknown): string {
  if (!(error instanceof ApiFailure)) return 'Something unexpected happened. Try again in a moment.'
  // The API's message names the stop by its ID, which a rider never sees.
  if (error.code === 'UNKNOWN_STOP') return 'One of these stops no longer exists. Pick both stops again.'
  return error.message
}
