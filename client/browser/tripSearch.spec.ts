import AxeBuilder from '@axe-core/playwright'
import { type Page, expect, test } from '@playwright/test'
import type { Itinerary, Stop } from '../src/api'
import { CAMPUS, HOME, PENSACOLA, TEN_STOPS, answer, suggest, trip } from '../src/testApi'

const LONG = 'Llanfair'.repeat(25)
const LONG_STOP: Stop = { id: 99, name: LONG, description: LONG, timeZone: 'America/New_York' }

const TRIPS = [
  trip('2027-01-04T09:05:00-05:00', '2027-01-04T09:32:00-05:00'),
  trip('2027-01-04T23:50:00-05:00', '2027-01-05T00:17:00-05:00', 12345),
]

let found: Itinerary[]
let failure: { status: number; json: unknown } | null
let searches: string[]

const answerWith = (itineraries: Itinerary[]) => {
  found = itineraries
}

test.beforeEach(async ({ page }) => {
  searches = []
  failure = null
  answerWith(TRIPS)
  // 10:30 on Monday at Home, 9:30 in Pensacola, and already Tuesday on the device.
  await page.clock.setFixedTime('2027-01-04T15:30:00Z')
  await page.route('**/api/**', (route) => {
    const url = new URL(route.request().url())
    switch (url.pathname) {
      case '/api/health':
        return route.fulfill({ json: { status: 'UP' } })
      case '/api/stops': {
        const name = url.searchParams.get('name') ?? ''
        return route.fulfill({ json: { stops: name === 'long' ? [LONG_STOP, ...TEN_STOPS] : suggest(name) } })
      }
      default:
        searches.push(url.search)
        return route.fulfill(failure ?? { json: answer(url.searchParams, found) })
    }
  })
  await page.goto('/')
  await expect(page.getByText('API status: UP')).toBeVisible()
})

const field = (page: Page, label: string) => page.getByLabel(`${label} (required)`, { exact: true })

async function pick(page: Page, label: string, name: string) {
  await field(page, label).fill(name)
  await page.getByRole('option').first().click()
}

async function searchHomeToCampus(page: Page) {
  await pick(page, 'From', 'Home')
  await pick(page, 'To', 'Campus')
  await page.getByRole('button', { name: 'Find trips' }).click()
}

/** Every state of the screen that the rider can get to, and how. */
const STATES: Record<string, (page: Page) => Promise<void>> = {
  'the empty form': async () => {},
  'open suggestions': async (page) => {
    await field(page, 'From').fill('ma')
    await expect(page.getByRole('option')).toHaveCount(2)
    await page.keyboard.press('ArrowDown')
  },
  'a long list of long suggestions': async (page) => {
    await field(page, 'From').fill('long')
    await expect(page.getByRole('option')).toHaveCount(11)
    // It scrolls down, never sideways.
    expect(await page.getByRole('listbox').evaluate((list) => list.scrollWidth - list.clientWidth)).toBe(0)
  },
  'no matching stops': async (page) => {
    await field(page, 'From').fill('zzz')
    await expect(page.getByText('No matching stops')).toBeVisible()
  },
  'form errors': async (page) => {
    await page.getByLabel('Leave at').check()
    await page.getByRole('button', { name: 'Find trips' }).click()
    await expect(page.locator('.field-error')).toHaveCount(4)
  },
  'a time that has passed at a stop with a long name': async (page) => {
    await pick(page, 'From', 'long')
    await page.getByLabel('Leave at').check()
    await page.getByLabel('Time').fill('09:00')
    await page.getByRole('button', { name: 'Find trips' }).click()
    await expect(page.getByText('it’s 10:30 AM')).toBeVisible()
  },
  results: async (page) => {
    await searchHomeToCampus(page)
    await expect(page.getByRole('heading', { name: '2 direct trips found' })).toBeVisible()
  },
  'results in two time zones': async (page) => {
    answerWith([
      trip('2027-01-04T11:05:00-05:00', '2027-01-04T12:05:00-06:00', 200, HOME, PENSACOLA),
      trip('2027-01-04T22:50:00-05:00', '2027-01-05T00:20:00-06:00', 200, HOME, PENSACOLA),
    ])
    await pick(page, 'From', 'Home')
    await pick(page, 'To', 'Pensacola')
    await page.getByRole('button', { name: 'Find trips' }).click()
    await expect(page.locator('.legs').getByText('12:05 PM CST')).toBeVisible()
  },
  'no results': async (page) => {
    answerWith([])
    await searchHomeToCampus(page)
    await expect(page.getByRole('heading', { name: 'No direct trips found' })).toBeVisible()
  },
  'a failed search': async (page) => {
    failure = { status: 500, json: { code: 'INTERNAL_SERVER_ERROR', message: 'Something went wrong on our side' } }
    await searchHomeToCampus(page)
    await expect(page.getByRole('heading', { name: 'The search didn’t work' })).toBeVisible()
  },
  'very long names': async (page) => {
    const [first] = TRIPS
    const [leg] = first!.legs
    answerWith([{ ...first!, legs: [{ ...leg, from: LONG_STOP, operator: { id: 1, name: LONG } }] }])
    await pick(page, 'From', 'long')
    await pick(page, 'To', 'Campus')
    await page.getByRole('button', { name: 'Find trips' }).click()
    await expect(page.getByRole('heading', { name: '1 direct trip found' })).toBeVisible()
  },
}

