import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { TripSearch } from './TripSearch'
import type { Itinerary } from './api'
import { CHECKOUT, CHECKOUT_ADDRESS, HOME, PENSACOLA, answer, suggest, trip } from './testApi'

type Reply = () => Response | Promise<Response>

const UNREACHABLE: Reply = () => Promise.reject(new TypeError('Failed to fetch'))
const PROXY_PAGE: Reply = () => new Response('<html>502 Bad Gateway</html>', { status: 502 })

const stops = vi.fn<(name: string) => Response | Promise<Response>>()
const itineraries = vi.fn<(query: URLSearchParams, signal: AbortSignal) => Response | Promise<Response>>()

const found =
  (...list: Itinerary[]) =>
  (query: URLSearchParams) =>
    Response.json(answer(query, list))

beforeEach(() => {
  // Monday 4 January 2027, 9:00 at Home and 8:00 in Pensacola.
  vi.useFakeTimers({ toFake: ['Date'], now: new Date('2027-01-04T14:00:30Z') })
  vi.spyOn(console, 'error').mockImplementation(() => {})
  stops.mockImplementation((name) => Response.json({ stops: suggest(name) }))
  itineraries.mockImplementation(found(trip('2027-01-04T09:05:00-05:00', '2027-01-04T09:32:00-05:00')))
  vi.stubGlobal('fetch', async (path: string, { signal }: { signal: AbortSignal }) => {
    const url = new URL(path, 'http://test')
    if (url.pathname === '/api/stops') return stops(url.searchParams.get('name') ?? '')
    if (url.pathname === '/api/itineraries') return itineraries(url.searchParams, signal)
    throw new Error(`Unexpected request: ${path}`)
  })
})

afterEach(() => {
  cleanup()
  vi.resetAllMocks()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  vi.useRealTimers()
})

const open = () => render(<TripSearch />, { wrapper: MemoryRouter }) // For the links to checkout.

const field = (label: string) =>
  screen.getByLabelText<HTMLInputElement>(
    // An error is part of the label, after this.
    label.startsWith('Leave') ? label : (text) => text.startsWith(`${label} (required)`),
  )
/** What a screen reader says for an element, without what is only for the eye. */
function spoken(element: Element): string {
  const copy = element.cloneNode(true) as Element
  copy.querySelectorAll('[aria-hidden=true]').forEach((hidden) => hidden.remove())
  return copy.textContent
}
const spokenTrips = () => screen.getAllByRole('listitem').map(spoken)
const spokenOptions = async () => (await screen.findAllByRole('option')).map(spoken)
const type = (label: string, text: string) => fireEvent.change(field(label), { target: { value: text } })
const submit = () => fireEvent.click(screen.getByRole('button', { name: 'Find trips' }))
const heading = (name: string | RegExp) => screen.findByRole('heading', { name })
const headingWithFocus = (name: string) =>
  waitFor(() => expect(document.activeElement).toBe(screen.getByRole('heading', { name })))
const lastQuery = () => Object.fromEntries(itineraries.mock.lastCall?.[0] ?? [])

/**
 * The error where a screen reader reads it once: in the label of a stop, or in a live region for the date and
 * time. As a field's description, Orca reads it twice (D22).
 */
function errorOf(label: string): string {
  const input = field(label)
  if (input.getAttribute('aria-invalid') !== 'true') return ''
  const text = (id: string) => document.getElementById(id)?.textContent
  if (label === 'Date' || label === 'Time') {
    const id = input.getAttribute('aria-errormessage') ?? ''
    expect(document.getElementById(id)?.getAttribute('aria-live')).toBe('polite')
    expect(input.hasAttribute('aria-describedby')).toBe(false)
    return text(id)?.trim() ?? ''
  }
  const error = input.labels?.[0]?.querySelector('.field-error')?.textContent.trim() ?? ''
  expect((input.getAttribute('aria-describedby') ?? '').split(' ').map(text)).not.toContain(error)
  return error
}

