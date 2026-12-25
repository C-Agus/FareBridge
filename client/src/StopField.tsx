import { type KeyboardEvent, type Ref, useEffect, useId, useRef, useState } from 'react'
import { type Stop, fetchStops } from './api'
import { stopInWords } from './format'

/** What the rider typed, and the stop they picked. Typed text alone is not a stop (PLN-01). */
export type StopInput = { text: string; stop: Stop | null }

type Suggestions =
  | { kind: 'none-yet' }
  | { kind: 'found'; query: string; stops: Stop[] }
  | { kind: 'failed'; query: string }

const NONE_YET: Suggestions = { kind: 'none-yet' }
const HINT = 'Type a stop name'
const SHORTEST_SEARCH = 2
const TYPING_PAUSE_MS = 150

/** A stop name with suggestions (PLN-02). Follows the ARIA combobox pattern: the focus stays in the input. */
export function StopField(props: {
  label: string
  value: StopInput
  error: string | undefined
  inputRef: Ref<HTMLInputElement>
  onChange: (value: StopInput) => void
}) {
  const { label, value, error, inputRef, onChange } = props
  const id = useId()
  const [suggestions, setSuggestions] = useState<Suggestions>(NONE_YET)
  const [open, setOpen] = useState(false)
  const [activeId, setActiveId] = useState<number | null>(null)
  const [attempt, setAttempt] = useState(0)
  const activeOption = useRef<HTMLLIElement>(null)

  const query = value.stop === null ? value.text.trim() : ''

  useEffect(() => {
    if (query.length < SHORTEST_SEARCH) return
    const request = new AbortController()
    const timer = setTimeout(() => {
      fetchStops(query, request.signal).then(
        (stops) => {
          if (request.signal.aborted) return
          setSuggestions({ kind: 'found', query, stops })
        },
        () => {
          if (!request.signal.aborted) setSuggestions({ kind: 'failed', query })
        },
      )
    }, TYPING_PAUSE_MS)
    return () => {
      clearTimeout(timer)
      request.abort()
    }
  }, [query, attempt])

  useEffect(() => {
    // Missing in jsdom.
    activeOption.current?.scrollIntoView?.({ block: 'nearest' })
  }, [activeId])

  const shown = suggestionsFor(query, suggestions)
  const stops = shown.kind === 'found' ? shown.stops : []
  // By ID, so that a highlighted stop stays highlighted when newer suggestions arrive.
  const active = stops.findIndex((stop) => stop.id === activeId)
  const showList = open && stops.length > 0

  function type(text: string) {
    setOpen(true)
    setActiveId(null)
    onChange({ text, stop: null })
  }

  function pick(stop: Stop) {
    setOpen(false)
    setActiveId(null)
    onChange({ text: stop.name, stop })
  }

  function onKeyDown(event: KeyboardEvent) {
    if (event.nativeEvent.isComposing) return
    if (event.key === 'Escape') {
      setOpen(false)
      setActiveId(null)
    } else if (event.key === 'Enter') {
      const stop = showList ? stops[active] : undefined
      if (stop !== undefined) {
        event.preventDefault() // Picks the stop instead of submitting the form.
        pick(stop)
      }
    } else if ((event.key === 'ArrowDown' || event.key === 'ArrowUp') && stops.length > 0) {
      event.preventDefault()
      setOpen(true)
      const next = event.key === 'ArrowDown' ? active + 1 : active <= 0 ? stops.length - 1 : active - 1
      setActiveId(stops[next % stops.length]?.id ?? null)
    }
  }

  function onFocus() {
    setOpen(true)
    if (shown.kind === 'failed') setAttempt(attempt + 1)
  }

  const description = value.stop?.description
  const hinted = value.text === ''
  const describedBy = [hinted && `${id}-hint`, description && `${id}-description`].filter(Boolean).join(' ')

  return (
    <div className="field">
      <FieldLabel htmlFor={id} text={label} error={error} />
      <div className="combobox">
        <input
          id={id}
          ref={inputRef}
          type="text"
          role="combobox"
          required
          autoComplete="off"
          spellCheck={false}
          maxLength={200}
          placeholder={HINT}
          aria-autocomplete="list"
          aria-expanded={showList}
          aria-controls={showList ? `${id}-list` : undefined}
          aria-activedescendant={showList && active >= 0 ? `${id}-option-${active}` : undefined}
          aria-invalid={error !== undefined}
          aria-describedby={describedBy || undefined}
          value={value.text}
          onChange={(event) => type(event.target.value)}
          onKeyDown={onKeyDown}
          onFocus={onFocus}
          onBlur={() => {
            setOpen(false)
            setActiveId(null)
          }}
        />
        {showList && (
          <ul
            className="suggestions"
            id={`${id}-list`}
            role="listbox"
            aria-label={`${label}: suggested stops`}
            tabIndex={-1} // Otherwise Chrome makes a list that scrolls a tab stop.
          >
            {stops.map((stop, index) => (
              <li
                key={stop.id}
                id={`${id}-option-${index}`}
                ref={index === active ? activeOption : undefined}
                role="option"
                aria-selected={index === active}
                onMouseDown={(event) => event.preventDefault()} // Keeps the focus in the input.
                onClick={() => pick(stop)}
              >
                {/* In one line for screen readers, because Orca only reads the first line of an option. */}
                <span className="visually-hidden">{stopInWords(stop)}</span>
                <span aria-hidden="true">
                  <span className="stop-name">{stop.name}</span>
                  {stop.description && <span className="stop-description">{stop.description}</span>}
                </span>
              </li>
            ))}
          </ul>
        )}
      </div>
      {hinted && (
        // Orca doesn't read the placeholder of a combobox. Hidden, so that it is only read with its field.
        <p hidden id={`${id}-hint`}>
          {HINT}
        </p>
      )}
      {description && (
        <p className="stop-description" id={`${id}-description`}>
          {description}
        </p>
      )}
      <SuggestionStatus suggestions={shown} />
    </div>
  )
}

