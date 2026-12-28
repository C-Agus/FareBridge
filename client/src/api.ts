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

/** A ride that can be booked has a name for the API (BKG-03). */
export type OfferedLeg = Leg & { ride: string }

export type Itinerary = { legs: [OfferedLeg, ...OfferedLeg[]]; total: Money }

/** What the rider is about to pay, and who gets it (BKG-01). The shares and the fee add up to the total. */
export type Checkout = Itinerary & {
  /** The platform's rate in hundredths of a percent. */
  commissionBasisPoints: number
  operatorShares: { operator: Leg['operator']; amount: Money }[]
  platformFee: Money
  /** Goes back with the payment, so that nobody pays for something else than what they saw (D30). */
  fingerprint: string
}

/** There is no real card: the provider is a mock (BKG-02). */
export type PaymentMethod = 'TEST_CARD_APPROVED' | 'TEST_CARD_DECLINED'

/** A trip that was paid for (BKG-05). */
export type Ticket = { reference: string; legs: Leg[]; total: Money }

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

/** What booking these rides would cost now. */
export function fetchCheckout(rides: string[]): Promise<Checkout> {
  const query = new URLSearchParams(rides.map((ride) => ['ride', ride]))
  return request(`/api/checkout?${query}`, {}, (body) => (isCheckout(body) ? body : null))
}

/** Pays once for each checkout ID, however often it is sent (BKG-04). Returns the booking reference. */
export function pay(payment: {
  checkoutId: string
  rides: string[]
  fingerprint: string
  paymentMethod: PaymentMethod
}): Promise<string> {
  return request('/api/bookings', { method: 'POST', body: payment }, (body) =>
    isObject(body) && typeof body.reference === 'string' ? body.reference : null,
  )
}

/** The reference if the checkout was paid for, "pending" while that isn't known yet, or "none" if nothing was sold. */
export function fetchOutcome(checkoutId: string): Promise<{ reference: string } | 'pending' | 'none'> {
  return request(`/api/checkout/${encodeURIComponent(checkoutId)}`, {}, (body) => {
    if (!isObject(body)) return null
    if (body.status === 'CONFIRMED' && typeof body.reference === 'string') return { reference: body.reference }
    if (body.status === 'PENDING') return 'pending'
    return body.status === 'NONE' ? 'none' : null
  })
}

export function fetchTicket(reference: string): Promise<Ticket> {
  return request(`/api/bookings/${encodeURIComponent(reference)}`, {}, (body) => (isTicket(body) ? body : null))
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

function isOperator(value: unknown): value is Leg['operator'] {
  return isObject(value) && typeof value.id === 'number' && typeof value.name === 'string'
}

function isLeg(value: unknown): value is Leg {
  return (
    isObject(value) &&
    isOperator(value.operator) &&
    typeof value.mode === 'string' &&
    isStop(value.from) &&
    isStop(value.to) &&
    isDateTime(value.departure) &&
    isDateTime(value.arrival) &&
    isMoney(value.fare)
  )
}

function isOfferedLeg(value: unknown): value is OfferedLeg {
  return isObject(value) && typeof value.ride === 'string' && isLeg(value)
}

function isItinerary(value: unknown): value is Itinerary {
  return isObject(value) && isListOf(value.legs, isOfferedLeg) && value.legs.length > 0 && isMoney(value.total)
}

function isCheckout(value: unknown): value is Checkout {
  return (
    isObject(value) &&
    Number.isSafeInteger(value.commissionBasisPoints) &&
    isListOf(
      value.operatorShares,
      (share): share is Checkout['operatorShares'][number] =>
        isObject(share) && isOperator(share.operator) && isMoney(share.amount),
    ) &&
    isMoney(value.platformFee) &&
    typeof value.fingerprint === 'string' &&
    isItinerary(value)
  )
}

function isTicket(value: unknown): value is Ticket {
  return (
    isObject(value) &&
    typeof value.reference === 'string' &&
    isListOf(value.legs, isLeg) &&
    value.legs.length > 0 &&
    isMoney(value.total)
  )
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
