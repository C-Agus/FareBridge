import { useCallback } from 'react'
import { Link, useLocation, useParams } from 'react-router'
import { AccountData } from './AccountData'
import { Failure } from './Failure'
import { ApiFailure, type Ticket, fetchTicket } from './api'
import { formatMoney } from './format'
import { BookedLegs } from './rides'

/** What the rider shows when boarding (BKG-05). */
export function TicketPage() {
  const { reference = '' } = useParams()
  const { state } = useLocation()
  const load = useCallback(() => findTicket(reference), [reference])
  const justBooked = typeof state === 'object' && state !== null && 'justBooked' in state
  return (
    <AccountData
      // In the heading, because Orca reads that after a change of page, but not a notice below it.
      heading={justBooked ? 'Your trip is booked' : 'Your ticket'}
      loading="Loading your ticket…"
      load={load}
    >
      {(ticket) =>
        ticket === null ? (
          <Failure message="You have no ticket with this booking reference. Check the address, or whether you’re signed in with the account that booked it." />
        ) : (
          <Details ticket={ticket} />
        )
      }
    </AccountData>
  )
}

/** Null if this rider has no such ticket. A work account never has one. */
async function findTicket(reference: string): Promise<Ticket | null> {
  try {
    return await fetchTicket(reference)
  } catch (error) {
    if (error instanceof ApiFailure && (error.code === 'TICKET_NOT_FOUND' || error.code === 'FORBIDDEN')) return null
    throw error
  }
}

function Details({ ticket: { reference, legs, total } }: { ticket: Ticket }) {
  return (
    <>
      <div className="reference">
        <p>Show this booking reference when you board</p>
        <p className="reference-code" aria-hidden="true">
          {reference}
        </p>
        {/* One character at a time, or a screen reader tries to say it as a word. */}
        <p className="visually-hidden">{[...reference].join(' ')}</p>
      </div>
      <BookedLegs legs={legs} />
      <dl className="details amounts">
        <div className="total">
          <dt>Total paid</dt>
          <dd>{formatMoney(total)}</dd>
        </div>
      </dl>
      <p className="after">
        <Link to="/">Search for another trip</Link>
      </p>
    </>
  )
}
