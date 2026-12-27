import { useEffect, useRef } from 'react'
import { useLocation } from 'react-router'

/** The title of the browser tab, which a screen reader says first. */
export function usePageTitle(title?: string) {
  useEffect(() => {
    document.title = title === undefined ? 'FareBridge' : `${title} – FareBridge`
  }, [title])
}

/**
 * Moves the focus to the heading after a change of page. The browser does something like it when it loads a page, but
 * here only a part of the page changes, and the link that had the focus may be gone.
 */
export function useFocusOnNewPage() {
  const { key } = useLocation()
  const shown = useRef(key)
  useEffect(() => {
    if (shown.current === key) return
    shown.current = key
    document.querySelector<HTMLElement>('main h2')?.focus()
  }, [key])
}
