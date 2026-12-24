import { useEffect, useState } from 'react'
import { TripSearch } from './TripSearch'
import { type ApiHealth, fetchApiHealth } from './health'

export function App() {
  const [health, setHealth] = useState<ApiHealth | null>(null)

  useEffect(() => {
    void fetchApiHealth().then(setHealth)
  }, [])

  return (
    <>
      <header>
        <h1>FareBridge</h1>
      </header>
      <main>
        <TripSearch />
      </main>
      <footer>
        <p aria-live="polite">{describe(health)}</p>
      </footer>
    </>
  )
}

function describe(health: ApiHealth | null): string {
  if (health === null) return 'Checking the API…'
  if (health.kind === 'unavailable') return 'The API is unavailable. Try again in a moment.'
  return `API status: ${health.status}`
}
