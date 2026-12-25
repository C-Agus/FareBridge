/** Stand-in replies from the API, for the tests here and in browser/. The shapes match the API's own tests. */
import type { Itinerary, SearchResult, Stop } from './api'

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
