import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { App } from './App'
import type { Checkout } from './api'
import { formatBasisPoints } from './format'
import {
  CHECKOUT,
  CHECKOUT_ADDRESS,
  CHECKOUT_ALREADY_USED,
  CHECKOUT_CHANGED,
  NOT_SIGNED_IN,
  PAYMENT_DECLINED,
  RIDER,
  SERVER_ERROR,
  SESSION_EXPIRED,
  TICKET,
  TICKET_NOT_FOUND,
  TRIP_DEPARTED,
} from './testApi'

type Reply = { status?: number; json: unknown }
type Payment = { checkoutId: string; rides: string[]; fingerprint: string; paymentMethod: string }

const GET_CHECKOUT = `GET /api${CHECKOUT_ADDRESS}`
const GET_TICKET = `GET /api/bookings/${TICKET.reference}`
/** What became of an earlier payment. The ID is random. */
const GET_OUTCOME = 'GET /api/checkout/ID'
const NOTHING_SOLD = { json: { status: 'NONE', reference: null } }
const PENDING = { json: { status: 'PENDING', reference: null } }
const SOLD = { json: { status: 'CONFIRMED', reference: TICKET.reference } }
const PAY = 'POST /api/bookings'
const TICKET_ADDRESS = `/tickets/${TICKET.reference}`
const UNCLEAR = 'We couldn’t confirm your payment. Try again here: you won’t be charged twice.'

let answers: Record<string, Reply | (() => Reply | Promise<Reply>)>
let payments: Payment[]

beforeEach(() => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  sessionStorage.clear()
  payments = []
  answers = {
    'GET /api/health': { json: { status: 'UP' } },
    'GET /api/session': { json: RIDER },
    [GET_CHECKOUT]: { json: CHECKOUT },
    [GET_TICKET]: { json: TICKET },
    [GET_OUTCOME]: NOTHING_SOLD,
    [PAY]: { status: 201, json: { reference: TICKET.reference } },
  }
  vi.stubGlobal('fetch', async (path: string, init: RequestInit = {}) => {
    const request = `${init.method ?? 'GET'} ${path}`
    if (request === PAY) payments.push(JSON.parse(init.body as string) as Payment)
    const answer = answers[request.replace(/(GET .api.checkout.)[0-9a-f-]{36}$/, '$1ID')]
    if (answer === undefined) throw new Error(`Unexpected request: ${request}`)
    const { status = 200, json } = typeof answer === 'function' ? await answer() : answer
    return Response.json(json, { status })
  })
})

afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

async function open(address: string) {
  window.history.replaceState(null, '', address)
  render(<App />)
  await screen.findByRole('navigation')
}

async function openCheckout() {
  await open(CHECKOUT_ADDRESS)
  return payButton()
}

const payButton = () => screen.findByRole('button', { name: /^Pay / })
const press = async (name: string | RegExp) => fireEvent.click(await screen.findByRole('button', { name }))
const focusOn = (text: string) => waitFor(() => expect(document.activeElement?.textContent).toBe(text))
const address = () => window.location.pathname + window.location.search
const amounts = () =>
  [...document.querySelectorAll('.amounts > div')].map((row) => [...row.children].map((cell) => cell.textContent))
/** What a screen reader says about each leg. */
const legs = () =>
  within(screen.getByRole('list')).getAllByRole('listitem').map((leg) => leg.querySelector('.visually-hidden')?.textContent)

/** The first ride crosses midnight, the second a time zone. */
const LEGS = [
  'Monday, January 4, 2027. Leaves Home, Maple Street, residential side at 11:50 PM Eastern Standard Time, ' +
    'arrives at Campus, College Avenue, main gate at 12:17 AM Eastern Standard Time (next day). ' +
    'Bus by Willowbend Bus, 27 min. Fare $2.00.',
  'Tuesday, January 5, 2027. Leaves Campus, College Avenue, main gate at 12:30 AM Eastern Standard Time, ' +
    'arrives at Pensacola at 2:45 AM Central Standard Time. Shuttle by Pebble Shuttle, 3 hr 15 min. Fare $1.25.',
]

