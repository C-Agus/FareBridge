import { type ReactNode, createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react'
import { type User, fetchUser, isSignedOut } from './api'
import { releaseFocus } from './page'

type Session = {
  /** Null for a guest, and undefined until the API has said who it is. */
  user: User | null | undefined
  /** The last change, for a screen reader, which can't see that the header changed. */
  news: string
  /** Asks the API again, because a session can end at any time (NFR-11). Fails like `fetchUser`. */
  refresh: () => Promise<User>
  /** The user signed in, or signed out if there is none. */
  change: (user: User | null, news: string) => void
}

const SessionContext = createContext<Session | null>(null)

export function useSession(): Session {
  const session = useContext(SessionContext)
  if (session === null) throw new Error('useSession needs a SessionProvider around it')
  return session
}

/** Knows who is signed in. The session itself is in a cookie that scripts can't read (D23). */
export function SessionProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null | undefined>(undefined)
  const [news, setNews] = useState('')
  // Requests and changes are numbered, so that a late answer doesn't undo something newer.
  const latest = useRef(0)
  const applied = useRef(0)

  const change = useCallback((next: User | null, what: string) => {
    applied.current = ++latest.current
    releaseFocus() // The form or button that was used disappears.
    setUser(next)
    setNews(what)
  }, [])

  const refresh = useCallback(() => {
    const number = ++latest.current
    const apply = (answer: User | null) => {
      if (number < applied.current) return
      applied.current = number
      setUser(answer)
      if (answer === null) setNews('')
    }
    return fetchUser().then(
      (found) => {
        apply(found)
        return found
      },
      (error: unknown) => {
        if (isSignedOut(error)) apply(null)
        // Without an answer, nothing is known to have changed. At the start, the header offers to sign in.
        else setUser((known) => known ?? null)
        throw error
      },
    )
  }, [])

  useEffect(() => {
    refresh().catch(() => {}) // Handled above, and `api.ts` logs what went wrong.
  }, [refresh])

  const session = useMemo(() => ({ user, news, refresh, change }), [user, news, refresh, change])
  return <SessionContext value={session}>{children}</SessionContext>
}
