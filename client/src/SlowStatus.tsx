import { useEffect, useState } from 'react'

const SLOW_MS = 700

/**
 * Says what is going on, but only if it takes a while. Otherwise a screen reader would say it after the result, which
 * arrives first. Goes inside a live region that is always on the page.
 */
export function SlowStatus({ text }: { text: string }) {
  const [slow, setSlow] = useState(false)
  useEffect(() => {
    const timer = setTimeout(() => setSlow(true), SLOW_MS)
    return () => clearTimeout(timer)
  }, [])
  return slow && <span className="field-status">{text}</span>
}
