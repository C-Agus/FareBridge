/** Stand-in replies from the API, for the tests here and in browser/. The shapes match the API's own tests. */
import type { Itinerary, SearchResult, Stop, User } from './api'

export const HOME: Stop = { id: 1, name: 'Home', description: 'Maple Street, residential side', timeZone: 'America/New_York' }
export const CAMPUS: Stop = { id: 3, name: 'Campus', description: 'College Avenue, main gate', timeZone: 'America/New_York' }
export const CLINIC: Stop = { id: 5, name: 'Clinic', description: null, timeZone: 'America/New_York' }
/** Enough stops to fill the list of suggestions, which then scrolls. */
export const TEN_STOPS: Stop[] = Array.from({ length: 10 }, (_, i) => ({
  id: 100 + i,
  name: `Oak Street ${i}`,
  description: 'Beside the park',
  timeZone: 'America/New_York',
}))
/** Two stops with one name, which only their descriptions tell apart. */
export const MAIN_NORTH: Stop = { id: 7, name: 'Main St', description: 'Northbound side', timeZone: 'America/New_York' }
export const MAIN_SOUTH: Stop = { id: 8, name: 'Main St', description: null, timeZone: 'America/New_York' }
/** An hour behind the others. */
export const PENSACOLA: Stop = { id: 9, name: 'Pensacola', description: null, timeZone: 'America/Chicago' }

export const STOPS = [HOME, CAMPUS, CLINIC, MAIN_NORTH, MAIN_SOUTH, PENSACOLA, ...TEN_STOPS]

export function suggest(name: string): Stop[] {
  return STOPS.filter((stop) => stop.name.toLowerCase().includes(name.toLowerCase()))
}

/** The answer to a search in New York in the winter, when it is five hours behind UTC. */
export function answer(query: URLSearchParams, itineraries: Itinerary[]): SearchResult {
  const start = `${query.get('date')}T${query.get('time')}:00`
  const end = new Date(Date.parse(`${start}Z`) + 3 * 60 * 60_000).toISOString().slice(0, 19)
  return { window: { from: `${start}-05:00`, until: `${end}-05:00` }, itineraries }
}

/** The times need an offset, such as "2027-01-04T09:05:00-05:00". */
export function trip(departure: string, arrival: string, cents = 200, from = HOME, to = CAMPUS): Itinerary {
  const fare = { cents, currency: 'USD' }
  return {
    legs: [
      { operator: { id: 1, name: 'Willowbend Bus' }, mode: 'BUS', from, to, departure, arrival, fare },
    ],
    total: fare,
  }
}

export const RIDER: User = { name: 'Dana Reyes', email: 'dana@example.com', role: 'RIDER' }

/** The API's errors about accounts, with their status. */
export const NOT_SIGNED_IN = refusal(401, 'NOT_SIGNED_IN', 'Sign in to continue')
export const SESSION_EXPIRED = refusal(401, 'SESSION_EXPIRED', 'Your session has expired. Sign in again to continue')
export const WRONG_CREDENTIALS = refusal(401, 'WRONG_CREDENTIALS', 'Email or password is incorrect')
export const TOO_MANY_ATTEMPTS = refusal(
  429,
  'TOO_MANY_ATTEMPTS',
  'Too many failed attempts to sign in with this email address. Try again in 15 minutes',
)
export const ACCOUNT_NOT_CREATED = refusal(
  409,
  'ACCOUNT_NOT_CREATED',
  'We can\'t create an account with these details. If you already have one, sign in',
)
export const UNVERIFIED_REQUEST = refusal(
  403,
  'UNVERIFIED_REQUEST',
  'We couldn\'t verify this request. Reload the page and try again',
)
export const SERVER_ERROR = refusal(500, 'INTERNAL_SERVER_ERROR', 'Something went wrong on our side')

function refusal(status: number, code: string, message: string) {
  return { status, json: { code, message } }
}
