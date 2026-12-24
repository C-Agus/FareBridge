import type { StopInput } from './StopField'
import type { Stop } from './api'
import type { TownTime } from './townTime'

/** The search form as the rider filled it in. */
export type SearchForm = {
  from: StopInput
  to: StopInput
  /** "Leave now", or "Leave at" the date and time. */
  leave: 'now' | 'at'
  date: string
  time: string
}

export type FieldName = 'from' | 'to' | 'date' | 'time'
export type FormErrors = Partial<Record<FieldName, string>>

/** A search with everything it needs, in the town's time. */
export type Search = { from: Stop; to: Stop; when: TownTime }

export const EMPTY_FORM: SearchForm = {
  from: { text: '', stop: null },
  to: { text: '', stop: null },
  leave: 'now',
  date: '',
  time: '',
}

/** @param now in the town, or null if its time zone isn't known yet, which skips the checks for the past */
export function findErrors(form: SearchForm, now: TownTime | null): FormErrors {
  const errors: FormErrors = {}
  const from = stopError(form.from, 'Required: choose the stop you leave from.')
  if (from) errors.from = from
  const to = stopError(form.to, 'Required: choose the stop you’re going to.')
  if (to) errors.to = to
  if (form.from.stop !== null && form.from.stop.id === form.to.stop?.id) {
    errors.to = 'You’re already at this stop. Choose a different one to go to.'
  }

  if (form.leave === 'at') {
    // Browsers report an unfinished date as empty, and allow years with six digits.
    if (!/^\d{4}-\d{2}-\d{2}$/.test(form.date)) errors.date = 'Required: enter a full date.'
    else if (now !== null && form.date < now.date) errors.date = 'This date has passed. Choose today or a later date.'

    if (form.time === '') errors.time = 'Required: enter a time.'
    else if (now !== null && form.date === now.date && form.time < now.time) {
      errors.time = 'This time has passed today. Choose a later time, or leave now.'
    }
  }
  return errors
}

function stopError(input: StopInput, missing: string): string | null {
  if (input.stop !== null) return null
  return input.text.trim() === '' ? missing : 'Pick a stop from the suggestions.'
}
