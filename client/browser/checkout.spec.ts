import { type Page, expect, test } from '@playwright/test'
import type { Checkout, Leg, Stop } from '../src/api'
import {
  CHECKOUT,
  CHECKOUT_ADDRESS,
  CHECKOUT_CHANGED,
  HOME,
  NOT_SIGNED_IN,
  PAYMENT_DECLINED,
  RIDER,
  SERVER_ERROR,
  TICKET,
  TICKET_NOT_FOUND,
  TRIP_DEPARTED,
  answer,
  suggest,
  trip,
} from '../src/testApi'
import { expectAccessible, focused } from './checks'

type Reply = { status?: number; json: unknown }

const LONG = 'Llanfair'.repeat(25)
const LONG_STOP: Stop = { ...HOME, name: LONG, description: LONG }
const UNCLEAR = 'We couldn’t confirm your payment. Try again here: you won’t be charged twice.'
const TICKET_ADDRESS = `/tickets/${TICKET.reference}`

let session: Reply
let checkout: Reply
let payment: Reply
let ticket: Reply
let outcome: Reply
let paid: unknown[]

test.beforeEach(async ({ page }) => {
  session = { json: RIDER }
  checkout = { json: CHECKOUT }
  payment = { status: 201, json: { reference: TICKET.reference } }
  ticket = { json: TICKET }
  outcome = { json: { status: 'NONE', reference: null } }
  paid = []
  await page.clock.setFixedTime('2027-01-04T15:30:00Z')
  await page.route('**/api/**', (route) => {
    const request = route.request()
    const { pathname, searchParams } = new URL(request.url())
    switch (`${request.method()} ${pathname}`) {
      case 'GET /api/health':
        return route.fulfill({ json: { status: 'UP' } })
      case 'GET /api/session':
        return route.fulfill(session)
      case 'POST /api/session':
        session = { json: RIDER }
        return route.fulfill(session)
      case 'GET /api/stops':
        return route.fulfill({ json: { stops: suggest(searchParams.get('name') ?? '') } })
      case 'GET /api/itineraries':
        return route.fulfill({
          json: answer(searchParams, [trip('2027-01-04T11:05:00-05:00', '2027-01-04T11:32:00-05:00')]),
        })
      case 'GET /api/checkout':
        return route.fulfill(checkout)
      case 'POST /api/bookings':
        paid.push(request.postDataJSON())
        return route.fulfill(payment)
      case `GET /api/bookings/${TICKET.reference}`:
        return route.fulfill(ticket)
      default: // What became of an earlier payment.
        return route.fulfill(outcome)
    }
  })
})

async function open(page: Page, address: string) {
  await page.goto(address)
  await expect(page.getByText('API status: UP')).toBeVisible()
  await expect(page.getByRole('navigation').getByRole('link')).not.toHaveCount(0)
}

const payButton = (page: Page) => page.getByRole('button', { name: /^Pay / })

async function payAndExpect(page: Page, message: string) {
  await open(page, CHECKOUT_ADDRESS)
  await payButton(page).click()
  await expect(page.locator(':focus')).toHaveText(message)
}

function withLongNames(leg: Leg): Leg {
  return { ...leg, operator: { ...leg.operator, name: LONG }, from: LONG_STOP, to: LONG_STOP }
}

const LONG_CHECKOUT: Checkout = {
  ...CHECKOUT,
  legs: [{ ...withLongNames(CHECKOUT.legs[0]), ride: CHECKOUT.legs[0].ride }],
  operatorShares: CHECKOUT.operatorShares.map((share) => ({ ...share, operator: { ...share.operator, name: LONG } })),
  total: { cents: 1234567, currency: 'USD' },
}