async function pick(label: string, name: string) {
  fireEvent.focus(field(label))
  type(label, name)
  fireEvent.click(await screen.findByRole('option', { name: new RegExp(`^${name}`) }))
}

async function pickHomeToCampus() {
  await pick('From', 'Home')
  await pick('To', 'Campus')
}

function leaveAt(date: string, time: string) {
  fireEvent.click(screen.getByLabelText('Leave at'))
  type('Date', date)
  type('Time', time)
}

describe('PLN-01: enter a trip search', () => {
  it('criterion 1: refuses the same stop twice, and says why', async () => {
    open()
    await pick('From', 'Home')
    await pick('To', 'Home')
    submit()
    expect(errorOf('To')).toContain('already at this stop')
    expect(document.activeElement).toBe(field('To'))
    expect(itineraries).not.toHaveBeenCalled()

    await pick('From', 'Campus')
    expect(errorOf('To')).toBe('')
  })

  it('criterion 2: marks empty stops as required, and moves to the first', () => {
    open()
    expect(field('From').required && field('To').required).toBe(true)
    submit()
    expect(errorOf('From')).toMatch(/^Required/)
    expect(errorOf('To')).toMatch(/^Required/)
    expect(document.activeElement).toBe(field('From'))
    expect(itineraries).not.toHaveBeenCalled()
  })

  it('NFR-07: a screen reader hears what to type in an empty field', () => {
    open()
    const hint = () => {
      const ids = field('From').getAttribute('aria-describedby')?.split(' ') ?? []
      return ids.map((id) => document.getElementById(id)?.textContent)
    }
    expect(hint()).toEqual(['Type a stop name'])
    type('From', 'h')
    expect(hint()).toEqual([])
  })

  it('typed text alone is not a stop, also if it is the exact name', async () => {
    open()
    await pick('From', 'Home')
    type('To', 'Campus')
    await screen.findByRole('option', { name: /^Campus/ })
    submit()
    expect(errorOf('To')).toBe('Pick a stop from the suggestions.')
    expect(itineraries).not.toHaveBeenCalled()
  })

  it('changing the text of a picked stop unpicks it', async () => {
    open()
    await pickHomeToCampus()
    type('To', 'Campu')
    submit()
    expect(errorOf('To')).toBe('Pick a stop from the suggestions.')
  })

  it('criterion 3: "leave now" is the default and sends both stop IDs with the time at the origin', async () => {
    open()
    expect(field('Leave now').checked).toBe(true)
    await pickHomeToCampus()
    submit()
    await heading('1 direct trip found')
    expect(lastQuery()).toEqual({ from: '1', to: '3', date: '2027-01-04', time: '09:00', offset: '-05:00' })
  })

  it('criterion 3: "leave now" is the moment of the search, not when the page was opened', async () => {
    open()
    await pickHomeToCampus()
    vi.setSystemTime(new Date('2027-01-04T14:20:00Z'))
    submit()
    await heading('1 direct trip found')
    expect(lastQuery().time).toBe('09:20')
  })

  it('criterion 3: "leave at" sends the chosen date and time, and starts at today', async () => {
    open()
    await pickHomeToCampus()
    fireEvent.click(screen.getByLabelText('Leave at'))
    expect([field('Date').value, field('Date').min]).toEqual(['2027-01-04', '2027-01-04'])
    leaveAt('2027-02-01', '17:45')
    submit()
    await heading('1 direct trip found')
    expect(lastQuery()).toEqual({ from: '1', to: '3', date: '2027-02-01', time: '17:45' })
  })

  it.each([
    ['a past date', '2027-01-03', '23:59', 'Date', 'This date has passed'],
    ['a time that has passed today', '2027-01-04', '08:59', 'Time', 'This time has passed'],
    ['no date', '', '10:00', 'Date', 'Required'],
    ['no time', '2027-01-04', '', 'Time', 'Required'],
    ['a year with five digits', '20270-01-04', '10:00', 'Date', 'Required'],
  ])('criterion 4: refuses %s', async (_case, date, time, label, message) => {
    open()
    await pickHomeToCampus()
    leaveAt(date, time)
    submit()
    await waitFor(() => expect(errorOf(label)).toContain(message))
    expect(document.activeElement).toBe(field(label))
    expect(itineraries).not.toHaveBeenCalled()
  })

  it('criterion 4: accepts the current minute', async () => {
    open()
    await pickHomeToCampus()
    leaveAt('2027-01-04', '09:00')
    submit()
    await heading('1 direct trip found')
  })

  describe('criteria 3 and 4: the origin decides what time it is', () => {
    // 23:30 on Monday in Pensacola, and already 0:30 on Tuesday at Home.
    const LATE = new Date('2027-01-05T05:30:00Z')

    it.each([
      ['Home', 'Pensacola', { from: '1', to: '9', date: '2027-01-05', time: '00:30', offset: '-05:00' }],
      ['Pensacola', 'Home', { from: '9', to: '1', date: '2027-01-04', time: '23:30', offset: '-06:00' }],
    ])('"leave now" from %s to %s', async (from, to, query) => {
      vi.setSystemTime(LATE)
      open()
      await pick('From', from)
      await pick('To', to)
      submit()
      await heading('1 direct trip found')
      expect(lastQuery()).toEqual(query)
    })

    it('the same date and time can have passed at one stop and not at another', async () => {
      vi.setSystemTime(LATE)
      open()
      await pick('From', 'Home')
      await pick('To', 'Campus')
      leaveAt('2027-01-04', '23:45')
      submit()
      expect(errorOf('Date')).toBe(
        'This date has passed: at Home it’s Tuesday, January 5, 2027. Choose that date or a later one.',
      )
      leaveAt('2027-01-05', '00:29')
      submit()
      expect(errorOf('Time')).toBe('This time has passed: at Home it’s 12:30 AM. Choose a later time, or leave now.')

      leaveAt('2027-01-04', '23:45')
      submit()
      await pick('From', 'Pensacola')
      expect([errorOf('Date'), errorOf('Time')]).toEqual(['', '']) // They were about Home.
      expect(field('Date').min).toBe('2027-01-04')
      submit()
      await heading('1 direct trip found')
      expect(lastQuery()).toEqual({ from: '9', to: '3', date: '2027-01-04', time: '23:45' })
    })

    it('without an origin there is no "today", and the date fills in when there is one', async () => {
      vi.setSystemTime(LATE)
      open()
      fireEvent.click(screen.getByLabelText('Leave at'))
      expect([field('Date').value, field('Date').min]).toEqual(['', ''])
      await pick('From', 'Pensacola')
      expect([field('Date').value, field('Date').min]).toEqual(['2027-01-04', '2027-01-04'])
      // It is still "today", so it follows the origin.
      await pick('From', 'Home')
      expect([field('Date').value, field('Date').min]).toEqual(['2027-01-05', '2027-01-05'])
      // But it never replaces what the rider chose.
      type('Date', '2027-02-01')
      await pick('From', 'Pensacola')
      expect(field('Date').value).toBe('2027-02-01')
    })
  })

  it('NFR-07: the live regions for errors are there before the first one, or it would not be announced', () => {
    open()
    const regions = [...document.querySelectorAll('fieldset [aria-live=polite]')]
    expect(regions.map((region) => region.textContent)).toEqual(['', ''])
  })

  it('NFR-07: an error is announced again after each attempt and each return to its field', async () => {
    open()
    await pickHomeToCampus()
    leaveAt('', '')
    const announced = (name: 'date' | 'time') => document.querySelector(`#leave-${name}-error p`)
    // Orca ignores a text equal to the last one, so each announcement must be a new element with another text.
    const expectAnotherDateError = (action: () => void) => {
      const before = announced('date')
      action()
      expect(announced('date')).not.toBe(before)
      expect(announced('date')?.textContent).not.toBe(before?.textContent)
      expect(errorOf('Date')).toBe('Required: enter a full date.')
    }
    submit()
    expectAnotherDateError(submit) // The focus is already in the date.
    act(() => screen.getByRole('button', { name: 'Find trips' }).focus())
    expectAnotherDateError(submit) // The focus moves to the date, which counts once.

    const timeError = announced('time')
    act(() => field('From').focus())
    expectAnotherDateError(() => act(() => field('Date').focus()))
    expect(announced('time')).toBe(timeError)
  })

  it('criterion 5: shows the description of a stop when offered, picked and searched', async () => {
    open()
    type('From', 'Home')
    expect(await spokenOptions()).toEqual(['Home, Maple Street, residential side'])
    expect(screen.getByText('Maple Street, residential side')).toBeTruthy()
    fireEvent.click(screen.getByRole('option'))
    expect(field('From').getAttribute('aria-describedby')).toBeTruthy()
    expect(document.getElementById(field('From').getAttribute('aria-describedby')!)?.textContent).toBe(HOME.description)

    await pick('To', 'Campus')
    submit()
    const results = within((await heading(/direct trip/)).closest('section')!)
    expect(results.getByText('Maple Street, residential side')).toBeTruthy()
    expect(results.getByText('College Avenue, main gate')).toBeTruthy()
  })

  it('BKG-01: each trip links to its own checkout, and says which one it is', async () => {
    itineraries.mockImplementation(found(CHECKOUT, trip('2027-01-04T09:05:00-05:00', '2027-01-04T09:32:00-05:00')))
    open()
    await pickHomeToCampus()
    submit()
    await heading('2 direct trips found')
    const links = screen.getAllByRole('link').map((link) => [link.textContent, link.getAttribute('href')])
    expect(links).toEqual([
      ['Book the trip that leaves at 11:50 PM Eastern Standard Time', CHECKOUT_ADDRESS],
      ['Book the trip that leaves at 9:05 AM Eastern Standard Time', '/checkout?ride=12_2027-01-04_1_3'],
    ])
  })

  it('changing the form stops a running search, so its results can’t take the focus from the rider', async () => {
    let signal: AbortSignal | undefined
    itineraries.mockImplementationOnce((_query, s) => {
      signal = s
      return new Promise(() => {})
    })
    open()
    await pickHomeToCampus()
    submit()
    await waitFor(() => expect(itineraries).toHaveBeenCalled())
    expect(screen.queryByText('Searching…')).toBeNull() // Only a slow search says so.
    expect(await screen.findByText('Searching…')).toBeTruthy()
    type('To', 'Clin')
    expect(signal?.aborted).toBe(true)
    expect(screen.queryByText('Searching…')).toBeNull()
  })

  it('a newer search replaces one that is still running', async () => {
    let answerFirst: (response: Response) => void = () => {}
    itineraries.mockImplementationOnce(() => new Promise((resolve) => (answerFirst = resolve)))
    open()
    await pickHomeToCampus()
    submit()
    await waitFor(() => expect(itineraries).toHaveBeenCalledTimes(1))
    submit()
    await heading('1 direct trip found')
    expect(itineraries.mock.calls[0]?.[1].aborted).toBe(true)
    answerFirst(found()(new URLSearchParams({ date: '2027-01-04', time: '09:00' })))
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(screen.queryByRole('heading', { name: 'No direct trips found' })).toBeNull()
  })
})