/**
 * While the answer for the latest text is on its way, only the earlier suggestions that still match are shown.
 * Otherwise a fast typist could pick a stop that has nothing to do with the text.
 */
function suggestionsFor(query: string, latest: Suggestions): Suggestions {
  if (query.length < SHORTEST_SEARCH || latest.kind === 'none-yet') return NONE_YET
  if (latest.query === query) return latest
  if (latest.kind === 'failed') return NONE_YET
  const stops = latest.stops.filter((stop) => stop.name.toLowerCase().includes(query.toLowerCase()))
  return stops.length > 0 ? { kind: 'found', query, stops } : NONE_YET
}

/**
 * "(required)" is in words, because not every screen reader says that a combobox is required: Orca doesn't. The error
 * is part of the label, because Orca reads one in aria-describedby twice: with the field, and as a change to it.
 */
export function FieldLabel({ htmlFor, text, error }: { htmlFor: string; text: string; error?: string | undefined }) {
  return (
    <label htmlFor={htmlFor}>
      {text} <span className="required">(required)</span>
      {error && <span className="field-error"> {error}</span>}
    </label>
  )
}

/** Always on the page, because screen readers only announce changes to a live region that already exists. */
function SuggestionStatus({ suggestions }: { suggestions: Suggestions }) {
  let text = ''
  let hidden = false
  if (suggestions.kind === 'failed') {
    text = 'Stop suggestions aren’t available right now. Try typing the name again in a moment.'
  } else if (suggestions.kind === 'found') {
    const count = suggestions.stops.length
    hidden = count > 0
    text = count === 0 ? 'No matching stops' : `${count} suggested ${count === 1 ? 'stop' : 'stops'}`
  }
  return (
    // Not role="status", which Orca reads as "statusbar" even while it is empty.
    <p aria-live="polite">
      {text && <span className={hidden ? 'visually-hidden' : 'field-status'}>{text}</span>}
    </p>
  )
}
