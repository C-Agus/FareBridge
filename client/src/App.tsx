import { useEffect, useState } from 'react'
import { type ApiHealth, fetchApiHealth } from './health'

export function App() {
  const [health, setHealth] = useState<ApiHealth | null>(null)

  useEffect(() => {
    void fetchApiHealth().then(setHealth)
  }, [])

  return (
    <main>
      <h1>FareBridge</h1>
      <p role="status">{describe(health)}</p>
    </main>
  )
}

function describe(health: ApiHealth | null): string {
  if (health === null) return 'Checking the API…'
  if (health.kind === 'unavailable') return 'The API is unavailable. Try again in a moment.'
  return `API status: ${health.status}`
}
