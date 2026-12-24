import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { App } from './App'

const fetchMock = vi.fn<typeof fetch>()

beforeEach(() => {
  vi.stubGlobal('fetch', fetchMock)
  vi.spyOn(console, 'error').mockImplementation(() => {})
})

afterEach(() => {
  cleanup()
  fetchMock.mockReset()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

describe('FND-01, criterion 2: the home page shows the health the API reports', () => {
  it.each([
    ['UP', 200],
    ['DOWN', 503],
  ])('shows %s', async (status, code) => {
    fetchMock.mockImplementation(() => Promise.resolve(Response.json({ status }, { status: code })))
    render(<App />)
    expect(await screen.findByText(`API status: ${status}`)).toBeTruthy()
    expect(fetchMock.mock.calls.map(([path]) => path)).toContain('/api/health')
  })
})

describe('FND-01, criterion 3: the home page says when the API is unavailable', () => {
  it.each<[string, () => Promise<Response>]>([
    ['the network fails', () => Promise.reject(new TypeError('Failed to fetch'))],
    [
      'the proxy answers with its own error page',
      () => Promise.resolve(new Response('<html>502 Bad Gateway</html>', { status: 502 })),
    ],
    ['the answer is not a health report', () => Promise.resolve(Response.json({ hello: 'world' }))],
  ])('when %s', async (_case, answer) => {
    fetchMock.mockImplementation(answer)
    render(<App />)
    expect(await screen.findByText(/API is unavailable/)).toBeTruthy()
    expect(screen.getByRole('heading', { name: 'FareBridge' })).toBeTruthy()
  })
})
