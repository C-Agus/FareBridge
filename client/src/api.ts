/** Requests to the API. Every reply is checked, because a proxy or an older API can answer with anything. */

/** The time zone is an IANA name, such as "America/New_York". */
export type Stop = { id: number; name: string; description: string | null; timeZone: string }

/** Whole cents, never a fraction of a dollar (NFR-03). */
export type Money = { cents: number; currency: string }

/** Each time is local to its own stop, with its offset from UTC, such as "2027-01-04T09:05:00-05:00" (D22). */
export type Leg = {
  operator: { id: number; name: string }
  mode: string
  from: Stop
  to: Stop
  departure: string
  arrival: string
  fare: Money
}

export type Itinerary = { legs: [Leg, ...Leg[]]; total: Money }

/** What was found, and the departure times that the search covered, in the local time of the origin. */
export type SearchResult = { window: { from: string; until: string }; itineraries: Itinerary[] }

/** A request that got no usable answer. The message is for the rider. */
export class ApiFailure extends Error {
  readonly code: string | null

  constructor(message: string, code: string | null = null) {
    super(message)
    this.code = code
  }
}

const TIMEOUT_MS = 10_000
const UNREACHABLE = 'FareBridge can’t be reached. Check your connection, then try again.'
const UNUSABLE = 'FareBridge isn’t working right now. Try again in a moment.'

export function fetchStops(name: string, signal: AbortSignal): Promise<Stop[]> {
  return get(`/api/stops?${new URLSearchParams({ name })}`, signal, (body) =>
    isObject(body) && isListOf(body.stops, isStop) ? body.stops : null,
  )
}

export function fetchItineraries(
  search: { from: number; to: number; date: string; time: string; offset?: string },
  signal: AbortSignal,
): Promise<SearchResult> {
  const query = new URLSearchParams({
    from: String(search.from),
    to: String(search.to),
    date: search.date,
    time: search.time,
  })
  if (search.offset !== undefined) query.set('offset', search.offset)
  return get(`/api/itineraries?${query}`, signal, (body) => (isSearchResult(body) ? body : null))
}

/** @param read returns null if the body isn't what it should be */
async function get<T>(path: string, signal: AbortSignal, read: (body: unknown) => T | null): Promise<T> {
  let response: Response
  try {
    response = await fetch(path, { signal: AbortSignal.any([signal, AbortSignal.timeout(TIMEOUT_MS)]) })
  } catch (error) {
    if (!signal.aborted) console.error(`No answer from ${path}`, error)
    throw new ApiFailure(UNREACHABLE)
  }

  let body: unknown
  let result: T | null = null
  try {
    body = await response.json()
    if (response.ok) result = read(body)
  } catch (error) {
    if (!signal.aborted) console.error(`Could not read the answer from ${path}`, error)
  }
  if (result !== null) return result

  if (!signal.aborted) console.error(`Unusable answer from ${path}`, response.status, body)
  // The API's own errors have a message for people (NFR-09). Anything else gets a general one.
  if (!response.ok && isObject(body) && typeof body.code === 'string' && typeof body.message === 'string') {
    throw new ApiFailure(body.message, body.code)
  }
  throw new ApiFailure(UNUSABLE)
}

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}

function isListOf<T>(value: unknown, isItem: (item: unknown) => item is T): value is T[] {
  return Array.isArray(value) && value.every(isItem)
}

function isStop(value: unknown): value is Stop {
  return (
    isObject(value) &&
    typeof value.id === 'number' &&
    typeof value.name === 'string' &&
    (value.description === null || typeof value.description === 'string') &&
    isTimeZone(value.timeZone)
  )
}

/** Also false for a zone that this browser doesn't know. Guessing its time could search the wrong day. */
function isTimeZone(value: unknown): value is string {
  if (typeof value !== 'string') return false
  try {
    new Intl.DateTimeFormat('en-US', { timeZone: value })
    return true
  } catch (error) {
    console.error(`This browser doesn’t know the time zone ${value}`, error)
    return false
  }
}

function isMoney(value: unknown): value is Money {
  return isObject(value) && Number.isSafeInteger(value.cents) && typeof value.currency === 'string'
}

function isDateTime(value: unknown): value is string {
  return typeof value === 'string' && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(Z|[+-]\d{2}:\d{2})$/.test(value)
}

function isLeg(value: unknown): value is Leg {
  return (
    isObject(value) &&
    isObject(value.operator) &&
    typeof value.operator.id === 'number' &&
    typeof value.operator.name === 'string' &&
    typeof value.mode === 'string' &&
    isStop(value.from) &&
    isStop(value.to) &&
    isDateTime(value.departure) &&
    isDateTime(value.arrival) &&
    isMoney(value.fare)
  )
}

function isItinerary(value: unknown): value is Itinerary {
  return isObject(value) && isListOf(value.legs, isLeg) && value.legs.length > 0 && isMoney(value.total)
}

function isSearchResult(value: unknown): value is SearchResult {
  return (
    isObject(value) &&
    isObject(value.window) &&
    isDateTime(value.window.from) &&
    isDateTime(value.window.until) &&
    isListOf(value.itineraries, isItinerary)
  )
}
