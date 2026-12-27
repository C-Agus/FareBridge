import { type Page, expect, test } from '@playwright/test'
import {
  NOT_SIGNED_IN,
  RIDER,
  SERVER_ERROR,
  SESSION_EXPIRED,
  TOO_MANY_ATTEMPTS,
  WRONG_CREDENTIALS,
} from '../src/testApi'
import { expectAccessible, focused } from './checks'

type Reply = { status?: number; json: unknown }

const SIGNED_IN: Reply = { json: RIDER }
const LONG = 'Llanfair'.repeat(25)
const YELLOW = 'rgb(255, 198, 26)'

/** What the API answers to each request that isn't about the session as it is. */
let session: Reply
let answers: Record<string, Reply>
let sent: { request: string; body: unknown; token: string | undefined }[]

test.beforeEach(async ({ page, context, baseURL }) => {
  session = NOT_SIGNED_IN
  answers = {}
  sent = []
  await context.addCookies([{ name: 'XSRF-TOKEN', value: 'the-token', url: baseURL! }])
  await page.route('**/api/**', (route) => {
    const request = route.request()
    const { pathname } = new URL(request.url())
    if (pathname === '/api/health') return route.fulfill({ json: { status: 'UP' } })
    if (request.method() === 'GET' && pathname === '/api/session') return route.fulfill(session)

    const name = `${request.method()} ${pathname}`
    sent.push({ request: name, body: request.postDataJSON(), token: request.headers()['x-xsrf-token'] })
    const refused = answers[name]
    if (refused) return route.fulfill(refused)
    if (name === 'DELETE /api/session') {
      session = NOT_SIGNED_IN
      return route.fulfill({ status: 204 })
    }
    session = SIGNED_IN
    return route.fulfill(SIGNED_IN)
  })
})

const field = (page: Page, label: string) => page.getByLabel(`${label} (required)`)

async function open(page: Page, path: string) {
  await page.goto(path)
  await expect(page.getByText('API status: UP')).toBeVisible()
  await expect(page.getByRole('navigation').getByRole('link')).not.toHaveCount(0)
}

async function submitSignIn(page: Page) {
  await open(page, '/sign-in')
  await field(page, 'Email').fill(RIDER.email)
  await field(page, 'Password').fill('three small boats')
  await page.getByRole('button', { name: 'Sign in' }).click()
}

/** Every state of the account screens that a user can get to, and how. */
const STATES: Record<string, (page: Page) => Promise<void>> = {
  'the form to create an account': (page) => open(page, '/register'),
  'the form to create an account, with errors': async (page) => {
    await open(page, '/register')
    await page.getByRole('button', { name: 'Create account' }).click()
    await expect(page.locator('.field-error')).toHaveCount(3)
  },
  'the form to sign in': (page) => open(page, '/sign-in'),
  'the form to sign in, with errors': async (page) => {
    await open(page, '/sign-in')
    await page.getByRole('button', { name: 'Sign in' }).click()
    await expect(page.locator('.field-error')).toHaveCount(2)
  },
  'wrong credentials': async (page) => {
    answers['POST /api/session'] = WRONG_CREDENTIALS
    await submitSignIn(page)
    await expect(page.getByText('Email or password is incorrect')).toBeVisible()
  },
  'too many attempts': async (page) => {
    answers['POST /api/session'] = TOO_MANY_ATTEMPTS
    await submitSignIn(page)
    await expect(page.getByText('Try again in 15 minutes')).toBeVisible()
  },
  'an expired session': async (page) => {
    session = SESSION_EXPIRED
    await open(page, '/account')
    await expect(page.getByText('Your session has expired')).toBeVisible()
  },
  'the account': async (page) => {
    session = SIGNED_IN
    await open(page, '/account')
    await expect(page.getByText(RIDER.email)).toBeVisible()
  },
  'an account with a very long name': async (page) => {
    session = { json: { ...RIDER, name: LONG, email: `${LONG}@example.com` } }
    await open(page, '/account')
    await expect(page.getByText(LONG, { exact: true })).toBeVisible()
  },
  'an account that can’t be loaded': async (page) => {
    session = SERVER_ERROR
    await open(page, '/account')
    await expect(page.getByRole('button', { name: 'Try again' })).toBeVisible()
  },
  'signing out that didn’t work': async (page) => {
    session = SIGNED_IN
    answers['DELETE /api/session'] = SERVER_ERROR
    await open(page, '/')
    await page.getByRole('button', { name: 'Sign out' }).click()
    await expect(page.getByText('You’re not signed out yet')).toBeVisible()
  },
  'the trip search of a signed-in user': async (page) => {
    session = SIGNED_IN
    await open(page, '/')
    await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible()
  },
  'a page that doesn’t exist': (page) => open(page, '/nowhere'),
}

