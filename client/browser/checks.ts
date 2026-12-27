import AxeBuilder from '@axe-core/playwright'
import { type Page, expect } from '@playwright/test'

/** NFR-07, criteria 1 and 2: no violations, and nothing wider than the screen. */
export async function expectAccessible(page: Page) {
  const scan = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze()
  expect(scan.violations).toEqual([])
  // Proves that the scan really measured the contrast, which it skips in jsdom.
  expect(scan.passes.map((rule) => rule.id)).toContain('color-contrast')

  const [content, viewport] = await page.evaluate(() => [
    document.documentElement.scrollWidth,
    document.documentElement.clientWidth,
  ])
  expect(content).toBeLessThanOrEqual(viewport!)
}

/** What has the focus, after checking that it has a visible outline, which is dark except in the dark header. */
export async function focused(page: Page, outline = 'rgb(20, 33, 61)'): Promise<string> {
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
  expect(color, `outline of ${name}`).toBe(outline)
  expect(width, `outline of ${name}`).toBeGreaterThanOrEqual(2)
  return name ?? ''
}
