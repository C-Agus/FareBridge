import { type ReactNode, useEffect, useRef } from 'react'
import { Link } from 'react-router'
import type { Itinerary, SearchResult, Stop } from './api'
import { formatMoney, stopInWords } from './format'
import type { Search } from './search'
import { type ExactTime, formatDate, fromApi } from './localTime'
import { LegStrip, type Show, type ShownTime, rideInWords, spoken, timesOf, written } from './rides'

/** What a search ended with. The number tells two searches apart. */
export type Outcome = { number: number } & (
  | { kind: 'answered'; search: Search; result: SearchResult }
  | { kind: 'failed'; message: string }
)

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
  const show = timesOf(
    itineraries.flatMap((itinerary) => itinerary.legs),
    [
      [window.from, search.from],
      [window.until, search.from],
    ],
  )(fromApi(window.from).date)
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
              <Link className="secondary book" to={checkoutAddress(itinerary)}>
                Book{' '}
                <span className="visually-hidden">
                  the trip that leaves at {spoken(show(itinerary.legs[0].departure, itinerary.legs[0].from))}
                </span>
              </Link>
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

/** The itinerary as sentences, for screen readers. */
function inWords({ legs, total }: Itinerary, show: Show): string {
  return `${legs.map((leg) => rideInWords(leg, show)).join(' ')} Fare ${formatMoney(total)}.`
}

/** The address of checkout names the rides, so that signing in, reloading and sharing keep the trip (BKG-01). */
function checkoutAddress({ legs }: Itinerary): string {
  return `/checkout?${new URLSearchParams(legs.map((leg) => ['ride', leg.ride]))}`
}

function StopLabel({ stop }: { stop: Stop }) {
  return (
    <>
      <span className="stop-name">{stop.name}</span>
      {stop.description && <span className="stop-description">{stop.description}</span>}
    </>
  )
}
