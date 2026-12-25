import { afterEach, describe, expect, it, vi } from 'vitest'
import { formatMoney } from './format'
import { dayNote, formatDate, formatDuration, formatTime, minutesBetween, nowIn, zoneName } from './localTime'

afterEach(() => vi.useRealTimers())

describe('PLN-01: now is the date and time in the zone of the stop (D21)', () => {
  it.each([
    ['America/New_York', { date: '2027-01-03', time: '23:30', offset: '-05:00' }],
    ['Europe/Madrid', { date: '2027-01-04', time: '05:30', offset: '+01:00' }],
    ['Asia/Kathmandu', { date: '2027-01-04', time: '10:15', offset: '+05:45' }],
    ['Africa/Abidjan', { date: '2027-01-04', time: '04:30', offset: '+00:00' }],
  ])('in %s', (timeZone, now) => {
    vi.useFakeTimers({ toFake: ['Date'], now: new Date('2027-01-04T04:30:59Z') })
    expect(nowIn(timeZone)).toEqual(now)
  })

  it('writes midnight as 00:00, which the API needs, and follows daylight saving time', () => {
    vi.useFakeTimers({ toFake: ['Date'], now: new Date('2027-07-04T04:00:00Z') })
    expect(nowIn('America/New_York')).toEqual({ date: '2027-07-04', time: '00:00', offset: '-04:00' })
  })
})

it('PLN-03, criterion 5: a travel time counts real minutes, across time zones and clock changes', () => {
  expect(minutesBetween('2027-01-04T09:00:00-05:00', '2027-01-04T11:00:00-06:00')).toBe(180)
  expect(minutesBetween('2027-11-06T23:30:00-04:00', '2027-11-07T02:30:00-05:00')).toBe(240)
  expect(minutesBetween('2027-01-04T23:50:00Z', '2027-01-05T00:10:00Z')).toBe(20)
})

it('PLN-03, criterion 5: a time zone has another name in summer', () => {
  expect(zoneName('2027-01-04T09:00:00-06:00', 'America/Chicago', 'short')).toBe('CST')
  expect(zoneName('2027-07-04T09:00:00-05:00', 'America/Chicago', 'short')).toBe('CDT')
  expect(zoneName('2027-07-04T09:00:00-05:00', 'America/Chicago', 'long')).toBe('Central Daylight Time')
})

it('PLN-03: times, dates and durations are written for people', () => {
  expect(['00:05', '09:05', '12:00', '23:59'].map(formatTime)).toEqual(['12:05 AM', '9:05 AM', '12:00 PM', '11:59 PM'])
  expect(formatDate('2027-01-04')).toBe('Monday, January 4, 2027')
  expect([27, 60, 65].map(formatDuration)).toEqual(['27 min', '1 hr', '1 hr 5 min'])
  expect(['2027-01-03', '2027-01-04', '2027-01-05', '2027-01-06'].map((date) => dayNote(date, '2027-01-04'))).toEqual([
    'previous day',
    '',
    'next day',
    '2 days later',
  ])
})

describe('NFR-03: money is formatted from whole cents, without floating point', () => {
  it.each([
    [0, '$0.00'],
    [5, '$0.05'],
    [125, '$1.25'],
    [350, '$3.50'],
    // The largest whole number that JavaScript keeps exact.
    [Number.MAX_SAFE_INTEGER, '$90071992547409.91'],
    [-180, '-$1.80'],
  ])('%i cents is %s', (cents, text) => {
    expect(formatMoney({ cents, currency: 'USD' })).toBe(text)
  })

  it('names any other currency instead of calling it dollars', () => {
    expect(formatMoney({ cents: 200, currency: 'EUR' })).toBe('2.00 EUR')
  })
})
