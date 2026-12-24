import { type ReactNode, useEffect, useRef } from 'react'
import type { Itinerary, Leg, Stop } from './api'
import { formatMoney, stopInWords } from './format'
import type { Search } from './search'
import { type TownTime, addHours, dayNote, formatDate, formatDuration, formatTime, fromApi, minutesBetween } from './townTime'

/** What a search ended with. The number tells two searches apart. */
export type Outcome = { number: number } & (
  | { kind: 'answered'; search: Search; itineraries: Itinerary[] }
  | { kind: 'failed'; message: string }
)

/** How far ahead the API searches, both ends included (D19). */
const WINDOW_HOURS = 3

export function Results({ outcome, onSearchLater }: { outcome: Outcome; onSearchLater: (search: Search) => void }) {
  if (outcome.kind === 'failed') {
    return (
      <Panel heading="The search didn’t work">
        <p>{outcome.message}</p>
        <p>What you entered is still in the form.</p>
      </Panel>
    )
  }

  const { search, itineraries } = outcome
  const end = addHours(search.when, WINDOW_HOURS)
  const count = itineraries.length

  return (
    <Panel
      heading={count === 0 ? 'No direct trips found' : `${count} direct ${count === 1 ? 'trip' : 'trips'} found`}
    >
      <p className="visually-hidden">{searchInWords(search, end)}</p>
      <dl className="journey" aria-hidden="true">
        <dt>From</dt>
        <dd>
          <StopLabel stop={search.from} />
        </dd>
        <dt>To</dt>
        <dd>
          <StopLabel stop={search.to} />
        </dd>
        <dt>Leaving</dt>
        <dd>
          <span className="stop-name">{formatDate(search.when.date)}</span>
          <span className="stop-description">
            between {formatTime(search.when.time)} and {formatTime(end.time)}
            {note(end.date, search)}
          </span>
        </dd>
      </dl>
      {count === 0 ? (
        <>
          <p>
            FareBridge can only find trips that one operator runs the whole way. If none does, a later search
            won’t find one either.
          </p>
          <button type="button" className="secondary" onClick={() => onSearchLater({ ...search, when: end })}>
            Search three hours later,{' '}
            <span className="unbroken">
              from {formatTime(end.time)}
              {note(end.date, search)}
            </span>
          </button>
        </>
      ) : (
        <ol className="itineraries">
          {itineraries.map((itinerary, index) => (
            // The list never changes after it is shown, and an itinerary has no ID.
            <li key={index} className="itinerary">
              <p className="visually-hidden">{inWords(itinerary, search)}</p>
              <div className="legs" aria-hidden="true">
                {itinerary.legs.map((leg, position) => (
                  <LegStrip key={position} leg={leg} search={search} />
                ))}
              </div>
              <p className="fare" aria-hidden="true">
                {formatMoney(itinerary.total)}
              </p>
            </li>
          ))}
        </ol>
      )}
    </Panel>
  )
}

/** Takes the focus when it appears, so that keyboard and screen reader users, and small screens, get to it. */
function Panel({ heading, children }: { heading: string; children: ReactNode }) {
  const headingRef = useRef<HTMLHeadingElement>(null)
  useEffect(() => headingRef.current?.focus(), [])
  return (
    <section>
      <h2 ref={headingRef} tabIndex={-1}>
        {heading}
      </h2>
      {children}
    </section>
  )
}

/** The search as a sentence, for screen readers. Orca reads the list beside it as "Home description value". */
function searchInWords(search: Search, end: TownTime): string {
  const { from, to, when } = search
  const until = `${formatTime(end.time)}${note(end.date, search)}`
  return `From ${stopInWords(from)}, to ${stopInWords(to)}. Leaving ${formatDate(when.date)}, between ${formatTime(when.time)} and ${until}.`
}

/**
 * The itinerary as sentences, for screen readers. They would read the drawing below in many short pieces, such as
 * "Leaves", "9:05 AM" and "Home".
 */
function inWords({ legs, total }: Itinerary, search: Search): string {
  const rides = legs.map((leg) => {
    const departure = fromApi(leg.departure)
    const arrival = fromApi(leg.arrival)
    const leaves = `Leaves ${leg.from.name} at ${formatTime(departure.time)}${note(departure.date, search)}`
    const arrives = `arrives at ${leg.to.name} at ${formatTime(arrival.time)}${note(arrival.date, search)}`
    const duration = formatDuration(minutesBetween(departure, arrival))
    return `${leaves}, ${arrives}. ${modeName(leg.mode)} by ${leg.operator.name}, ${duration}.`
  })
  return `${rides.join(' ')} Fare ${formatMoney(total)}.`
}

/** One ride, drawn like the line on a route map: where it leaves, who runs it, where it arrives. */
function LegStrip({ leg, search }: { leg: Leg; search: Search }) {
  const departure = fromApi(leg.departure)
  const arrival = fromApi(leg.arrival)
  return (
    <div className="leg">
      <p className="call">
        <span className="call-time">
          {formatTime(departure.time)}
          <DayNote text={note(departure.date, search)} />
        </span>
        <span className="call-stop">{leg.from.name}</span>
      </p>
      <p className="ride">
        <span className="duration">{formatDuration(minutesBetween(departure, arrival))}</span>
        <span className="operator">
          <span className="operator-name">{leg.operator.name}</span> <span className="mode">{modeName(leg.mode)}</span>
        </span>
      </p>
      <p className="call">
        <span className="call-time">
          {formatTime(arrival.time)}
          <DayNote text={note(arrival.date, search)} />
        </span>
        <span className="call-stop">{leg.to.name}</span>
      </p>
    </div>
  )
}

function StopLabel({ stop }: { stop: Stop }) {
  return (
    <>
      <span className="stop-name">{stop.name}</span>
      {stop.description && <span className="stop-description">{stop.description}</span>}
    </>
  )
}

function DayNote({ text }: { text: string }) {
  return text && <span className="day-note">{text}</span>
}

/** Such as " (next day)", for a time that isn't on the date the rider searched. */
function note(date: string, search: Search): string {
  const text = dayNote(date, search.when.date)
  return text && ` (${text})`
}

/** "BUS" becomes "Bus". */
function modeName(mode: string): string {
  return mode.charAt(0) + mode.slice(1).toLowerCase()
}
