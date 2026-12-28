import { useCallback, useEffect, useId, useRef, useState } from 'react'
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router'
import { AccountData } from './AccountData'
import type { SignInRequest } from './AccountForm'
import { Failure } from './Failure'
import { SlowStatus } from './SlowStatus'
import { ApiFailure, type Checkout, type PaymentMethod, type User, fetchCheckout, fetchOutcome, isSignedOut, messageFor, pay } from './api'
import { checkoutIdFor, forgetCheckoutId, triedCheckoutId } from './checkoutId'
import { formatBasisPoints, formatMoney } from './format'
import { releaseFocus } from './page'
import { BookedLegs } from './rides'
import { useSession } from './session'

/** The trip as it can be bought, why it can't, or the ticket if it was already paid for in this tab. */
type Offer = { checkout: Checkout; message: string | null } | { refusal: string } | { reference: string }

/** What the page passes on to itself, about a payment that ended after the rider had left. */
type Visit = { paymentMessage: string }

const UNCLEAR = 'We couldn’t confirm your payment. Try again here: you won’t be charged twice.'
const STILL_CHECKING =
  'We’re still checking your payment for this trip. If it went through, your trip will be booked within a few minutes. Try again then.'

const CARDS: [PaymentMethod, string][] = [
  ['TEST_CARD_APPROVED', 'Test card that works'],
  ['TEST_CARD_DECLINED', 'Test card that is declined'],
]

/** Shows what a trip costs and who gets the money (BKG-01), and sells it (BKG-02). Its address names the rides. */
export function CheckoutPage() {
  const [query] = useSearchParams()
  const address = query.toString()
  const load = useCallback(
    (user: User) => openCheckout(user, new URLSearchParams(address).getAll('ride')),
    [address],
  )
  return (
    <AccountData heading="Review and pay" loading="Loading your trip…" load={load}>
      {(offer) => <OfferedTrip offer={offer} rides={query.getAll('ride')} />}
    </AccountData>
  )
}

async function openCheckout(user: User, rides: string[]): Promise<Offer> {
  if (user.role !== 'RIDER') {
    return { refusal: 'This is a work account, and only rider accounts can book trips. Sign out, then sign in as a rider.' }
  }
  // After a payment without a clear answer, the rider may already have the trip (BKG-04).
  const tried = triedCheckoutId(rides)
  const outcome = tried === null ? 'none' : await fetchOutcome(tried)
  if (typeof outcome === 'object') return outcome
  try {
    return { checkout: await fetchCheckout(rides), message: outcome === 'pending' ? UNCLEAR : null }
  } catch (error) {
    const refusal = refusalIn(error)
    if (refusal === null) throw error
    if (outcome === 'pending') throw new ApiFailure(STILL_CHECKING)
    return { refusal }
  }
}

/** Why this trip can't be booked at all, or null if the rider can try again. */
function refusalIn(error: unknown): string | null {
  if (!(error instanceof ApiFailure)) return null
  switch (error.code) {
    case 'TRIP_DEPARTED':
    case 'TRIP_UNAVAILABLE':
      return error.message
    case 'BAD_REQUEST': // The API's message is about the address, which a rider doesn't write.
      return 'This address doesn’t name a trip that can be booked.'
    default:
      return null
  }
}

/** What to say after a payment that didn't work. Without a clear answer, the rider may have been charged (BKG-04). */
function messageForPayment(error: unknown): string {
  const message = messageFor(error)
  const unclear = !(error instanceof ApiFailure) || error.code === null || error.code === 'INTERNAL_SERVER_ERROR'
  return unclear ? UNCLEAR : message
}

