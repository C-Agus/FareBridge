/** What the client knows about the API: the status it reported, or that it gave no usable answer. */
export type ApiHealth = { kind: 'reported'; status: string } | { kind: 'unavailable' }

const TIMEOUT_MS = 5000

export async function fetchApiHealth(): Promise<ApiHealth> {
  try {
    const response = await fetch('/api/health', { signal: AbortSignal.timeout(TIMEOUT_MS) })
    // The HTTP code is not checked: an unhealthy API answers 503 with {"status":"DOWN"}, which is
    // still its own report. A proxy error page is not JSON, so it lands in the catch below.
    const body: unknown = await response.json()
    if (typeof body === 'object' && body !== null && 'status' in body && typeof body.status === 'string') {
      return { kind: 'reported', status: body.status }
    }
    console.error('Unexpected /api/health response', response.status, body)
  } catch (error) {
    console.error('Could not read /api/health', error)
  }
  return { kind: 'unavailable' }
}
