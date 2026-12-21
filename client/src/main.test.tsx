import { screen } from '@testing-library/react'
import { expect, it, vi } from 'vitest'

it('FND-01: the entry point renders the app into the page', async () => {
  vi.stubGlobal('fetch', () => Promise.resolve(Response.json({ status: 'UP' })))
  document.body.innerHTML = '<div id="root"></div>'
  await import('./main')
  expect(await screen.findByText('API status: UP')).toBeTruthy()
})