/** Every state of checkout and the ticket that a rider can get to, and how. */
const STATES: Record<string, (page: Page) => Promise<void>> = {
  checkout: async (page) => {
    await open(page, CHECKOUT_ADDRESS)
    await expect(payButton(page)).toBeVisible()
  },
  'checkout with very long names': async (page) => {
    checkout = { json: LONG_CHECKOUT }
    await open(page, CHECKOUT_ADDRESS)
    await expect(payButton(page)).toBeVisible()
  },
  'a trip that has left': async (page) => {
    checkout = TRIP_DEPARTED
    await open(page, CHECKOUT_ADDRESS)
    await expect(page.locator(':focus')).toHaveText(TRIP_DEPARTED.json.message)
  },
  'a checkout that can’t be loaded': async (page) => {
    checkout = SERVER_ERROR
    await open(page, CHECKOUT_ADDRESS)
    await expect(page.getByRole('button', { name: 'Try again' })).toBeVisible()
  },
  'a declined payment': (page) => {
    payment = PAYMENT_DECLINED
    return payAndExpect(page, PAYMENT_DECLINED.json.message)
  },
  'a trip that changed before the payment': (page) => {
    payment = CHECKOUT_CHANGED
    return payAndExpect(page, CHECKOUT_CHANGED.json.message)
  },
  'a trip that left before the payment': (page) => {
    payment = TRIP_DEPARTED
    return payAndExpect(page, TRIP_DEPARTED.json.message)
  },
  'a payment without a clear answer': (page) => {
    payment = SERVER_ERROR
    return payAndExpect(page, UNCLEAR)
  },
  'a payment that is still being checked after the trip has left': async (page) => {
    payment = SERVER_ERROR
    await payAndExpect(page, UNCLEAR)
    outcome = { json: { status: 'PENDING', reference: null } }
    checkout = TRIP_DEPARTED
    await page.reload()
    await expect(page.locator(':focus')).toContainText('We’re still checking your payment')
  },
  'checkout with a work account': async (page) => {
    session = { json: { ...RIDER, role: 'PLATFORM_ADMIN' } }
    await open(page, CHECKOUT_ADDRESS)
    await expect(page.locator(':focus')).toContainText('only rider accounts can book')
  },
  'a new ticket': async (page) => {
    await open(page, CHECKOUT_ADDRESS)
    await payButton(page).click()
    await expect(page.getByRole('heading', { name: 'Your trip is booked' })).toBeVisible()
    await expect(page.getByText('Total paid')).toBeVisible()
  },
  'a ticket with very long names': async (page) => {
    ticket = { json: { ...TICKET, legs: TICKET.legs.map(withLongNames) } }
    await open(page, TICKET_ADDRESS)
    await expect(page.getByText('Total paid')).toBeVisible()
  },
  'no such ticket': async (page) => {
    ticket = TICKET_NOT_FOUND
    await open(page, TICKET_ADDRESS)
    await expect(page.getByText(/^You have no ticket/)).toBeVisible()
  },
}

for (const [state, reach] of Object.entries(STATES)) {
  test(`NFR-07, criteria 1 and 2: ${state} is accessible and fits the width`, async ({ page }) => {
    await reach(page)
    await expectAccessible(page)
  })
}

/** Presses Tab, and checks what has the focus then. */
async function tabTo(page: Page, name: string | RegExp) {
  await page.keyboard.press('Tab')
  expect(await focused(page)).toMatch(name)
}

test('NFR-07, criterion 3: a guest books a trip with only the keyboard, also after a decline', async ({ page }) => {
  session = NOT_SIGNED_IN
  payment = PAYMENT_DECLINED
  await open(page, '/')
  await page.getByLabel('From (required)').focus()
  for (const stop of ['Home', 'Campus']) {
    await page.keyboard.type(stop)
    await expect(page.getByRole('option')).toHaveCount(1)
    await page.keyboard.press('ArrowDown')
    await page.keyboard.press('Enter')
    await page.keyboard.press('Tab')
  }
  await tabTo(page, 'Find trips')
  await page.keyboard.press('Enter')
  await expect(page.locator(':focus')).toHaveText('1 direct trip found')
  await tabTo(page, 'Book the trip that leaves at 11:05 AM')
  await page.keyboard.press('Enter')

  // BKG-01, criterion 1: signs in, and is back at the same trip.
  await expect(page.locator('main :focus')).toHaveText('Sign in')
  await tabTo(page, 'Email (required)')
  await page.keyboard.type(RIDER.email)
  await tabTo(page, 'Password (required)')
  await page.keyboard.type('three small boats')
  await page.keyboard.press('Enter')
  await expect(page.locator('main :focus')).toHaveText('Review and pay')
  await expect(page).toHaveURL('/checkout?ride=12_2027-01-04_1_3')

  await tabTo(page, 'Test card that works')
  await page.keyboard.press('ArrowDown')
  expect(await focused(page)).toBe('Test card that is declined')
  await tabTo(page, 'Pay $3.25')
  await page.keyboard.press('Enter')
  await expect(page.locator(':focus')).toHaveText(PAYMENT_DECLINED.json.message)

  payment = { status: 201, json: { reference: TICKET.reference } }
  await tabTo(page, 'Test card that is declined')
  await page.keyboard.press('ArrowUp')
  await tabTo(page, 'Pay $3.25')
  await page.keyboard.press('Enter')
  await expect(page.locator(':focus')).toHaveText('Your trip is booked')
  await focused(page)
  await expect(page).toHaveURL(TICKET_ADDRESS)
  expect(paid).toMatchObject([{ paymentMethod: 'TEST_CARD_DECLINED' }, { paymentMethod: 'TEST_CARD_APPROVED' }])

  // Back leads to the search, and not to paying again.
  await page.goBack()
  await expect(page).toHaveURL('/')
})