for (const [state, reach] of Object.entries(STATES)) {
  test(`NFR-07, criteria 1 and 2: ${state} is accessible and fits the width`, async ({ page }) => {
    await reach(page)

    const scan = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze()
    expect(scan.violations).toEqual([])
    // Proves that the scan really measured the contrast, which it skips in jsdom.
    expect(scan.passes.map((rule) => rule.id)).toContain('color-contrast')

    const [content, viewport] = await page.evaluate(() => [
      document.documentElement.scrollWidth,
      document.documentElement.clientWidth,
    ])
    expect(content).toBeLessThanOrEqual(viewport!)
  })
}

/** What has the focus, after checking that it has a visible outline. */
async function focused(page: Page): Promise<string> {
  // The picker button inside a date or time field takes the focus from the field, but isn't an element of the page.
  const element = page.locator(':focus, input:focus-within')
  await expect(element).toBeInViewport()
  const { style, color, width, name } = await element.evaluate((e: HTMLElement) => ({
    style: getComputedStyle(e).outlineStyle,
    color: getComputedStyle(e).outlineColor,
    width: parseFloat(getComputedStyle(e).outlineWidth),
    name: (e instanceof HTMLInputElement && e.labels?.[0]?.textContent) || e.textContent,
  }))
  expect(style, `outline of ${name}`).toBe('solid')
  expect(color, `outline of ${name}`).toBe('rgb(20, 33, 61)')
  expect(width, `outline of ${name}`).toBeGreaterThanOrEqual(2)
  return name ?? ''
}

test('NFR-07, criterion 3: the whole search works with only the keyboard', async ({ page }) => {
  const press = (key: string) => page.keyboard.press(key)
  answerWith([])

  await press('Tab')
  expect(await focused(page)).toBe('From (required)')
  await page.keyboard.type('ho')
  await expect(page.getByRole('option')).toHaveCount(1)
  await press('Escape')
  await expect(page.getByRole('option')).toHaveCount(0)
  await press('ArrowDown') // Opens the list again, on its first stop.
  await press('Enter')
  await expect(field(page, 'From')).toHaveValue(HOME.name)

  await press('Tab')
  expect(await focused(page)).toBe('To (required)')
  await page.keyboard.type('cam')
  await expect(page.getByRole('option')).toHaveCount(1)
  await press('ArrowDown')
  await press('Enter')
  await expect(field(page, 'To')).toHaveValue(CAMPUS.name)

  await press('Tab')
  expect(await focused(page)).toBe('Leave now')
  await press('ArrowDown')
  expect(await focused(page)).toBe('Leave at')
  await expect(page.getByLabel('Date')).toHaveValue('2027-01-04')
  await expect(page.getByLabel('Date')).toHaveAttribute('min', '2027-01-04')

  // The browser's own date and time fields have a tab stop for each part.
  await press('Tab')
  expect(await focused(page)).toBe('Date (required)')
  await page.keyboard.type('01052027')
  await expect(page.getByLabel('Date')).toHaveValue('2027-01-05')
  while ((await focused(page)) === 'Date (required)') await press('Tab')
  expect(await focused(page)).toBe('Time (required)')
  await page.keyboard.type('1015PM')
  await expect(page.getByLabel('Time')).toHaveValue('22:15')
  while ((await focused(page)) === 'Time (required)') await press('Tab')
  expect(await focused(page)).toBe('Find trips')

  await press('Enter')
  await expect(page.locator(':focus')).toHaveText('No direct trips found')
  expect(searches).toEqual(['?from=1&to=3&date=2027-01-05&time=22%3A15'])

  answerWith(TRIPS)
  await press('Tab')
  expect(await focused(page)).toBe('Search three hours later, from 1:15 AM (next day)')
  await press('Enter')
  await expect(page.locator(':focus')).toHaveText('2 direct trips found')
  expect(searches[1]).toBe('?from=1&to=3&date=2027-01-06&time=01%3A15&offset=-05%3A00')

  // And back up to the form.
  await press('Shift+Tab')
  expect(await focused(page)).toBe('Find trips')
})

test('NFR-07, criterion 3: Tab leaves a list that scrolls, and closes it', async ({ page }) => {
  await page.keyboard.press('Tab')
  await page.keyboard.type('oak')
  await expect(page.getByRole('option')).toHaveCount(10)
  await page.keyboard.press('Tab')
  expect(await focused(page)).toBe('To (required)')
  await expect(page.getByRole('option')).toHaveCount(0)
})

test('NFR-07, criterion 3: after a mistake, the keyboard is at the first field to fix', async ({ page }) => {
  await page.keyboard.press('Tab')
  await page.keyboard.press('Enter')
  await expect(page.locator('.field-error')).toHaveCount(2)
  expect(await focused(page)).toBe('From (required) Required: choose the stop you leave from.')
  await expect(page.locator(':focus')).toHaveAccessibleDescription('Type a stop name')
})

test('PLN-01, criterion 3: "leave now" is the time at the origin, not on the device', async ({ page }) => {
  await searchHomeToCampus(page)
  await expect.poll(() => searches).toEqual(['?from=1&to=3&date=2027-01-04&time=10%3A30&offset=-05%3A00'])
})

test('PLN-01, criterion 3: "leave now" from a stop in another time zone is the time there', async ({ page }) => {
  await pick(page, 'From', 'Pensacola')
  await pick(page, 'To', 'Home')
  await page.getByRole('button', { name: 'Find trips' }).click()
  await expect.poll(() => searches).toEqual(['?from=9&to=1&date=2027-01-04&time=09%3A30&offset=-06%3A00'])
})

test('PLN-03: results come into view', async ({ page }) => {
  await searchHomeToCampus(page)
  await expect(page.getByRole('heading', { name: '2 direct trips found' })).toBeInViewport()
})
