/**
 * Dates and times on the clock at a stop. They are text, "2027-01-04" and "09:05", because a JavaScript Date would
 * silently apply the device's own time zone. Text in these formats also compares correctly with < and >.
 */
export type LocalTime = { date: string; time: string }

/** Also says which of the two, when the clocks go back and a time comes twice. The offset is "-05:00" or "Z". */
export type ExactTime = LocalTime & { offset: string }

const MINUTE_MS = 60_000
const DAY_MS = 24 * 60 * MINUTE_MS

/** The current date and time in the time zone, also if the device is set to another one (D21). */
export function nowIn(timeZone: string): ExactTime {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone,
    hourCycle: 'h23',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    timeZoneName: 'longOffset',
  }).formatToParts(new Date())
  const part = (type: Intl.DateTimeFormatPartTypes) => parts.find((p) => p.type === type)?.value ?? ''
  return {
    date: `${part('year')}-${part('month')}-${part('day')}`,
    time: `${part('hour')}:${part('minute')}`,
    // "GMT-05:00". Some browsers write no offset as "GMT" alone.
    offset: part('timeZoneName').slice(3) || '+00:00',
  }
}

/** What the clock says in the API's "2027-01-04T09:05:00-05:00". */
export function fromApi(dateTime: string): ExactTime {
  return { date: dateTime.slice(0, 10), time: dateTime.slice(11, 16), offset: dateTime.slice(19) }
}

/** The real minutes between two of the API's times. Their offsets may differ. */
export function minutesBetween(start: string, end: string): number {
  return (Date.parse(end) - Date.parse(start)) / MINUTE_MS
}

/** The time zone's name at one of the API's times: "EST" or "Eastern Standard Time", in summer "EDT". */
export function zoneName(dateTime: string, timeZone: string, length: 'short' | 'long'): string {
  const parts = new Intl.DateTimeFormat('en-US', { timeZone, timeZoneName: length }).formatToParts(new Date(dateTime))
  return parts.find((part) => part.type === 'timeZoneName')?.value ?? timeZone
}

/** "9:05 AM" */
export function formatTime(time: string): string {
  const hour = Number(time.slice(0, 2))
  return `${hour % 12 === 0 ? 12 : hour % 12}:${time.slice(3)} ${hour < 12 ? 'AM' : 'PM'}`
}

/** "Monday, January 4, 2027" */
export function formatDate(date: string): string {
  return new Intl.DateTimeFormat('en-US', { dateStyle: 'full', timeZone: 'UTC' }).format(startOfDay(date))
}

/**
 * Empty for the same date, otherwise "next day" or how many days later. It can also be the previous day: a trip
 * that leaves just after midnight can arrive before midnight in the next time zone.
 */
export function dayNote(date: string, searchedDate: string): string {
  const days = (startOfDay(date) - startOfDay(searchedDate)) / DAY_MS
  if (days === 0) return ''
  if (days === -1) return 'previous day'
  return days === 1 ? 'next day' : `${days} days later`
}

/** "27 min" or "1 hr 5 min" */
export function formatDuration(minutes: number): string {
  if (minutes < 60) return `${minutes} min`
  const rest = minutes % 60
  return `${Math.floor(minutes / 60)} hr${rest === 0 ? '' : ` ${rest} min`}`
}

/** Only for counting days and naming them: in UTC, every day has 24 hours. */
function startOfDay(date: string): number {
  return Date.parse(`${date}T00:00:00Z`)
}