describe('BKG-01: checkout', () => {
  it('criterion 1: a guest signs in, and is back at the same trip', async () => {
    answers['GET /api/session'] = NOT_SIGNED_IN
    await open(CHECKOUT_ADDRESS)
    await focusOn('Sign in')
    expect(address()).toBe('/sign-in')
    answers['GET /api/session'] = { json: RIDER }
    answers['POST /api/session'] = { json: RIDER }
    fireEvent.change(screen.getByLabelText('Email (required)'), { target: { value: RIDER.email } })
    fireEvent.change(screen.getByLabelText('Password (required)'), { target: { value: 'three small boats' } })
    await press('Sign in')
    await payButton()
    expect(address()).toBe(CHECKOUT_ADDRESS)
  })

  it('criteria 2 and 3: shows each leg with its date, times, zones and fare, and who gets the money', async () => {
    await openCheckout()
    expect(legs()).toEqual(LEGS)
    expect([...document.querySelectorAll('.travel-date')].map((date) => date.textContent)).toEqual([
      'Monday, January 4, 2027',
      'Tuesday, January 5, 2027',
    ])
    expect([...document.querySelectorAll('.call-time')].map((time) => time.textContent)).toEqual([
      '11:50 PM EST',
      '12:17 AM EST (next day)',
      '12:30 AM EST',
      '2:45 AM CST',
    ])
    expect(amounts()).toEqual([
      ['Willowbend Bus', '$1.80'],
      ['Pebble Shuttle', '$1.12'],
      ['FareBridge fee (10%)', '$0.33'],
      ['Total', '$3.25'],
    ])
  })

  it.each([
    ['a trip that has left (criterion 4)', TRIP_DEPARTED, TRIP_DEPARTED.json.message],
    [
      'an address without a trip',
      { status: 400, json: { code: 'BAD_REQUEST', message: 'A trip has 1 to 3 rides' } },
      'This address doesn’t name a trip that can be booked.',
    ],
  ])('refuses %s with the reason, without a way to pay', async (_, refusal, message) => {
    answers[GET_CHECKOUT] = refusal
    await open(CHECKOUT_ADDRESS)
    await focusOn(message)
    expect(screen.queryByRole('button', { name: /^Pay |Try again/ })).toBeNull()
    expect(screen.getByRole('link', { name: 'Search for a trip' })).toBeTruthy()
  })

  it('tells operator staff and admins that only rider accounts can book', async () => {
    answers['GET /api/session'] = { json: { ...RIDER, role: 'OPERATOR_STAFF' } }
    await open(CHECKOUT_ADDRESS)
    expect(await screen.findByText(/only rider accounts can book/)).toBeTruthy()
    expect(screen.queryByRole('button', { name: /^Pay / })).toBeNull()
  })

  it('can be opened again if the API failed', async () => {
    answers[GET_CHECKOUT] = SERVER_ERROR
    await open(CHECKOUT_ADDRESS)
    await focusOn(SERVER_ERROR.json.message)
    answers[GET_CHECKOUT] = { json: CHECKOUT }
    await press('Try again')
    await payButton()
    expect(address()).toBe(CHECKOUT_ADDRESS)
  })

  it.each([
    [0, '0%'],
    [5, '0.05%'],
    [725, '7.25%'],
    [750, '7.5%'],
    [1000, '10%'],
    [10000, '100%'],
  ])('writes the rate %i as %s', (basisPoints, text) => expect(formatBasisPoints(basisPoints)).toBe(text))

  it('refuses an answer from the API that isn’t a checkout', async () => {
    answers[GET_CHECKOUT] = { json: { ...CHECKOUT, fingerprint: undefined } }
    await open(CHECKOUT_ADDRESS)
    await focusOn('FareBridge isn’t working right now. Try again in a moment.')
  })
})

