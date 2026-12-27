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

export type Role = 'RIDER' | 'OPERATOR_STAFF' | 'PLATFORM_ADMIN'

/** The account that is signed in (ACC-02). */
export type User = { name: string; email: string; role: Role }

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
  return request(
    `/api/stops?${new URLSearchParams({ name })}`,
    { signal },
    (body) => (isObject(body) && isListOf(body.stops, isStop) ? body.stops : null),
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
  return request(`/api/itineraries?${query}`, { signal }, (body) => (isSearchResult(body) ? body : null))
}

/** Who is signed in. Fails with a code that `isSignedOut` knows if nobody is. */
export function fetchUser(): Promise<User> {
  return request('/api/session', {}, readUser)
}

/** Creates a rider's account and signs in (ACC-01). */
export function register(account: { name: string; email: string; password: string }): Promise<User> {
  return request('/api/accounts', { method: 'POST', body: account }, readUser)
}

export function signIn(credentials: { email: string; password: string }): Promise<User> {
  return request('/api/session', { method: 'POST', body: credentials }, readUser)
}

export async function signOut(): Promise<void> {
  try {
    await request('/api/session', { method: 'DELETE' }, (body) => (body === undefined ? true : null))
  } catch (error) {
    if (!isSignedOut(error)) throw error // Otherwise the session had already ended, which is what the user wants.
  }
}

/** Whether a request failed because nobody is signed in, or not any more (NFR-11). */
export function isSignedOut(error: unknown): error is ApiFailure {
  return error instanceof ApiFailure && (error.code === 'NOT_SIGNED_IN' || error.code === 'SESSION_EXPIRED')
}

/** What to tell the user about a request that failed. */
export function messageFor(error: unknown): string {
  if (error instanceof ApiFailure) return error.message
  console.error('A request failed unexpectedly', error)
  return 'Something unexpected happened. Try again in a moment.'
}

type Options = { method?: 'POST' | 'DELETE'; body?: object; signal?: AbortSignal }

/** @param read returns null if the body isn't what it should be. The body is undefined if the reply has none. */
async function request<T>(path: string, options: Options, read: (body: unknown) => T | null): Promise<T> {
  const { method = 'GET', signal } = options
  const headers = new Headers()
  if (options.body !== undefined) headers.set('Content-Type', 'application/json')
  if (method !== 'GET') headers.set('X-XSRF-TOKEN', forgeryToken())
  const timeout = AbortSignal.timeout(TIMEOUT_MS)

  let response: Response
  try {
    response = await fetch(path, {
      method,
      headers,
      body: options.body === undefined ? null : JSON.stringify(options.body),
      signal: signal === undefined ? timeout : AbortSignal.any([signal, timeout]),
    })
  } catch (error) {
    if (!signal?.aborted) console.error(`No answer from ${path}`, error)
    throw new ApiFailure(UNREACHABLE)
  }

  let body: unknown
  let result: T | null = null
  try {
    if (response.status !== 204) body = await response.json()
    if (response.ok) result = read(body)
  } catch (error) {
    if (!signal?.aborted) console.error(`Could not read the answer from ${path}`, error)
  }
  if (result !== null) return result

  // The API's own errors have a message for people (NFR-09). Anything else gets a general one.
  const failure =
    !response.ok && isObject(body) && typeof body.code === 'string' && typeof body.message === 'string'
      ? new ApiFailure(body.message, body.code)
      : null
  // That nobody is signed in is an ordinary answer.
  if (!signal?.aborted && !isSignedOut(failure)) console.error(`Unusable answer from ${path}`, response.status, body)
  if (failure !== null) throw failure
  throw new ApiFailure(UNUSABLE)
}

/**
 * The value of a cookie that the API sets with every reply. Repeating it in a header proves that the request comes from
 * this website, because another one can't read the cookie (NFR-12).
 */
function forgeryToken(): string {
  return /(?:^|; )XSRF-TOKEN=([^;]*)/.exec(document.cookie)?.[1] ?? ''
}

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}

function isListOf<T>(value: unknown, isItem: (item: unknown) => item is T): value is T[] {
  return Array.isArray(value) && value.every(isItem)
}

function readUser(body: unknown): User | null {
  if (!isObject(body) || typeof body.name !== 'string' || typeof body.email !== 'string') return null
  const { name, email, role } = body
  return role === 'RIDER' || role === 'OPERATOR_STAFF' || role === 'PLATFORM_ADMIN' ? { name, email, role } : null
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
