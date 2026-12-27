import { useEffect, useRef } from 'react'

/**
 * Something that didn't work. Takes the focus, so that it is in view, and read each time. In a live region, Orca would
 * skip the same message the second time (D22). Needs a new `key` for each failure.
 */
export function Failure({ message }: { message: string }) {
  const box = useRef<HTMLDivElement>(null)
  useEffect(() => box.current?.focus(), [])
  return (
    // Orca reads a paragraph twice if it has the focus itself.
    <div ref={box} className="failure" tabIndex={-1}>
      <p>{message}</p>
    </div>
  )
}