describe('BKG-02 and BKG-04: paying', () => {
  it('BKG-02, criterion 1, and BKG-05: pays for what was shown, once, and shows the ticket', async () => {
    const button = await openCheckout()
    fireEvent.click(button)
    fireEvent.click(button) // A double click.
    await focusOn('Your trip is booked')
    expect(payments).toEqual([
      {
        checkoutId: expect.stringMatching(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-8[0-9a-f]{3}-[0-9a-f]{12}$/) as string,
        rides: CHECKOUT.legs.map((leg) => leg.ride),
        fingerprint: CHECKOUT.fingerprint,
        paymentMethod: 'TEST_CARD_APPROVED',
      },
    ])
    expect(address()).toBe(TICKET_ADDRESS)
    expect(await screen.findByText(TICKET.reference)).toBeTruthy()
  })

  it('BKG-02, criterion 2: a declined payment is explained, and can be tried again with another card', async () => {
    answers[PAY] = PAYMENT_DECLINED
    await openCheckout()
    fireEvent.click(screen.getByLabelText('Test card that is declined'))
    await press('Pay $3.25')
    await focusOn(PAYMENT_DECLINED.json.message)
    answers[PAY] = { status: 201, json: { reference: TICKET.reference } }
    fireEvent.click(screen.getByLabelText('Test card that works'))
    await press('Pay $3.25')
    await focusOn('Your trip is booked')
    expect(payments.map((payment) => payment.paymentMethod)).toEqual(['TEST_CARD_DECLINED', 'TEST_CARD_APPROVED'])
    expect(payments[1]?.checkoutId).toBe(payments[0]?.checkoutId)
  })

  it('BKG-02, criterion 3: a trip that left meanwhile can’t be paid for any more', async () => {
    answers[PAY] = TRIP_DEPARTED
    await openCheckout()
    await press('Pay $3.25')
    await focusOn(TRIP_DEPARTED.json.message)
    expect(screen.queryByRole('button', { name: /^Pay / })).toBeNull()
  })

  it('shows a trip that changed meanwhile as it is now, and pays for that', async () => {
    const changed: Checkout = { ...CHECKOUT, total: { cents: 400, currency: 'USD' }, fingerprint: 'b'.repeat(64) }
    answers[PAY] = CHECKOUT_CHANGED
    await openCheckout()
    answers[GET_CHECKOUT] = { json: changed }
    await press('Pay $3.25')
    await focusOn(CHECKOUT_CHANGED.json.message)
    await press('Pay $4.00')
    await waitFor(() => expect(payments[1]?.fingerprint).toBe(changed.fingerprint))
  })

  it.each([
    ['no answer', () => Promise.reject(new TypeError('Failed to fetch')), UNCLEAR],
    ['an error in the API', () => SERVER_ERROR, UNCLEAR],
    ['an answer that can’t be read', () => ({ status: 201, json: {} }), UNCLEAR],
    [
      'an interrupted payment',
      () => ({ status: 503, json: { code: 'PAYMENT_INTERRUPTED', message: 'We couldn\'t confirm your payment' } }),
      'We couldn\'t confirm your payment',
    ],
  ])('BKG-04: after %s, never says that nothing was charged, and a reload pays for the same checkout', async (_, reply, message) => {
    answers[PAY] = reply
    await openCheckout()
    await press('Pay $3.25')
    await focusOn(message)
    cleanup()

    answers[PAY] = { status: 201, json: { reference: TICKET.reference } }
    await openCheckout()
    await press('Pay $3.25')
    await focusOn('Your trip is booked')
    expect(payments[1]?.checkoutId).toBe(payments[0]?.checkoutId)
  })

  it('BKG-04: booking the same trip again later is another purchase', async () => {
    await openCheckout()
    await press('Pay $3.25')
    await focusOn('Your trip is booked')
    cleanup()
    await openCheckout()
    await press('Pay $3.25')
    await focusOn('Your trip is booked')
    expect(payments[1]?.checkoutId).not.toBe(payments[0]?.checkoutId)
  })

  it('BKG-04: a reload after a payment that did work shows the ticket, also if the trip has left', async () => {
    answers[PAY] = () => Promise.reject(new TypeError('Failed to fetch'))
    await openCheckout()
    await press('Pay $3.25')
    await focusOn(UNCLEAR)
    cleanup()
    answers[GET_CHECKOUT] = TRIP_DEPARTED
    answers[GET_OUTCOME] = SOLD
    await open(CHECKOUT_ADDRESS)
    await waitFor(() => expect(address()).toBe(TICKET_ADDRESS))
    expect(await screen.findByRole('heading', { name: 'Your trip is booked' })).toBeTruthy()
    expect(sessionStorage).toHaveLength(0) // The next purchase is another one.
  })

  it('BKG-04: a reload while the payment is being checked says so, also if the trip has left', async () => {
    answers[PAY] = SERVER_ERROR
    await openCheckout()
    await press('Pay $3.25')
    await focusOn(UNCLEAR)
    cleanup()
    answers[GET_OUTCOME] = PENDING
    await openCheckout()
    await focusOn(UNCLEAR)
    cleanup()
    answers[GET_CHECKOUT] = TRIP_DEPARTED
    await open(CHECKOUT_ADDRESS)
    expect(await screen.findByText(/^We’re still checking your payment/)).toBeTruthy()
    answers[GET_OUTCOME] = SOLD
    await press('Try again')
    await waitFor(() => expect(address()).toBe(TICKET_ADDRESS))
  })

  it('BKG-04: a trip that was paid for before it changed isn’t sold again: the rider gets the ticket', async () => {
    answers[PAY] = CHECKOUT_ALREADY_USED
    await openCheckout()
    answers[GET_OUTCOME] = SOLD
    await press('Pay $3.25')
    await waitFor(() => expect(address()).toBe(TICKET_ADDRESS))
  })

  it('BKG-04: if that ticket can’t be found yet, the next attempt is for the same checkout', async () => {
    answers[PAY] = CHECKOUT_ALREADY_USED
    await openCheckout()
    answers[GET_OUTCOME] = SERVER_ERROR
    await press('Pay $3.25')
    await focusOn(UNCLEAR)
    await press('Pay $3.25')
    await waitFor(() => expect(payments).toHaveLength(2))
    expect(payments[1]?.checkoutId).toBe(payments[0]?.checkoutId)
  })

  it.each([
    ['worked', { status: 201, json: { reference: TICKET.reference } }, TICKET_ADDRESS, 'Your trip is booked'],
    ['was declined', PAYMENT_DECLINED, CHECKOUT_ADDRESS, PAYMENT_DECLINED.json.message],
    ['has no clear answer', SERVER_ERROR, CHECKOUT_ADDRESS, UNCLEAR],
  ])('tells a rider who went to another page that the payment %s', async (_, reply, page, message) => {
    let finish: (reply: Reply) => void = () => {}
    answers[PAY] = () => new Promise((resolve) => (finish = resolve))
    await openCheckout()
    await press('Pay $3.25')
    fireEvent.click(screen.getByRole('link', { name: 'FareBridge' }))
    await focusOn('Where to?')
    finish(reply)
    await waitFor(() => expect(address()).toBe(page))
    expect(await screen.findByText(message)).toBeTruthy()
  })

  it('shows the trip of the address when the rider jumps through the browser’s history', async () => {
    const other = '/checkout?ride=1_2027-02-01_1_2'
    answers[`GET /api${other}`] = { json: { ...CHECKOUT, total: { cents: 900, currency: 'USD' } } }
    window.history.replaceState(null, '', CHECKOUT_ADDRESS)
    window.history.pushState(null, '', other)
    render(<App />)
    await screen.findByRole('button', { name: 'Pay $9.00' })
    window.history.back()
    await screen.findByRole('button', { name: 'Pay $3.25' })
    expect(screen.queryByRole('button', { name: 'Pay $9.00' })).toBeNull()
  })

  it('NFR-11: after signing in again, the rider is back at the trip and pays for the same checkout', async () => {
    answers[PAY] = SESSION_EXPIRED
    await openCheckout()
    answers['GET /api/session'] = SESSION_EXPIRED
    await press('Pay $3.25')
    await focusOn('Sign in')
    expect(screen.getByText(SESSION_EXPIRED.json.message)).toBeTruthy()

    answers['GET /api/session'] = { json: RIDER }
    answers['POST /api/session'] = { json: RIDER }
    answers[PAY] = { status: 201, json: { reference: TICKET.reference } }
    fireEvent.change(screen.getByLabelText('Email (required)'), { target: { value: RIDER.email } })
    fireEvent.change(screen.getByLabelText('Password (required)'), { target: { value: 'three small boats' } })
    await press('Sign in')
    await press('Pay $3.25')
    await focusOn('Your trip is booked')
    expect(payments[1]?.checkoutId).toBe(payments[0]?.checkoutId)
  })

  it('a free trip needs no card', async () => {
    const free = { cents: 0, currency: 'USD' }
    answers[GET_CHECKOUT] = { json: { ...CHECKOUT, total: free } }
    await open(CHECKOUT_ADDRESS)
    await press('Book for free')
    await focusOn('Your trip is booked')
    expect(screen.queryByRole('radio')).toBeNull()
  })
})

describe('BKG-05: the ticket', () => {
  it('criteria 1 and 2: shows the reference, each leg with its date, times and zones, and the total', async () => {
    await open(TICKET_ADDRESS)
    expect(await screen.findByText(TICKET.reference)).toBeTruthy()
    expect(screen.getByText('K 7 Q F 2 M X T')).toBeTruthy() // For a screen reader.
    expect(legs()).toEqual(LEGS)
    expect(amounts()).toEqual([['Total paid', '$3.25']])
    expect(screen.getByRole('heading', { name: 'Your ticket' })).toBeTruthy() // It was booked another day.
  })

  it.each([
    ['another rider’s ticket', TICKET_NOT_FOUND],
    ['a work account', { status: 403, json: { code: 'FORBIDDEN', message: 'Your account can\'t do this' } }],
  ])('says that there is no ticket for %s', async (_, refusal) => {
    answers[GET_TICKET] = refusal
    await open(TICKET_ADDRESS)
    expect(await screen.findByText(/^You have no ticket with this booking reference/)).toBeTruthy()
  })

  it('a guest signs in first', async () => {
    answers['GET /api/session'] = NOT_SIGNED_IN
    await open(TICKET_ADDRESS)
    await focusOn('Sign in')
  })
})
