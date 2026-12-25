import { type ReactNode, useEffect, useRef } from 'react'
import type { Itinerary, Leg, SearchResult, Stop } from './api'
import { formatMoney, stopInWords } from './format'
import type { Search } from './search'
import { type ExactTime, dayNote, formatDate, formatDuration, formatTime, fromApi, minutesBetween, zoneName } from './localTime'

/** What a search ended with. The number tells two searches apart. */
export type Outcome = { number: number } & (
  | { kind: 'answered'; search: Search; result: SearchResult }
  | { kind: 'failed'; message: string }
)

/** One of the API's times, in words. */
type ShownTime = {
  /** "9:05 AM" */
  clock: string
  /** "EST" for the eye and "Eastern Standard Time" for the ear. Null if every time shown is in the same zone. */
  zone: { short: string; long: string } | null
  /** Such as "(next day)", for a time that isn't on the date searched. Empty for one that is. */
  day: string
}
type Show = (dateTime: string, stop: Stop) => ShownTime

export function Results({ outcome, onSearchLater }: { outcome: Outcome; onSearchLater: (search: Search, when: ExactTime) => void }) {
  if (outcome.kind === 'failed') {
    return (
      <Panel heading="The search didn’t work">
        <p>{outcome.message}</p>
        <p>What you entered is still in the form.</p>
      </Panel>
    )
  }

  const { search, result } = outcome
  const { window, itineraries } = result
  const count = itineraries.length
  const show = showTimesOf(search, result)
  const start = show(window.from, search.from)
  const end = show(window.until, search.from)

  return (
    <Panel
      heading={count === 0 ? 'No direct trips found' : `${count} direct ${count === 1 ? 'trip' : 'trips'} found`}
    >
      <p className="visually-hidden">{searchInWords(search, window.from, start, end)}</p>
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
          <span className="stop-name">{formatDate(fromApi(window.from).date)}</span>
          <span className="stop-description">
            between {written(start)} and {written(end)}
          </span>
        </dd>
      </dl>
      {count === 0 ? (
        <>
          <p>
            FareBridge can only find trips that one operator runs the whole way. If none does, a later search
            won’t find one either.
          </p>
          <button type="button" className="secondary" onClick={() => onSearchLater(search, fromApi(window.until))}>
            Search three hours later,{' '}
            <span className="unbroken">from {written(end)}</span>
          </button>
        </>
      ) : (
        <ol className="itineraries">
          {itineraries.map((itinerary, index) => (
            // The list never changes after it is shown, and an itinerary has no ID.
            <li key={index} className="itinerary">
              <p className="visually-hidden">{inWords(itinerary, show)}</p>
              <div className="legs" aria-hidden="true">
                {itinerary.legs.map((leg, position) => (
                  <LegStrip key={position} leg={leg} show={show} />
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
function searchInWords({ from, to }: Search, startsAt: string, start: ShownTime, end: ShownTime): string {
  const day = formatDate(fromApi(startsAt).date)
  return `From ${stopInWords(from)}, to ${stopInWords(to)}. Leaving ${day}, between ${spoken(start)} and ${spoken(end)}.`
}

/**
 * The itinerary as sentences, for screen readers. They would read the drawing below in many short pieces, such as
 * "Leaves", "9:05 AM" and "Home".
 */
function inWords({ legs, total }: Itinerary, show: Show): string {
  const rides = legs.map((leg) => {
    const leaves = `Leaves ${leg.from.name} at ${spoken(show(leg.departure, leg.from))}`
    const arrives = `arrives at ${leg.to.name} at ${spoken(show(leg.arrival, leg.to))}`
    const duration = formatDuration(minutesBetween(leg.departure, leg.arrival))
    return `${leaves}, ${arrives}. ${modeName(leg.mode)} by ${leg.operator.name}, ${duration}.`
  })
  return `${rides.join(' ')} Fare ${formatMoney(total)}.`
}

/** One ride, drawn like the line on a route map: where it leaves, who runs it, where it arrives. */
function LegStrip({ leg, show }: { leg: Leg; show: Show }) {
  return (
    <div className="leg">
      <p className="call">
        <CallTime time={show(leg.departure, leg.from)} />
        <span className="call-stop">{leg.from.name}</span>
      </p>
      <p className="ride">
        <span className="duration">{formatDuration(minutesBetween(leg.departure, leg.arrival))}</span>
        <span className="operator">
          <span className="operator-name">{leg.operator.name}</span> <span className="mode">{modeName(leg.mode)}</span>
        </span>
      </p>
      <p className="call">
        <CallTime time={show(leg.arrival, leg.to)} />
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

function CallTime({ time: { clock, zone, day } }: { time: ShownTime }) {
  return (
    <span className="call-time">
      {clock}
      {zone && <span className="time-note"> {zone.short}</span>}
      {day && <span className="time-note"> {day}</span>}
    </span>
  )
}

/**
 * How to show the times of one result. They name their time zones as soon as any two differ (PLN-03): between two
 * stops, or on a night when the clocks change, when "EDT" and "EST" tell apart the two 1:30s.
 */
function showTimesOf({ from }: Search, { window, itineraries }: SearchResult): Show {
  const names = new Set([zoneName(window.from, from.timeZone, 'short'), zoneName(window.until, from.timeZone, 'short')])
  for (const leg of itineraries.flatMap((itinerary) => itinerary.legs)) {
    names.add(zoneName(leg.departure, leg.from.timeZone, 'short'))
    names.add(zoneName(leg.arrival, leg.to.timeZone, 'short'))
  }
  const searchedDate = fromApi(window.from).date

  return (dateTime, { timeZone }) => {
    const { date, time } = fromApi(dateTime)
    const day = dayNote(date, searchedDate)
    return {
      clock: formatTime(time),
      zone:
        names.size === 1
          ? null
          : { short: zoneName(dateTime, timeZone, 'short'), long: zoneName(dateTime, timeZone, 'long') },
      day: day && `(${day})`,
    }
  }
}

/** "9:05 AM EST (next day)" */
function written({ clock, zone, day }: ShownTime): string {
  return [clock, zone?.short, day].filter(Boolean).join(' ')
}

/** "9:05 AM Eastern Standard Time (next day)", because a screen reader may spell out "EST" or read it as a word. */
function spoken({ clock, zone, day }: ShownTime): string {
  return [clock, zone?.long, day].filter(Boolean).join(' ')
}

/** "BUS" becomes "Bus". */
function modeName(mode: string): string {
  return mode.charAt(0) + mode.slice(1).toLowerCase()
}
