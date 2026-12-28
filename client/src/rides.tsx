import type { Leg, Stop } from './api'
import { dayNote, formatDate, formatDuration, formatTime, fromApi, minutesBetween, zoneName } from './localTime'
import { formatMoney, stopInWords } from './format'

/** How rides look in the search results, at checkout and on a ticket: a drawing, and a sentence for screen readers. */

/** One of the API's times, in words. */
export type ShownTime = {
  /** "9:05 AM" */
  clock: string
  /** "EST" for the eye and "Eastern Standard Time" for the ear. Null if every time shown is in the same zone. */
  zone: { short: string; long: string } | null
  /** Such as "(next day)", for a time that isn't on the date shown above it. Empty for one that is. */
  day: string
}
export type Show = (dateTime: string, stop: Stop) => ShownTime

/**
 * How to show the times on one page, beside a date. They name their time zones as soon as any two differ (PLN-03): between
 * two stops, or on a night when the clocks change, when "EDT" and "EST" tell apart the two 1:30s.
 *
 * @param others times on the page that aren't in a leg
 */
export function timesOf(legs: Leg[], others: [string, Stop][] = []): (date: string) => Show {
  const names = new Set(
    [...others, ...legs.flatMap((leg): [string, Stop][] => [[leg.departure, leg.from], [leg.arrival, leg.to]])].map(
      ([dateTime, stop]) => zoneName(dateTime, stop.timeZone, 'short'),
    ),
  )
  return (shownDate) =>
    (dateTime, { timeZone }) => {
      const { date, time } = fromApi(dateTime)
      const day = dayNote(date, shownDate)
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

/** Each leg with its own travel date and fare, before and after paying (BKG-01, BKG-05). */
export function BookedLegs({ legs }: { legs: Leg[] }) {
  const times = timesOf(legs)
  return (
    <ol className="itineraries">
      {legs.map((leg, position) => {
        const { date } = fromApi(leg.departure)
        const show = times(date)
        return (
          <li key={position} className="itinerary">
            <p className="visually-hidden">
              {`${formatDate(date)}. ${rideInWords(leg, show, stopInWords)} Fare ${formatMoney(leg.fare)}.`}
            </p>
            <p className="travel-date" aria-hidden="true">
              {formatDate(date)}
            </p>
            <div className="legs" aria-hidden="true">
              <LegStrip leg={leg} show={show} withDescriptions />
            </div>
            <p className="fare" aria-hidden="true">
              {formatMoney(leg.fare)}
            </p>
          </li>
        )
      })}
    </ol>
  )
}

/** The ride as a sentence. A screen reader would read the drawing in many short pieces, such as "9:05 AM" and "Home". */
export function rideInWords(leg: Leg, show: Show, nameOf: (stop: Stop) => string = (stop) => stop.name): string {
  const leaves = `Leaves ${nameOf(leg.from)} at ${spoken(show(leg.departure, leg.from))}`
  const arrives = `arrives at ${nameOf(leg.to)} at ${spoken(show(leg.arrival, leg.to))}`
  const duration = formatDuration(minutesBetween(leg.departure, leg.arrival))
  return `${leaves}, ${arrives}. ${modeName(leg.mode)} by ${leg.operator.name}, ${duration}.`
}

/** One ride, drawn like the line on a route map: where it leaves, who runs it, where it arrives. */
export function LegStrip({ leg, show, withDescriptions }: { leg: Leg; show: Show; withDescriptions?: boolean }) {
  return (
    <div className="leg">
      <p className="call">
        <CallTime time={show(leg.departure, leg.from)} />
        <CallStop stop={leg.from} withDescription={withDescriptions} />
      </p>
      <p className="ride">
        <span className="duration">{formatDuration(minutesBetween(leg.departure, leg.arrival))}</span>
        <span className="operator">
          <span className="operator-name">{leg.operator.name}</span> <span className="mode">{modeName(leg.mode)}</span>
        </span>
      </p>
      <p className="call">
        <CallTime time={show(leg.arrival, leg.to)} />
        <CallStop stop={leg.to} withDescription={withDescriptions} />
      </p>
    </div>
  )
}

function CallStop({ stop, withDescription }: { stop: Stop; withDescription: boolean | undefined }) {
  return (
    <span className="call-stop">
      {stop.name}
      {withDescription && stop.description && <span className="time-note">{stop.description}</span>}
    </span>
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

/** "9:05 AM EST (next day)" */
export function written({ clock, zone, day }: ShownTime): string {
  return [clock, zone?.short, day].filter(Boolean).join(' ')
}

/** "9:05 AM Eastern Standard Time (next day)", because a screen reader may spell out "EST" or read it as a word. */
export function spoken({ clock, zone, day }: ShownTime): string {
  return [clock, zone?.long, day].filter(Boolean).join(' ')
}

/** "BUS" becomes "Bus". */
function modeName(mode: string): string {
  return mode.charAt(0) + mode.slice(1).toLowerCase()
}
