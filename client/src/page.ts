import { useEffect, useLayoutEffect, useRef } from 'react'
import { useLocation } from 'react-router'

/** The title of the browser tab, which a screen reader says first. */
export function usePageTitle(title?: string) {
  useEffect(() => {
    document.title = title === undefined ? 'FareBridge' : `${title} – FareBridge`
  }, [title])
}

// Orca needs a moment between losing the old focus and the new one.
const PAUSE_MS = 150

/**
 * Moves the focus to the heading after a change of page. The browser does something like it when it loads a page, but
 * here only a part of the page changes, and the link that had the focus may be gone.
 */
export function useFocusOnNewPage() {
  const { key } = useLocation()
  const shown = useRef(key)
  useLayoutEffect(() => {
    if (shown.current !== key) releaseFocus()
  }, [key])
  useEffect(() => {
    if (shown.current === key) return
    const timer = setTimeout(() => {
      shown.current = key
      // Not if something else got the focus in the meantime: a field that the user chose, or a message.
      if (document.activeElement === document.body) document.querySelector<HTMLElement>('main h2')?.focus()
    }, PAUSE_MS)
    return () => clearTimeout(timer)
  }, [key])
}

/**
 * Lets go of the focus and the text cursor, when what has them disappears. Otherwise the browser moves the cursor to
 * the new page by itself, Orca takes that for the user reading there, and says nothing when the heading gets the focus.
 */
export function releaseFocus() {
  if (document.activeElement instanceof HTMLElement) document.activeElement.blur()
  document.getSelection()?.removeAllRanges()
}