describe('PLN-02: find stops by name', () => {
  it('criterion 1: shows all ten suggestions', async () => {
    open()
    type('From', 'oak')
    expect(await screen.findAllByRole('option')).toHaveLength(10)
  })

  it('the arrow keys reach every suggestion, and tell a screen reader which one is active', async () => {
    open()
    type('From', 'main')
    await screen.findAllByRole('option')
    const active = () => {
      const selected = screen.getAllByRole('option', { selected: true })
      expect(selected.map((option) => option.id)).toEqual([field('From').getAttribute('aria-activedescendant')])
      return selected[0] && spoken(selected[0])
    }
    const visited = ['ArrowDown', 'ArrowDown', 'ArrowDown', 'ArrowUp', 'ArrowUp'].map((key) => {
      fireEvent.keyDown(field('From'), { key })
      return active()
    })
    const [north, south] = ['Main St, Northbound side', 'Main St']
    expect(visited).toEqual([north, south, north, south, north])

    fireEvent.keyDown(field('From'), { key: 'ArrowDown' })
    fireEvent.keyDown(field('From'), { key: 'Enter' })
    await pick('To', 'Campus')
    submit()
    await heading('1 direct trip found')
    expect(lastQuery().from).toBe('8')
  })

  it('keeps the highlighted stop when newer suggestions arrive', async () => {
    open()
    type('From', 'ma')
    await screen.findAllByRole('option')
    type('From', 'mai')
    fireEvent.keyDown(field('From'), { key: 'ArrowDown' })
    await waitFor(() => expect(stops).toHaveBeenLastCalledWith('mai'))
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(spoken(screen.getByRole('option', { selected: true }))).toBe('Main St, Northbound side')
  })

  it('criterion 1: suggests from two characters on', async () => {
    open()
    type('From', ' m ')
    await new Promise((resolve) => setTimeout(resolve, 250))
    expect(stops).not.toHaveBeenCalled()
    type('From', 'mp')
    expect(await spokenOptions()).toEqual(['Campus, College Avenue, main gate'])
    expect(stops).toHaveBeenCalledExactlyOnceWith('mp')
  })

  it('criterion 2: says when no stop matches', async () => {
    open()
    type('From', 'zzz')
    expect(await screen.findByText('No matching stops')).toBeTruthy()
    expect(field('From').getAttribute('aria-expanded')).toBe('false')
  })

  it('criterion 3: tells apart stops with the same name', async () => {
    open()
    type('From', 'main')
    expect(await spokenOptions()).toEqual(['Main St, Northbound side', 'Main St'])
  })

  it('never offers a stop that doesn’t match the text, also while the next suggestions are on their way', async () => {
    open()
    type('From', 'cl')
    await screen.findByRole('option', { name: /^Clinic/ })
    type('From', 'home')
    expect(screen.queryByRole('option')).toBeNull()
    expect(screen.queryByText('No matching stops')).toBeNull()
    await screen.findByRole('option', { name: /^Home/ })
  })

  it('says when suggestions fail, keeps the text, and asks again when the field is used again', async () => {
    stops.mockImplementationOnce(PROXY_PAGE)
    open()
    type('From', 'home')
    expect(await screen.findByText(/suggestions aren’t available/)).toBeTruthy()
    expect(field('From').value).toBe('home')
    fireEvent.focus(field('From'))
    expect(await screen.findByRole('option')).toBeTruthy()
  })
})

