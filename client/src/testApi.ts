/** Stand-in replies from the API, for the tests here and in browser/. The shapes match the API's own tests. */
import type { Itinerary, Stop } from './api'

export const HOME: Stop = { id: 1, name: 'Home', description: 'Maple Street, residential side' }
export const CAMPUS: Stop = { id: 3, name: 'Campus', description: 'College Avenue, main gate' }
export const CLINIC: Stop = { id: 5, name: 'Clinic', description: null }
/** Enough stops to fill the list of suggestions, which then scrolls. */
export const TEN_STOPS: Stop[] = Array.from({ length: 10 }, (_, i) => ({
  id: 100 + i,
  name: `Oak Street ${i}`,
  description: 'Beside the park',
}))
/** Two stops with one name, which only their descriptions tell apart. */
export const MAIN_NORTH: Stop = { id: 7, name: 'Main St', description: 'Northbound side' }
export const MAIN_SOUTH: Stop = { id: 8, name: 'Main St', description: null }

export const STOPS = [HOME, CAMPUS, CLINIC, MAIN_NORTH, MAIN_SOUTH, ...TEN_STOPS]

export function suggest(name: string): Stop[] {
  return STOPS.filter((stop) => stop.name.toLowerCase().includes(name.toLowerCase()))
}

export function trip(departure: string, arrival: string, cents = 200): Itinerary {
  const fare = { cents, currency: 'USD' }
  return {
    legs: [
      { operator: { id: 1, name: 'Willowbend Bus' }, mode: 'BUS', from: HOME, to: CAMPUS, departure, arrival, fare },
    ],
    total: fare,
  }
}
