import type { StopInput } from './StopField'
import type { Stop } from './api'
import { type ExactTime, type LocalTime, formatDate, formatTime, nowIn } from './localTime'

/** The search form as the rider filled it in. */
export type SearchForm = {
  from: StopInput
  to: StopInput
  /** "Leave now", or "Leave at" the date and time. */
  leave: 'now' | 'at'
  date: string
  /** The date is the "today" that the form filled in, so it follows the origin. */
  dateIsDefault: boolean
  time: string
}

export type FieldName = 'from' | 'to' | 'date' | 'time'
export type FormErrors = Partial<Record<FieldName, string>>

/** A search with everything it needs, in the local time of the origin. */
export type Search = { from: Stop; to: Stop; when: LocalTime | ExactTime }

export const EMPTY_FORM: SearchForm = {
  from: { text: '', stop: null },
  to: { text: '', stop: null },
  leave: 'now',
  date: '',
  dateIsDefault: true,
  time: '',
}

/** What to correct. Without an origin nothing can be in the past, because the origin decides what time it is (D21). */
export function findErrors(form: SearchForm): FormErrors {
  const errors: FormErrors = {}
  const from = stopError(form.from, 'Required: choose the stop you leave from.')
  if (from) errors.from = from
  const to = stopError(form.to, 'Required: choose the stop you’re going to.')
  if (to) errors.to = to
  if (form.from.stop !== null && form.from.stop.id === form.to.stop?.id) {
    errors.to = 'You’re already at this stop. Choose a different one to go to.'
  }

  if (form.leave === 'at') {
    const origin = form.from.stop
    const now = origin && nowIn(origin.timeZone)
    // Browsers report an unfinished date as empty, and allow years with six digits.
    if (!/^\d{4}-\d{2}-\d{2}$/.test(form.date)) errors.date = 'Required: enter a full date.'
    else if (now !== null && form.date < now.date) {
      errors.date = `This date has passed: at ${origin?.name} it’s ${formatDate(now.date)}. Choose that date or a later one.`
    }

    if (form.time === '') errors.time = 'Required: enter a time.'
    else if (now !== null && form.date === now.date && form.time < now.time) {
      errors.time = `This time has passed: at ${origin?.name} it’s ${formatTime(now.time)}. Choose a later time, or leave now.`
    }
  }
  return errors
}

function stopError(input: StopInput, missing: string): string | null {
  if (input.stop !== null) return null
  return input.text.trim() === '' ? missing : 'Pick a stop from the suggestions.'
}