describe('PLN-03: show direct trips', () => {
  it('criterion 1: lists the times, operator, mode and fare', async () => {
    open()
    await pickHomeToCampus()
    submit()
    await heading('1 direct trip found')
    const drawing = screen.getByRole('listitem').querySelector('.legs')?.textContent
    for (const text of ['9:05 AM', 'Home', '27 min', 'Willowbend Bus', '9:32 AM', 'Campus']) {
      expect(drawing).toContain(text)
    }
    expect(within(screen.getByRole('listitem')).getByText('Bus')).toBeTruthy()
    expect(within(screen.getByRole('listitem')).getByText('$2.00')).toBeTruthy()
  })

  it('NFR-07: a screen reader hears the search and each trip as sentences, once', async () => {
    open()
    await pickHomeToCampus()
    submit()
    await heading('1 direct trip found')
    const search = document.querySelector('.results p')
    expect(search && spoken(search)).toBe(
      'From Home, Maple Street, residential side, to Campus, College Avenue, main gate. ' +
        'Leaving Monday, January 4, 2027, between 9:00 AM and 12:00 PM.',
    )
    expect(spokenTrips()).toEqual([
      'Leaves Home at 9:05 AM, arrives at Campus at 9:32 AM. Bus by Willowbend Bus, 27 min. Fare $2.00.' +
        'Book the trip that leaves at 9:05 AM',
    ])
  })

  describe('criterion 5: each time is local to its own stop, and the zones are named if they differ', () => {
    async function searchTo(name: string) {
      open()
      await pick('From', 'Home')
      await pick('To', name)
      submit()
      await heading(/direct trip/)
    }
    const drawing = () => screen.getByRole('listitem').querySelector('.legs')?.textContent

    it('leaves at 9:00 Eastern, takes three hours, arrives at 11:00 Central', async () => {
      itineraries.mockImplementation(
        found(trip('2027-01-04T09:00:00-05:00', '2027-01-04T11:00:00-06:00', 200, HOME, PENSACOLA)),
      )
      await searchTo('Pensacola')
      expect(drawing()).toMatch(/^9:00 AM ESTHome3 hr.*11:00 AM CSTPensacola$/)
      expect(screen.getByText('between 9:00 AM EST and 12:00 PM EST')).toBeTruthy()
      expect(spokenTrips()).toEqual([
        'Leaves Home at 9:00 AM Eastern Standard Time, arrives at Pensacola at 11:00 AM Central Standard Time. ' +
          'Bus by Willowbend Bus, 3 hr. Fare $2.00.' +
          'Book the trip that leaves at 9:00 AM Eastern Standard Time',
      ])
      expect(document.querySelector('.results p')?.textContent).toContain(
        'between 9:00 AM Eastern Standard Time and 12:00 PM Eastern Standard Time.',
      )
    })

    it('can arrive on the day before it left', async () => {
      itineraries.mockImplementation(
        found(trip('2027-01-04T00:10:00-05:00', '2027-01-03T23:40:00-06:00', 200, HOME, PENSACOLA)),
      )
      await searchTo('Pensacola')
      expect(drawing()).toMatch(/30 min.*11:40 PM CST \(previous day\)Pensacola$/)
      expect(spokenTrips()[0]).toContain('at 11:40 PM Central Standard Time (previous day).')
    })

    it('tells apart the two 1:30s of the night when the clocks go back', async () => {
      vi.setSystemTime(new Date('2027-11-07T03:30:00Z'))
      itineraries.mockImplementation(() =>
        Response.json({
          window: { from: '2027-11-06T23:30:00-04:00', until: '2027-11-07T01:30:00-05:00' },
          itineraries: [trip('2027-11-07T01:30:00-04:00', '2027-11-07T01:30:00-05:00')],
        }),
      )
      await searchTo('Campus')
      expect(screen.getByText('between 11:30 PM EDT and 1:30 AM EST (next day)')).toBeTruthy()
      expect(drawing()).toMatch(/^1:30 AM EDT \(next day\)Home1 hr.*1:30 AM EST \(next day\)Campus$/)
    })

    it('names no zones if all times are in the same one', async () => {
      await searchTo('Campus')
      expect(document.querySelector('.results')?.textContent).not.toMatch(/EST|Eastern/)
    })
  })

  it('criterion 2: keeps the API’s order, which is by earliest arrival', async () => {
    itineraries.mockImplementation(found(
        trip('2027-01-04T09:35:00-05:00', '2027-01-04T09:50:00-05:00', 125),
        trip('2027-01-04T09:05:00-05:00', '2027-01-04T10:02:00-05:00', 200),
      ),
    )
    open()
    await pickHomeToCampus()
    submit()
    await heading('2 direct trips found')
    const fares = screen.getAllByRole('listitem').map((item) => /\$\d+\.\d\d/.exec(item.textContent)?.[0])
    expect(fares).toEqual(['$1.25', '$2.00'])
  })

  it('marks what happens after midnight as the next day', async () => {
    itineraries.mockImplementation(found(
        trip('2027-01-04T23:50:00-05:00', '2027-01-05T00:10:00-05:00'),
        trip('2027-01-05T00:20:00-05:00', '2027-01-05T00:40:00-05:00'),
      ),
    )
    open()
    await pickHomeToCampus()
    leaveAt('2027-01-04', '23:00')
    submit()
    await heading('2 direct trips found')
    const drawings = screen.getAllByRole('listitem').map((item) => item.querySelector('.legs')?.textContent)
    expect(drawings[0]).toMatch(/^11:50 PMHome.*12:10 AM \(next day\)Campus$/)
    expect(drawings[1]).toMatch(/^12:20 AM \(next day\)Home.*12:40 AM \(next day\)Campus$/)
    const trips = spokenTrips()
    expect(trips[0]).toContain('Leaves Home at 11:50 PM, arrives at Campus at 12:10 AM (next day).')
    expect(trips[1]).toContain('Leaves Home at 12:20 AM (next day), arrives at Campus at 12:40 AM (next day).')
  })

  it('PLN-05: shows the total of the itinerary, as the API calculated it', async () => {
    const itinerary = trip('2027-01-04T09:05:00-05:00', '2027-01-04T09:32:00-05:00', 200)
    itineraries.mockImplementation(found({ ...itinerary, total: { cents: 350, currency: 'USD' } }))
    open()
    await pickHomeToCampus()
    submit()
    expect(await screen.findByText('$3.50')).toBeTruthy()
  })
})

