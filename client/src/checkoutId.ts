const keyOf = (rides: string[]) => `checkout ${rides.join(' ')}`

/**
 * Names one purchase, so that the API charges for it once, however often the rider tries (BKG-04). Kept in this tab until
 * the rider gets the ticket, because they may also try again by reloading the page, or after signing in again.
 */
export function checkoutIdFor(rides: string[]): string {
  const known = triedCheckoutId(rides)
  if (known !== null) return known
  const id = randomUuid()
  sessionStorage.setItem(keyOf(rides), id)
  return id
}

/** Null if the rider hasn't tried to pay for these rides in this tab. */
export function triedCheckoutId(rides: string[]): string | null {
  return sessionStorage.getItem(keyOf(rides))
}

/** The next time that the rider books these rides is another purchase. */
export function forgetCheckoutId(rides: string[]) {
  sessionStorage.removeItem(keyOf(rides))
}

/** Like crypto.randomUUID, which browsers don't offer over plain HTTP, such as on a phone that tests a local stack. */
function randomUuid(): string {
  const hex = [...crypto.getRandomValues(new Uint8Array(16))].map((byte) => byte.toString(16).padStart(2, '0')).join('')
  // The 4 and the 8 say that it is a random UUID.
  return [hex.slice(0, 8), hex.slice(8, 12), `4${hex.slice(13, 16)}`, `8${hex.slice(17, 20)}`, hex.slice(20)].join('-')
}
