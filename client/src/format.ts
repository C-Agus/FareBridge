import type { Money, Stop } from './api'

/** Moves the decimal point in the digits instead of dividing by 100, so nothing is ever rounded (NFR-03). */
export function formatMoney({ cents, currency }: Money): string {
  const digits = String(Math.abs(cents)).padStart(3, '0')
  const amount = `${digits.slice(0, -2)}.${digits.slice(-2)}`
  const sign = cents < 0 ? '-' : ''
  return currency === 'USD' ? `${sign}$${amount}` : `${sign}${amount} ${currency}`
}

/** "Home, Maple Street, residential side" */
export function stopInWords({ name, description }: Stop): string {
  return description ? `${name}, ${description}` : name
}