describe('PLN-06, criterion 1: explain empty results', () => {
  it('says that no direct trips were found, and searches three hours later on request', async () => {
    itineraries.mockImplementationOnce(found())
    open()
    await pickHomeToCampus()
    leaveAt('2027-01-04', '22:30')
    submit()
    await headingWithFocus('No direct trips found')
    expect(screen.getByText(/^between 10:30 PM and 1:30 AM \(next day\)/)).toBeTruthy()
    expect(screen.getByText(/a later search won’t find one either/)).toBeTruthy()

    fireEvent.click(screen.getByRole('button', { name: 'Search three hours later, from 1:30 AM (next day)' }))
    await heading('1 direct trip found')
    expect(lastQuery()).toEqual({ from: '1', to: '3', date: '2027-01-05', time: '01:30', offset: '-05:00' })
    // The form says what was searched.
    expect([field('Date').value, field('Time').value]).toEqual(['2027-01-05', '01:30'])
  })

  it.each([
    ['forward', '2027-03-14T00:30:00-05:00', '2027-03-14T04:30:00-04:00', 'from 4:30 AM EDT', '04:30', '-04:00'],
    ['back', '2027-11-06T23:30:00-04:00', '2027-11-07T01:30:00-05:00', 'from 1:30 AM EST (next day)', '01:30', '-05:00'],
  ])('when the clocks go %s, searches on from the exact end of the window', async (_case, from, until, label, time, offset) => {
    vi.setSystemTime(new Date(from))
    itineraries.mockImplementation(() => Response.json({ window: { from, until }, itineraries: [] }))
    open()
    await pickHomeToCampus()
    submit()
    await heading('No direct trips found')
    fireEvent.click(screen.getByRole('button', { name: `Search three hours later, ${label}` }))
    await waitFor(() => expect(itineraries).toHaveBeenCalledTimes(2))
    expect(lastQuery()).toEqual({ from: '1', to: '3', date: until.slice(0, 10), time, offset })
  })

  it('searches later between the stops that were searched, also if the form was changed since', async () => {
    itineraries.mockImplementation(found())
    open()
    await pickHomeToCampus()
    submit()
    await heading('No direct trips found')
    type('From', 'something else')
    fireEvent.click(screen.getByRole('button', { name: /^Search three hours later/ }))
    await waitFor(() => expect(itineraries).toHaveBeenCalledTimes(2))
    expect(lastQuery()).toEqual({ from: '1', to: '3', date: '2027-01-04', time: '12:00', offset: '-05:00' })
    expect(field('From').value).toBe('Home')
  })
})

