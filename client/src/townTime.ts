/**
 * Dates and times in the town. They are text in the API's formats, "2027-01-04" and "09:05", because they have
 * no time zone (D14): a JavaScript Date would silently apply the device's own. Text in these formats also
 * compares correctly with < and >.
 */
export type TownTime = { date: string; time: string }

const MINUTE_MS = 60_000

/** The current date and time in the town, also if the device is set to another time zone (D17). */
export function townNow(timeZone: string): TownTime {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone,
    hourCycle: 'h23',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).formatToParts(new Date())
  const part = (type: Intl.DateTimeFormatPartTypes) => parts.find((p) => p.type === type)?.value ?? ''
  return { date: `${part('year')}-${part('month')}-${part('day')}`, time: `${part('hour')}:${part('minute')}` }
}

/** Splits the API's "2027-01-04T09:05:00". */
export function fromApi(dateTime: string): TownTime {
  return { date: dateTime.slice(0, 10), time: dateTime.slice(11, 16) }
}

export function addHours(when: TownTime, hours: number): TownTime {
  return fromApi(new Date(asUtc(when) + hours * 60 * MINUTE_MS).toISOString())
}

export function minutesBetween(start: TownTime, end: TownTime): number {
  return (asUtc(end) - asUtc(start)) / MINUTE_MS
}

/** "9:05 AM" */
export function formatTime(time: string): string {
  const hour = Number(time.slice(0, 2))
  return `${hour % 12 === 0 ? 12 : hour % 12}:${time.slice(3)} ${hour < 12 ? 'AM' : 'PM'}`
}

/** "Monday, January 4, 2027" */
export function formatDate(date: string): string {
  return new Intl.DateTimeFormat('en-US', { dateStyle: 'full', timeZone: 'UTC' }).format(
    asUtc({ date, time: '00:00' }),
  )
}

/** Empty for the same date, otherwise "next day" or how many days later. */
export function dayNote(date: string, searchedDate: string): string {
  const days = minutesBetween({ date: searchedDate, time: '00:00' }, { date, time: '00:00' }) / (24 * 60)
  if (days === 0) return ''
  return days === 1 ? 'next day' : `${days} days later`
}

/** "27 min" or "1 hr 5 min" */
export function formatDuration(minutes: number): string {
  if (minutes < 60) return `${minutes} min`
  const rest = minutes % 60
  return `${Math.floor(minutes / 60)} hr${rest === 0 ? '' : ` ${rest} min`}`
}

/** Only for arithmetic: treats the town's time as if it were UTC, where every day has 24 hours. */
function asUtc({ date, time }: TownTime): number {
  return Date.parse(`${date}T${time}:00Z`)
}