function OfferedTrip({ offer: first, rides }: { offer: Offer; rides: string[] }) {
  const id = useId()
  const navigate = useNavigate()
  const { pathname, search, state } = useLocation()
  const address = pathname + search
  const { refresh } = useSession()
  const [offer, setOffer] = useState(first)
  const [method, setMethod] = useState<PaymentMethod>('TEST_CARD_APPROVED')
  const [paying, setPaying] = useState(false)
  const [failure, setFailure] = useState(() => {
    const message = messageFromLastVisit(state) ?? ('checkout' in first ? first.message : null)
    return message === null ? null : { message, number: 0 }
  })
  const left = useRef(false)
  useEffect(() => {
    left.current = false
    return () => {
      left.current = true
    }
  }, [])

  if ('reference' in offer) return <GoToTicket reference={offer.reference} rides={rides} />
  if ('refusal' in offer) {
    return (
      <>
        <Failure message={offer.refusal} />
        <p className="after">
          <Link to="/">Search for a trip</Link>
        </p>
      </>
    )
  }
  const { checkout } = offer
  const { total, platformFee, operatorShares, commissionBasisPoints } = checkout

  async function submit() {
    if (paying) return
    setPaying(true)
    try {
      const reference = await pay({
        checkoutId: checkoutIdFor(rides),
        rides,
        fingerprint: checkout.fingerprint,
        paymentMethod: method,
      })
      forgetCheckoutId(rides)
      // Also if the rider went to another page meanwhile: they paid, and need to know it. Back doesn't offer it again.
      void navigate(`/tickets/${reference}`, { replace: !left.current, state: { justBooked: true } })
    } catch (error) {
      await explain(error)
    } finally {
      setPaying(false)
    }
  }

  async function explain(error: unknown) {
    if (isSignedOut(error)) {
      await refresh().catch(() => {}) // Or the sign-in page would think that somebody is still signed in.
      const request: SignInRequest = { returnTo: address, notice: error.message }
      void navigate('/sign-in', { replace: !left.current, state: request })
      return
    }
    const message = messageForPayment(error)
    if (left.current) {
      // The rider went to another page, but may have been charged, or thinks that the trip is booked.
      const visit: Visit = { paymentMessage: message }
      void navigate(address, { state: visit })
      return
    }
    const refusal = refusalIn(error)
    if (refusal !== null) return refuse(refusal)

    const code = error instanceof ApiFailure ? error.code : null
    let shown = message
    try {
      if (code === 'CHECKOUT_ALREADY_USED') {
        // An earlier attempt did pay, before the trip changed.
        const outcome = await fetchOutcome(checkoutIdFor(rides))
        if (typeof outcome === 'object') return setOffer(outcome)
        shown = UNCLEAR
      }
      if (code === 'CHECKOUT_CHANGED') setOffer({ checkout: await fetchCheckout(rides), message: null })
    } catch (second) {
      const reason = refusalIn(second)
      if (reason !== null) return refuse(reason)
      // Otherwise the old trip stays, and paying for it is refused again.
      if (code === 'CHECKOUT_ALREADY_USED') shown = UNCLEAR
    }
    setFailure((previous) => ({ message: shown, number: (previous?.number ?? 0) + 1 }))
  }

  function refuse(refusal: string) {
    releaseFocus() // The button disappears.
    setOffer({ refusal })
  }

  return (
    <>
      {failure && <Failure key={failure.number} message={failure.message} />}
      <h3>Your trip</h3>
      <BookedLegs legs={checkout.legs} />
      <h3>Where your fare goes</h3>
      <dl className="details amounts">
        {operatorShares.map(({ operator, amount }) => (
          <div key={operator.id}>
            <dt>{operator.name}</dt>
            <dd>{formatMoney(amount)}</dd>
          </div>
        ))}
        <div>
          <dt>FareBridge fee ({formatBasisPoints(commissionBasisPoints)})</dt>
          <dd>{formatMoney(platformFee)}</dd>
        </div>
        <div className="total">
          <dt>Total</dt>
          <dd>{formatMoney(total)}</dd>
        </div>
      </dl>
      <form
        className="payment"
        onSubmit={(event) => {
          event.preventDefault()
          void submit()
        }}
      >
        {total.cents > 0 && (
          <fieldset aria-describedby={`${id}-hint`}>
            <legend>Pay with</legend>
            <p id={`${id}-hint`} className="field-hint">
              This is a demo: no real money moves, and you don’t need a card.
            </p>
            <div className="choices">
              {CARDS.map(([card, label]) => (
                <label key={card} className="choice">
                  <input
                    type="radio"
                    name={`${id}-card`}
                    checked={method === card}
                    onChange={() => setMethod(card)}
                  />
                  {label}
                </label>
              ))}
            </div>
          </fieldset>
        )}
        <button type="submit" className="primary">
          {total.cents > 0 ? `Pay ${formatMoney(total)}` : 'Book for free'}
        </button>
        <p aria-live="polite">{paying && <SlowStatus text="Paying…" />}</p>
      </form>
    </>
  )
}

/** The rider paid, but didn't get the answer. */
function GoToTicket({ reference, rides }: { reference: string; rides: string[] }) {
  const navigate = useNavigate()
  useEffect(() => {
    forgetCheckoutId(rides)
    void navigate(`/tickets/${reference}`, { replace: true, state: { justBooked: true } })
  })
  return null
}

function messageFromLastVisit(state: unknown): string | null {
  if (typeof state !== 'object' || state === null) return null
  const { paymentMessage } = state as Partial<Visit>
  return typeof paymentMessage === 'string' ? paymentMessage : null
}