it('PLN-01, criterion 4: refuses a later search that is in the past by now, and moves to the error', async () => {
  itineraries.mockImplementation(found())
  open()
  await pickHomeToCampus()
  submit()
  await heading('No direct trips found')
  vi.setSystemTime(new Date('2027-01-04T17:05:00Z'))
  fireEvent.click(screen.getByRole('button', { name: /^Search three hours later/ }))
  expect(errorOf('Time')).toContain('has passed')
  expect(document.activeElement).toBe(field('Time'))
  expect(itineraries).toHaveBeenCalledTimes(1)
})

describe('NFR-09: a failed search shows a plain message and keeps what the rider typed', () => {
  it('when the API never answers', async () => {
    const limits: number[] = []
    const limit = new AbortController()
    vi.spyOn(AbortSignal, 'timeout').mockImplementation((ms) => {
      limits.push(ms)
      return limit.signal
    })
    itineraries.mockImplementation(
      (_query, signal) => new Promise((_resolve, reject) => signal.addEventListener('abort', () => reject(signal.reason))),
    )
    open()
    await pickHomeToCampus()
    submit()
    await waitFor(() => expect(itineraries).toHaveBeenCalled())
    limit.abort()
    await headingWithFocus('The search didn’t work')
    expect(new Set(limits)).toEqual(new Set([10_000]))
  })

  const badShape = {
    window: { from: '2027-01-04T09:00:00-05:00', until: '2027-01-04T12:00:00-05:00' },
    itineraries: [{ legs: [], total: { cents: 2.5, currency: 'USD' } }],
  }

  it.each<[string, Reply, RegExp]>([
    [
      'the API reports an error',
      () => Response.json({ code: 'INTERNAL_SERVER_ERROR', message: 'Something went wrong on our side' }, { status: 500 }),
      /Something went wrong on our side/,
    ],
    [
      'a stop is gone',
      () => Response.json({ code: 'UNKNOWN_STOP', message: 'Stop 3 doesn’t exist' }, { status: 400 }),
      /no longer exists/,
    ],
    ['the network fails', UNREACHABLE, /can’t be reached/],
    ['the proxy answers with its own page', PROXY_PAGE, /isn’t working right now/],
    ['the error has another format', () => Response.json({ error: 'x' }, { status: 500 }), /isn’t working right now/],
    ['the answer isn’t a list of trips', () => Response.json(badShape), /isn’t working right now/],
  ])('when %s', async (_case, reply, message) => {
    itineraries.mockImplementation(reply)
    open()
    await pickHomeToCampus()
    leaveAt('2027-01-05', '08:15')
    submit()
    await headingWithFocus('The search didn’t work')
    expect(screen.getByText(message)).toBeTruthy()
    expect(['From', 'To', 'Date', 'Time'].map((label) => field(label).value)).toEqual([
      'Home',
      'Campus',
      '2027-01-05',
      '08:15',
    ])
  })

  it.each(['Mars/Olympus', undefined])('when a stop’s time zone is %s, instead of guessing the time', async (timeZone) => {
    stops.mockImplementation(() => Response.json({ stops: [{ ...HOME, timeZone }] }))
    open()
    type('From', 'Home')
    expect(await screen.findByText(/suggestions aren’t available/)).toBeTruthy()
    expect(screen.queryByRole('option')).toBeNull()
  })

  it('when the answer has times without an offset, as an older API sent them', async () => {
    itineraries.mockImplementation(found(trip('2027-01-04T09:05:00', '2027-01-04T09:32:00')))
    open()
    await pickHomeToCampus()
    submit()
    await heading('The search didn’t work')
  })
})
