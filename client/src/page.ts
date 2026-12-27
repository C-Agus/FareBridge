import { useEffect, useRef } from 'react'
import { useLocation } from 'react-router'

/** The title of the browser tab, which a screen reader says first. */
export function usePageTitle(title?: string) {
  useEffect(() => {
    document.title = title === undefined ? 'FareBridge' : `${title} – FareBridge`
  }, [title])
}

// Orca doesn't read a heading that gets the focus while the button that had it disappears. It needs a moment in between.
const PAUSE_MS = 150

/**
 * Moves the focus to the heading after a change of page. The browser does something like it when it loads a page, but
 * here only a part of the page changes, and the link that had the focus may be gone.
 */
export function useFocusOnNewPage() {
  const { key } = useLocation()
  const shown = useRef(key)
  useEffect(() => {
    if (shown.current === key) return
    const timer = setTimeout(() => {
      shown.current = key
      const page = document.querySelector('main')
      // Not if the user is already in a field, or a message has the focus.
      if (!page?.contains(document.activeElement)) page?.querySelector<HTMLElement>('h2')?.focus()
    }, PAUSE_MS)
    return () => clearTimeout(timer)
  }, [key])
}
