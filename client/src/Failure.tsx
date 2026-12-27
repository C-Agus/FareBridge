import { useEffect, useRef } from 'react'

/**
 * Something that didn't work. Takes the focus, so that it is in view, and read each time. In a live region, Orca would
 * skip the same message the second time (D22). Needs a new `key` for each failure.
 */
export function Failure({ message }: { message: string }) {
  const text = useRef<HTMLParagraphElement>(null)
  useEffect(() => text.current?.focus(), [])
  return (
    <p ref={text} className="failure" tabIndex={-1}>
      {message}
    </p>
  )
}