for (const [state, reach] of Object.entries(STATES)) {
  test(`NFR-07, criteria 1 and 2: ${state} is accessible and fits the width`, async ({ page }) => {
    await reach(page)
    await expectAccessible(page)
  })
}

/** Presses Tab, and checks what has the focus then. */
async function tabTo(page: Page, name: string, outline?: string) {
  await page.keyboard.press('Tab')
  expect(await focused(page, outline)).toBe(name)
}

test('NFR-07, criterion 3: creating an account and signing out work with only the keyboard', async ({ page }) => {
  await open(page, '/')
  await tabTo(page, 'FareBridge', YELLOW)
  await tabTo(page, 'Sign in', YELLOW)
  await tabTo(page, 'Create account', YELLOW)
  await page.keyboard.press('Enter')
  await expect(page.locator(':focus')).toHaveText('Create an account')
  await focused(page)

  await tabTo(page, 'Name (required)')
  await page.keyboard.type(RIDER.name)
  await tabTo(page, 'Email (required)')
  await page.keyboard.type(RIDER.email)
  await tabTo(page, 'Password (required)')
  await page.keyboard.type('three boats')
  await page.keyboard.press('Enter')
  // ACC-01, criterion 2: refused, with the rule.
  expect(await focused(page)).toBe('Password (required) Use at least 12 characters.')
  await expect(page.locator(':focus')).toHaveAccessibleDescription(/^Use 12 to 128 characters/)
  expect(sent).toEqual([])

  await page.keyboard.press('End')
  await page.keyboard.type(' at sea')
  await tabTo(page, 'Show password')
  await page.keyboard.press('Space')
  await expect(field(page, 'Password')).toHaveAttribute('type', 'text')
  await tabTo(page, 'Create account')
  await page.keyboard.press('Enter')

  // ACC-01, criterion 3, and the token of NFR-12.
  await expect(page.locator(':focus')).toHaveText('Where to?')
  expect(sent).toEqual([
    {
      request: 'POST /api/accounts',
      body: { name: RIDER.name, email: RIDER.email, password: 'three boats at sea' },
      token: 'the-token',
    },
  ])

  await page.keyboard.press('Shift+Tab')
  expect(await focused(page, YELLOW)).toBe('Sign out')
  await page.keyboard.press('Shift+Tab')
  expect(await focused(page, YELLOW)).toBe('Your account')
  await page.keyboard.press('Enter')
  await expect(page.locator('main :focus')).toHaveText('Your account')
  await expect(page.getByText(RIDER.email)).toBeVisible()

  await page.keyboard.press('Shift+Tab')
  await page.keyboard.press('Enter')
  await expect(page.locator(':focus')).toHaveText('Where to?')
  await expect(page.getByRole('link', { name: 'Sign in' })).toBeVisible()
  expect(sent[1]).toMatchObject({ request: 'DELETE /api/session', token: 'the-token' })
})

test('NFR-07, criterion 3: signing in works with only the keyboard, also after a mistake', async ({ page }) => {
  answers['POST /api/session'] = WRONG_CREDENTIALS
  session = SESSION_EXPIRED
  await open(page, '/account')
  await expect(page.locator('main :focus')).toHaveText('Sign in')
  await focused(page)
  await expect(page.locator(':focus')).toHaveAccessibleDescription('Your session has expired. Sign in again to continue')

  await tabTo(page, 'Email (required)')
  await page.keyboard.type(RIDER.email)
  await tabTo(page, 'Password (required)')
  await page.keyboard.type('three small ships')
  await page.keyboard.press('Enter')
  await expect(page.locator(':focus')).toHaveText('Email or password is incorrect')

  answers = {}
  await tabTo(page, 'Email (required)')
  await tabTo(page, 'Password (required)')
  await page.keyboard.type('three small boats') // Replaces the old one, which Tab selected.
  await page.keyboard.press('Enter')
  // Back to where the session had expired (NFR-11, criterion 3).
  await expect(page.locator('main :focus')).toHaveText('Your account')
  await expect(page).toHaveURL('/account')
  expect(sent[1]?.body).toEqual({ email: RIDER.email, password: 'three small boats' })
})
