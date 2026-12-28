import { useEffect, useState } from 'react'
import { BrowserRouter, Link, Route, Routes } from 'react-router'
import { AccountPage } from './AccountPage'
import { CheckoutPage } from './CheckoutPage'
import { Register } from './Register'
import { SignIn } from './SignIn'
import { SiteHeader } from './SiteHeader'
import { TicketPage } from './TicketPage'
import { TripSearch } from './TripSearch'
import { type ApiHealth, fetchApiHealth } from './health'
import { useFocusOnNewPage, usePageTitle } from './page'
import { SessionProvider } from './session'

export function App() {
  return (
    <BrowserRouter>
      <SessionProvider>
        <Site />
      </SessionProvider>
    </BrowserRouter>
  )
}

function Site() {
  const [health, setHealth] = useState<ApiHealth | null>(null)
  useFocusOnNewPage()

  useEffect(() => {
    void fetchApiHealth().then(setHealth)
  }, [])

  return (
    <>
      <SiteHeader />
      <main>
        <Routes>
          <Route path="/" element={<Home />} />
          <Route path="/register" element={<Register />} />
          <Route path="/sign-in" element={<SignIn />} />
          <Route path="/account" element={<AccountPage />} />
          <Route path="/checkout" element={<CheckoutPage />} />
          <Route path="/tickets/:reference" element={<TicketPage />} />
          <Route path="*" element={<NotFound />} />
        </Routes>
      </main>
      <footer>
        <p aria-live="polite">{describe(health)}</p>
      </footer>
    </>
  )
}

function Home() {
  usePageTitle()
  return <TripSearch />
}

function NotFound() {
  usePageTitle('Page not found')
  return (
    <div className="account">
      <h2 tabIndex={-1}>Page not found</h2>
      <p>
        There is nothing at this address. <Link to="/">Search for a trip</Link>
      </p>
    </div>
  )
}

function describe(health: ApiHealth | null): string {
  if (health === null) return 'Checking the API…'
  if (health.kind === 'unavailable') return 'The API is unavailable. Try again in a moment.'
  return `API status: ${health.status}`
}
